package dev.gilgamesh.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 天之锁的客户端表现。
 *
 * <p>两部分：
 * <ul>
 *   <li>16 条锁链 —— 沿直线生成的圆管，链节由 {@code chain.fsh} 的方环距离场画出；</li>
 *   <li>交汇点 —— 在束缚中心画一个发光的金色涡旋（{@code vortex.fsh}），
 *       表示空间被锁链打穿、向内扭曲。</li>
 * </ul>
 */
public final class ChainClient {
    private static final int SIDES = 8;
    private static final int SEGMENTS = 24;
    private static final float RADIUS = 0.055F;
    private static final float HEAD_RADIUS = 0.16F;
    private static final int EXTEND_TICKS = 5;
    /** 收到包后延迟多久才开始射链（毫秒）：先让 16 扇门开出来。 */
    private static final long GATE_LEAD_MS = 420L;

    private record Chain(Vec3 from, Vec3 to, long startMs, long endMs) {
    }

    /** 束缚中心的涡旋。 */
    private record Vortex(Vec3 centre, float size, long endMs) {
    }

    private static final List<Chain> CHAINS = new ArrayList<>();
    /** key = 中心点的量化坐标，避免 16 条链各画一个涡旋。 */
    private static final Map<Long, Vortex> VORTICES = new HashMap<>();
    /** 出膛闪光的 key（负数，和中心涡旋的哈希 key 不会撞）。 */
    private static long FLASH_KEY = -1L;

    private static ShaderInstance chainShader;
    private static ShaderInstance vortexShader;

    private ChainClient() {
    }

    public static void setShader(ShaderInstance value) {
        chainShader = value;
    }

    public static void setVortexShader(ShaderInstance value) {
        vortexShader = value;
    }

    /** 收到服务端包时调用。 */
    public static void add(Vec3 from, Vec3 to, Vec3 centre, int ticks) {
        long now = EffectClock.millis();
        long start = now + GATE_LEAD_MS;
        long end = now + ticks * 50L;

        CHAINS.add(new Chain(from, to, start, end));

        // 出膛闪光：锁链离开的那扇门闪一下（用负 key 与中心涡旋区分）
        VORTICES.put(FLASH_KEY--, new Vortex(from, 0.75F, now + 240L));

        // 16 条链共用同一个中心，量化后只保留一个涡旋；尺寸取穿出距离
        long key = (Math.round(centre.x * 2) * 73856093L)
                ^ (Math.round(centre.y * 2) * 19349663L)
                ^ (Math.round(centre.z * 2) * 83492791L);
        float size = (float) Math.max(1.4D, to.distanceTo(centre) * 0.70D);
        VORTICES.merge(key, new Vortex(centre, size, end),
                (a, b) -> new Vortex(a.centre(), Math.max(a.size(), b.size()), Math.max(a.endMs(), b.endMs())));
    }

    /** 外部触发一次短暂闪光（王之财宝的门口闪光也用它）。 */
    public static void flash(Vec3 position, float size, long millis) {
        VORTICES.put(FLASH_KEY--, new Vortex(position, size, EffectClock.millis() + millis));
    }

    public static void clear() {
        CHAINS.clear();
        VORTICES.clear();
    }

    /** 每客户端 tick：清掉过期的锁链和涡旋。 */
    public static void tick() {
        long now = EffectClock.millis();
        Iterator<Chain> chains = CHAINS.iterator();
        while (chains.hasNext()) {
            if (now > chains.next().endMs) chains.remove();
        }
        Iterator<Map.Entry<Long, Vortex>> vortices = VORTICES.entrySet().iterator();
        while (vortices.hasNext()) {
            if (now > vortices.next().getValue().endMs()) vortices.remove();
        }
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (CHAINS.isEmpty() && VORTICES.isEmpty()) return;

        Vec3 eye = event.getCamera().getPosition();
        Matrix4f viewProjection = new Matrix4f(event.getProjectionMatrix())
                .mul(event.getPoseStack().last().pose());
        long now = EffectClock.millis();

        try (GlState ignored = new GlState()) {
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableDepthTest();

            drawChains(viewProjection, eye, now);
            drawVortices(viewProjection, eye, now);
        }
    }

    private static void drawChains(Matrix4f viewProjection, Vec3 eye, long now) {
        if (chainShader == null || CHAINS.isEmpty()) return;

        RenderSystem.setShader(() -> chainShader);
        chainShader.safeGetUniform("ViewProjection").set(viewProjection);
        chainShader.safeGetUniform("Time").set(EffectClock.seconds());

        BufferBuilder buffer = RenderBuffers.begin(VertexFormat.Mode.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Chain chain : CHAINS) {
            drawChain(buffer, chain, eye, now);
        }
        BufferBuilder.RenderedBuffer mesh = buffer.end();
        if (!mesh.isEmpty()) BufferUploader.drawWithShader(mesh);
        else mesh.release();
    }

    private static void drawVortices(Matrix4f viewProjection, Vec3 eye, long now) {
        if (vortexShader == null || VORTICES.isEmpty()) return;

        RenderSystem.setShader(() -> vortexShader);
        vortexShader.safeGetUniform("ViewProjection").set(viewProjection);
        vortexShader.safeGetUniform("Time").set(EffectClock.seconds());

        Minecraft minecraft = Minecraft.getInstance();
        Vec3 right = new Vec3(0, 0, 1).cross(new Vec3(0, 1, 0)).normalize();
        net.minecraft.client.Camera camera = minecraft.gameRenderer.getMainCamera();
        right = new Vec3(-camera.getLeftVector().x(), -camera.getLeftVector().y(), -camera.getLeftVector().z());
        Vec3 up = new Vec3(camera.getUpVector().x(), camera.getUpVector().y(), camera.getUpVector().z());

        BufferBuilder buffer = RenderBuffers.begin(VertexFormat.Mode.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Vortex vortex : VORTICES.values()) {
            float fade = net.minecraft.util.Mth.clamp((vortex.endMs() - now) / 320.0F, 0.0F, 1.0F);
            if (fade <= 0.0F) continue;

            Vec3 p = vortex.centre().subtract(eye);
            float r = vortex.size() * 0.5F * fade;

            Vec3 rv = right.scale(r);
            Vec3 uv = up.scale(r);
            Vec3 p0 = p.subtract(rv).subtract(uv);
            Vec3 p1 = p.subtract(rv).add(uv);
            Vec3 p2 = p.add(rv).add(uv);
            Vec3 p3 = p.add(rv).subtract(uv);

            // 属性顺序 position → uv → color；alpha 用来和门同步淡出
            buffer.vertex(p0.x, p0.y, p0.z).uv(0.0F, 1.0F).color(1F, 1F, 1F, fade).endVertex();
            buffer.vertex(p1.x, p1.y, p1.z).uv(0.0F, 0.0F).color(1F, 1F, 1F, fade).endVertex();
            buffer.vertex(p2.x, p2.y, p2.z).uv(1.0F, 0.0F).color(1F, 1F, 1F, fade).endVertex();
            buffer.vertex(p3.x, p3.y, p3.z).uv(1.0F, 1.0F).color(1F, 1F, 1F, fade).endVertex();
        }
        BufferBuilder.RenderedBuffer mesh = buffer.end();
        if (!mesh.isEmpty()) BufferUploader.drawWithShader(mesh);
        else mesh.release();
    }

    private static void drawChain(BufferBuilder buffer, Chain chain, Vec3 eye, long now) {
        float progress = net.minecraft.util.Mth.clamp(
                (now - chain.startMs()) / (EXTEND_TICKS * 50.0F), 0.0F, 1.0F);
        if (progress <= 0.0F) return;

        float fade = net.minecraft.util.Mth.clamp((chain.endMs() - now) / 320.0F, 0.0F, 1.0F);
        if (fade <= 0.0F) return;

        Vec3 a = chain.from();
        Vec3 b = chain.from().add(chain.to().subtract(chain.from()).scale(progress));
        Vec3 axis = b.subtract(a);
        double length = axis.length();
        if (length < 1.0E-4D) return;

        // 重力下垂：链子不是直线，中段会往下坠一点，长度越长垂得越多（有上限）
        double sag = Math.min(1.1D, length * 0.055D);
        Vec3 down = new Vec3(0.0D, -1.0D, 0.0D);

        // 沿程采样，连带下垂
        Vec3[] pts = new Vec3[SEGMENTS + 1];
        double[] ts = new double[SEGMENTS + 1];
        for (int i = 0; i <= SEGMENTS; i++) {
            double t = i / (double) SEGMENTS;
            ts[i] = t;
            pts[i] = a.add(axis.scale(t)).add(down.scale(sag * 4.0D * t * (1.0D - t)));
        }

        // 链身：0 → 0.92，用 8 边
        int bodySegments = (int) Math.round(SEGMENTS * 0.92D);
        for (int s = 0; s < bodySegments; s++) {
            Vec3 p0 = pts[s];
            Vec3 p1 = pts[s + 1];
            Vec3 seg = p1.subtract(p0);
            if (seg.lengthSqr() < 1.0E-8D) continue;
            Vec3 dir = seg.normalize();

            Vec3 helper = Math.abs(dir.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 u = dir.cross(helper).normalize();
            Vec3 v = dir.cross(u).normalize();

            float t0 = (float) ts[s];
            float t1 = (float) ts[s + 1];
            double r0 = RADIUS;
            double r1 = RADIUS;

            for (int side = 0; side < SIDES; side++) {
                double ang0 = 2.0D * Math.PI * side / SIDES;
                double ang1 = 2.0D * Math.PI * (side + 1) / SIDES;

                Vec3 na = u.scale(Math.cos(ang0)).add(v.scale(Math.sin(ang0)));
                Vec3 nb = u.scale(Math.cos(ang1)).add(v.scale(Math.sin(ang1)));

                Vec3 c0 = p0.add(na.scale(r0)).subtract(eye);
                Vec3 c1 = p0.add(nb.scale(r0)).subtract(eye);
                Vec3 c2 = p1.add(nb.scale(r1)).subtract(eye);
                Vec3 c3 = p1.add(na.scale(r1)).subtract(eye);

                float u0 = side / (float) SIDES;
                float u1 = (side + 1) / (float) SIDES;

                vertex(buffer, c0, u0, t0, fade);
                vertex(buffer, c1, u1, t0, fade);
                vertex(buffer, c2, u1, t1, fade);
                vertex(buffer, c3, u0, t1, fade);
            }
        }

        // 楔形箭头：四棱锥（4 个面），顶点在最前端，底面比链身粗
        Vec3 tip = pts[SEGMENTS];
        Vec3 baseCentre = pts[bodySegments];
        Vec3 headAxis = tip.subtract(baseCentre);
        if (headAxis.lengthSqr() > 1.0E-8D) {
            Vec3 headDir = headAxis.normalize();
            Vec3 helper = Math.abs(headDir.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 hu = headDir.cross(helper).normalize();
            Vec3 hv = headDir.cross(hu).normalize();

            Vec3 apex = tip.subtract(eye);
            for (int side = 0; side < 4; side++) {
                double ang0 = Math.PI * 0.5D * side + Math.PI * 0.25D;
                double ang1 = ang0 + Math.PI * 0.5D;
                Vec3 n0 = hu.scale(Math.cos(ang0)).add(hv.scale(Math.sin(ang0)));
                Vec3 n1 = hu.scale(Math.cos(ang1)).add(hv.scale(Math.sin(ang1)));

                Vec3 p0 = baseCentre.add(n0.scale(HEAD_RADIUS)).subtract(eye);
                Vec3 p1 = baseCentre.add(n1.scale(HEAD_RADIUS)).subtract(eye);

                // uv.y 取 0.97 → 着色器按“实心楔形”渲染这一段
                vertex(buffer, p0, 0.0F, 0.97F, fade);
                vertex(buffer, p1, 1.0F, 0.97F, fade);
                vertex(buffer, apex, 1.0F, 0.99F, fade);
                vertex(buffer, apex, 0.0F, 0.99F, fade);
            }
        }
    }

    /** 链身等粗，靠近头部（arrowhead）逐渐变粗，最后一小段收成尖。 */
    private static double radius(float t) {
        if (t < 0.86F) return RADIUS;
        if (t < 0.93F) {
            double k = (t - 0.86F) / 0.07F;
            return RADIUS + (HEAD_RADIUS - RADIUS) * k;
        }
        double k = (t - 0.93F) / 0.07F;
        return HEAD_RADIUS * (1.0D - k);
    }

    private static void vertex(BufferBuilder buffer, Vec3 p, float u, float v, float alpha) {
        buffer.vertex(p.x, p.y, p.z).uv(u, v).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
    }
}
