package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.gilgamesh.client.render.FullscreenQuad;
import dev.gilgamesh.client.render.GlState;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;

/**
 * 全屏合成：门层（HDR）+ 三级泛光 → 保色相软肩 → 暗角 → gamma，预乘 alpha 叠回主画面。
 */
public final class GateComposite {
    private GateComposite() {
    }

    public static void draw(ShaderInstance shader, RenderTarget source,
                            RenderTarget bloom0, RenderTarget bloom1, RenderTarget bloom2,
                            float bloomStrength) {
        if (shader == null || source == null) return;

        try (GlState ignored = new GlState()) {
            shader.setSampler("DiffuseSampler", source.getColorTextureId());
            if (bloom0 != null) shader.setSampler("Bloom0", bloom0.getColorTextureId());
            if (bloom1 != null) shader.setSampler("Bloom1", bloom1.getColorTextureId());
            if (bloom2 != null) shader.setSampler("Bloom2", bloom2.getColorTextureId());
            shader.safeGetUniform("BloomStrength").set(bloomStrength);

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
