package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.gilgamesh.client.render.FullscreenQuad;
import dev.gilgamesh.client.render.GlState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;

/**
 * 门层的泛光链。
 *
 * <p>三级降采样（1/2、1/4、1/8），每一级在写目标的同时做一次 9 抽头模糊，
 * 所以三个 pass 就能得到一条很宽的辉光，不需要乒乓缓冲。
 *
 * <p>它只处理「门的离屏图」，因此泛光只会从门溢到周围的空气里，不会把整个世界一起提亮。
 * 目标尺寸跟随窗口，窗口变化时整体重建。
 */
public final class GateBloom {
    private static final int LEVELS = 3;

    private static final RenderTarget[] TARGETS = new RenderTarget[LEVELS];
    private static int width;
    private static int height;
    private static ShaderInstance shader;
    private static boolean failed;

    private GateBloom() {
    }

    public static void setShader(ShaderInstance value) {
        shader = value;
    }

    /** 着色器和目标都就绪才走泛光路径；否则合成退回无泛光，画面不会坏。 */
    public static boolean ready() {
        return shader != null && !failed && TARGETS[0] != null;
    }

    public static RenderTarget target(int level) {
        return level >= 0 && level < LEVELS ? TARGETS[level] : null;
    }

    public static void ensure(Minecraft minecraft) {
        int w = minecraft.getWindow().getWidth();
        int h = minecraft.getWindow().getHeight();
        if (w <= 0 || h <= 0) return;
        if (TARGETS[0] != null && width == w && height == h) return;

        destroy();
        width = w;
        height = h;
        try {
            for (int i = 0; i < LEVELS; i++) {
                int tw = Math.max(1, w >> (i + 1));
                int th = Math.max(1, h >> (i + 1));
                TextureTarget target = new TextureTarget(tw, th, false, Minecraft.ON_OSX);
                target.setClearColor(0.0F, 0.0F, 0.0F, 0.0F);
                TARGETS[i] = target;
            }
        } catch (Throwable failure) {
            // 显存/驱动不配合时只是没有辉光，不该让门消失
            failed = true;
            destroy();
        }
    }

    /**
     * 把门层依次模糊并降采样三级。
     *
     * @return 是否有可用的结果；false 时调用方应把 BloomStrength 设成 0
     */
    public static boolean build(RenderTarget source) {
        if (!ready() || source == null) return false;

        try (GlState ignored = new GlState()) {
            RenderSystem.setShader(() -> shader);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();

            RenderTarget input = source;
            for (int i = 0; i < LEVELS; i++) {
                RenderTarget out = TARGETS[i];
                if (out == null) return false;
                out.bindWrite(true);
                shader.setSampler("InputSampler", input.getColorTextureId());
                FullscreenQuad.draw();
                input = out;
            }

            // 任何一步出错就整体退回无泛光，别把坏状态带进合成
            if (org.lwjgl.opengl.GL11.glGetError() != 0) {
                failed = true;
                return false;
            }
            return true;
        } catch (Throwable failure) {
            failed = true;
            return false;
        }
    }

    private static void destroy() {
        for (int i = 0; i < LEVELS; i++) {
            if (TARGETS[i] != null) {
                TARGETS[i].destroyBuffers();
                TARGETS[i] = null;
            }
        }
    }
}
