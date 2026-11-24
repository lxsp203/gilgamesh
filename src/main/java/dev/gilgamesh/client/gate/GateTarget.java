package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

/**
 * 单级纹理的离屏目标。
 *
 * <p>照抄 Jujutsu-Cats 的 EffectTarget：{@link TextureTarget} 默认会带 mip 设置，
 * 采样时如果 mip 链不完整会直接返回黑色 —— 这是之前多目标泛光黑屏最可能的原因。
 *
 * <p>另外 {@link #destroyBuffers()} 会判断当前绑定的帧缓冲是不是自己，
 * 避免销毁目标时把正在使用的帧缓冲一起解绑（会整帧黑屏）。
 */
final class GateTarget extends TextureTarget {
    GateTarget(int width, int height, boolean depth, boolean onMac) {
        super(width, height, depth, onMac);

        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);

        singleLevel(getColorTextureId());
        if (depth) singleLevel(getDepthTextureId());

        RenderSystem.activeTexture(active);
        GL13.glActiveTexture(active);
        RenderSystem.bindTexture(texture);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
    }

    private static void singleLevel(int texture) {
        RenderSystem.bindTexture(texture);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
    }

    @Override
    public void destroyBuffers() {
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int owned = frameBufferId;

        super.destroyBuffers();

        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read == owned ? 0 : read);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw == owned ? 0 : draw);
    }
}
