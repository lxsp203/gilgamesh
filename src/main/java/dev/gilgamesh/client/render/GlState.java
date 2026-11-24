package dev.gilgamesh.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

/**
 * 保存并恢复一次特效 pass 改过的 GL 状态。
 *
 * <p>1.20.1 的 RenderSystem 有自己的一份状态缓存，和真实 GL 可能不同步；
 * 所以构造时先按真实状态把缓存对齐，关闭时再统一走 RenderSystem 恢复。
 */
public final class GlState implements AutoCloseable {
    private final ShaderInstance shader = RenderSystem.getShader();
    private final EffectSamplers samplers = new EffectSamplers();
    private final boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
    private final boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    private final boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    private final boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    private final int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
    private final int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
    private final int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
    private final int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
    private final int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
    private final int equation = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
    private final int alphaEquation = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);

    public GlState() {
        if (blend) RenderSystem.enableBlend();
        else RenderSystem.disableBlend();
        if (cull) RenderSystem.enableCull();
        else RenderSystem.disableCull();
        if (depth) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();
        RenderSystem.depthMask(depthWrite);
        RenderSystem.depthFunc(depthFunc);
        RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
        RenderSystem.blendEquation(equation);
    }

    @Override
    public void close() {
        RenderSystem.depthMask(depthWrite);
        RenderSystem.depthFunc(depthFunc);
        if (depth) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();
        if (cull) RenderSystem.enableCull();
        else RenderSystem.disableCull();
        RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
        if (blend) RenderSystem.enableBlend();
        else RenderSystem.disableBlend();
        RenderSystem.blendEquation(alphaEquation);
        RenderSystem.setShader(() -> shader);
        samplers.close();
    }
}
