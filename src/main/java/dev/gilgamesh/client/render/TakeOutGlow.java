package dev.gilgamesh.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * 取物动画里剑身上的那层**金光**（{@code takeout_glow.fsh}）。
 *
 * <p>没有几何形体：就是一帧一块正对镜头的方片，贴在剑身上，用加色混合往画面上"打光"。
 * 方片的「上」取剑轴（{@link TakeOutAnimation#gateUp()}）在镜头平面里的投影，
 * 所以光柱永远和剑身平行，不会随镜头俯仰歪掉。
 *
 * <p>强度 / 光柱长度都由 {@link TakeOutAnimation} 给（{@code glow()} / {@code reveal()}），
 * 绘制顺序放在剑之后：金光要**盖在剑刃上**，看起来才是剑自己在发亮。
 */
public final class TakeOutGlow {
    /** 方片半边长 = BASE + K × 剑的缩放：剑小的时候光也小。 */
    private static final float BASE_HALF = 0.14F;
    private static final float HALF_PER_SCALE = 0.40F;
    /** 整体增益：宁可淡一点，也不能把剑和门糊成一片白。 */
    private static final float GAIN = 0.95F;

    private static ShaderInstance shader;

    private TakeOutGlow() {
    }

    public static void setShader(ShaderInstance value) {
        shader = value;
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (shader == null) return;

        float intensity = TakeOutAnimation.glow();
        if (intensity <= 0.004F) return;
        double[] w = TakeOutAnimation.weapon();
        if (w == null) return;

        Camera camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        Vec3 centre = new Vec3(w[0], w[1], w[2]);
        Vec3 toCentre = centre.subtract(eye);
        if (toCentre.lengthSqr() < 1.0E-6D) return;
        Vec3 forward = toCentre.normalize();

        // 方片的「上」= 剑轴投影到镜头平面；「右」= 前 × 上，于是方片正对镜头。
        Vec3 up = TakeOutAnimation.gateUp().subtract(forward.scale(TakeOutAnimation.gateUp().dot(forward)));
        up = up.lengthSqr() < 1.0E-6D ? new Vec3(0.0D, 1.0D, 0.0D) : up.normalize();
        Vec3 right = forward.cross(up).normalize();

        float half = BASE_HALF + HALF_PER_SCALE * (float) w[3];
        Vec3 rv = right.scale(half);
        Vec3 uv = up.scale(half);

        // 用剑那一套视图矩阵（AFTER_SOLID_BLOCKS 抓的），保证金光和剑身严丝合缝地重合
        Matrix4f viewProjection = new Matrix4f(event.getProjectionMatrix())
                .mul(TakeOutAnimation.viewMatrix());

        try (GlState ignored = new GlState()) {
            RenderSystem.setShader(() -> shader);
            shader.safeGetUniform("ViewProjection").set(viewProjection);
            shader.safeGetUniform("Time").set(EffectClock.seconds());
            shader.safeGetUniform("Intensity").set(intensity * GAIN);
            shader.safeGetUniform("Reveal").set(TakeOutAnimation.reveal());

            // 混合必须走**裸 GL**：GlStateManager 的 blendFuncSeparate 带缓存，
            // 而门/锁链这些 pass 用裸 GL 动过混合，缓存可能已经和真实 GL 不一致 ——
            // 走 RenderSystem 的话这次设置会被判成"没变化"直接跳过，
            // 实际画出来就成了普通 alpha 混合（金光是实心色块，而不是加光）。
            int oldSrc = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
            int oldDst = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            int oldSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
            int oldDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);

            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableDepthTest();

            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendEquation(GL14.GL_FUNC_ADD);
            // 加色：只往画面上加光，不遮任何东西
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ONE);

            try {
                Vec3 p = centre.subtract(eye);
                Vec3 p0 = p.subtract(rv).subtract(uv);   // 左下
                Vec3 p1 = p.subtract(rv).add(uv);        // 左上
                Vec3 p2 = p.add(rv).add(uv);             // 右上
                Vec3 p3 = p.add(rv).subtract(uv);        // 右下

                BufferBuilder buffer = RenderBuffers.begin(VertexFormat.Mode.QUADS,
                        DefaultVertexFormat.POSITION_TEX_COLOR);
                // 顶点属性顺序必须和 JSON 里的 attributes 一致：Position → UV0 → Color
                buffer.vertex(p0.x, p0.y, p0.z).uv(0.0F, 1.0F).color(1F, 1F, 1F, 1F).endVertex();
                buffer.vertex(p1.x, p1.y, p1.z).uv(0.0F, 0.0F).color(1F, 1F, 1F, 1F).endVertex();
                buffer.vertex(p2.x, p2.y, p2.z).uv(1.0F, 0.0F).color(1F, 1F, 1F, 1F).endVertex();
                buffer.vertex(p3.x, p3.y, p3.z).uv(1.0F, 1.0F).color(1F, 1F, 1F, 1F).endVertex();
                BufferBuilder.RenderedBuffer mesh = buffer.end();
                if (!mesh.isEmpty()) BufferUploader.drawWithShader(mesh);
                else mesh.release();
            } finally {
                // 先用裸 GL 把真实状态放回去，再让 RenderSystem 的缓存和它对上，
                // 否则后面的原版手会继承这次加色混合。
                GL14.glBlendFuncSeparate(oldSrc, oldDst, oldSrcAlpha, oldDstAlpha);
                RenderSystem.blendFuncSeparate(oldSrc, oldDst, oldSrcAlpha, oldDstAlpha);
            }
        }
    }
}
