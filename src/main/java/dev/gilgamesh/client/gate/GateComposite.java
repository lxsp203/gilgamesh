package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.gilgamesh.client.render.FullscreenQuad;
import dev.gilgamesh.client.render.GlState;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;

/**
 * 全屏合成：门层 + 螺旋采样辉光 → 软肩 → 暗角 → gamma，预乘 alpha 叠回主画面。
 */
public final class GateComposite {
    private GateComposite() {
    }

    public static void draw(ShaderInstance shader, RenderTarget source, boolean glow) {
        if (shader == null || source == null) return;

        try (GlState ignored = new GlState()) {
            shader.setSampler("DiffuseSampler", source.getColorTextureId());
            shader.safeGetUniform("Glow").set(glow ? 1.0F : 0.0F);

            RenderSystem.setShader(() -> shader);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

            FullscreenQuad.draw();
        }
    }
}
