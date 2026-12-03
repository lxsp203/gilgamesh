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
    private static final int SEGMENTS = 24;
    private static final float RADIUS = 0.140F;
    /** 链环：长半轴 / 短半轴 / 环管半径 / 环间距（都是格）。 */
    private static final float LINK_LONG = 0.145F;
    private static final float LINK_SHORT = 0.088F;
    private static final float LINK_TUBE = 0.021F;
    private static final float LINK_SPACING = 0.120F;
    /**
     * 单条链最多多少节。
     *
     * <p>这是天之锁掉帧的根源：原来 {@code linkCount = curveLength / LINK_SPACING}
     * 没有上限，一条 12 格的链是 100 节，而末影龙那种（门半径 19 + 穿透 9.6）
     * 长度接近 29 格 → **239 节**。每节 96 个四边形，16 条链加起来是
     * 上百万顶点/帧，比 150 扇门还贵十倍。
     *
     * <p>封顶之后**节距和链节尺寸按同一比例放大**（见 drawChain 里的 scale），
     * 所以链条在任何长度下仍然是连续的一串环，不会因为节数变少而断开。
     */
    private static final int MAX_LINKS = 40;

    /** 近处的链：路径 10 段 × 截面 4 边。 */
    private static final int LINK_PATH_NEAR = 10;
    private static final int LINK_SIDES_NEAR = 4;
    /** 远处的链：6 × 3。链节在这个尺度下只有几个像素，降档看不出来。 */
    private static final int LINK_PATH_FAR = 6;
    private static final int LINK_SIDES_FAR = 3;
    /** 超过这个距离（格）的链走低一档的分辨率。 */
    private static final double LINK_LOD_DISTANCE = 14.0D;
    /** 数组要按最高档开。 */
    private static final int LINK_PATH_MAX = LINK_PATH_NEAR;

    // ---- emitLink 的复用缓冲（避免每节每帧分配）----
    private static final double[] PX = new double[LINK_PATH_MAX];
    private static final double[] PY = new double[LINK_PATH_MAX];
    private static final double[] PZ = new double[LINK_PATH_MAX];
    private static final double[] TX = new double[LINK_PATH_MAX];
    private static final double[] TY = new double[LINK_PATH_MAX];
    private static final double[] TZ = new double[LINK_PATH_MAX];
    private static final double[] NA = new double[3];
    private static final double[] NB = new double[3];
    private static final double[] BA = new double[3];
    private static final double[] BB = new double[3];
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

        // 每节大约 3.2 个管径长：链条越长链节越多，观感才一致
        float links = net.minecraft.util.Mth.clamp(
                (float) (chain.from().distanceTo(chain.to()) / (RADIUS * 3.2)), 4.0F, 40.0F) / 64.0F;

        Vec3 a = chain.from();
        Vec3 b = chain.from().add(chain.to().subtract(chain.from()).scale(progress));
        Vec3 axis = b.subtract(a);
        double length = axis.length();
        if (length < 1.0E-4D) return;

        // 链子是**绷直**的：从门里笔直射出去。
        //
        // 原来这里有一个重力下垂：
        //     sag = min(1.1, length * 0.055)
        //     pts[i] = a + axis*t + down * sag * 4t(1-t)
        // 那个 4t(1-t) 是抛物线，中段垂得最多 —— 看起来像一挂垂下来的链子，
        // 而不是被宝具射出去、钉住目标的锁链。参考图里每一根都是拉直的。
        Vec3[] pts = new Vec3[SEGMENTS + 1];
        for (int i = 0; i <= SEGMENTS; i++) {
            double t = i / (double) SEGMENTS;
            pts[i] = a.add(axis.scale(t));
        }

        // 链身：一节一节的立体链环（交替 90° 旋转，环环相扣）
        double curveLength = 0.0D;
        for (int i = 0; i < SEGMENTS; i++) {
            curveLength += pts[i].distanceTo(pts[i + 1]);
        }
        Vec3 chainDir = b.subtract(a).normalize();
        Vec3 axisHelper = Math.abs(chainDir.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 ringU = chainDir.cross(axisHelper).normalize();
        Vec3 ringV = chainDir.cross(ringU).normalize();

        int linkCount = Math.max(2, (int) Math.round(curveLength / LINK_SPACING));
        // 节数封顶：链条太长就把节距拉开，同时把链节等比放大。
        // 两者按同一比例变，所以"链节长度 / 节距"始终不变 —— 看上去还是同一串环，
        // 只是末影龙身上那一串的每个环更大、更少。
        double spacing = Math.max(LINK_SPACING, curveLength / MAX_LINKS);
        double scale = spacing / LINK_SPACING;
        linkCount = Math.min(linkCount, MAX_LINKS);

        // 分辨率按这条链到镜头的距离降档
        Vec3 chainMid = a.add(axis.scale(0.5D));
        boolean near = chainMid.distanceToSqr(eye) < LINK_LOD_DISTANCE * LINK_LOD_DISTANCE;
        int pathCount = near ? LINK_PATH_NEAR : LINK_PATH_FAR;
        int sides = near ? LINK_SIDES_NEAR : LINK_SIDES_FAR;

        for (int i = 0; i < linkCount; i++) {
            // 链环铺满全程的 98%：末端不再留 10% 给尖刺，而是直接收进地面那扇门里。
            // 留 2% 是为了让最后一环别戳出门面。
            double f = (i + 0.5D) / linkCount * 0.98D;
            // 在折线上取中心点
            int seg = Math.min(SEGMENTS - 1, (int) (f * SEGMENTS));
            double local = f * SEGMENTS - seg;
            Vec3 centre = pts[seg].add(pts[seg + 1].subtract(pts[seg]).scale(local));
            Vec3 tangent = pts[seg + 1].subtract(pts[seg]).normalize();
            Vec3 perp = (i % 2 == 0) ? ringU : ringV;
            emitLink(buffer, centre, tangent, perp, fade, eye, scale, pathCount, sides);
        }

        // 末端**不再画尖刺**。参考图里的链子是从上门穿过目标、扎进地面的那扇门，
        // 收尾是"插进门里"，收成一个尖头是我自己加的，已经去掉。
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


    /**
     * 一节链环：沿圆角椭圆路径扫一圈小圆管，放在 centre 处、两轴为 dir / perp。
     *
     * <p>原来这里每节都 {@code new Vec3[LINK_PATH]} ×2 加 32 个 Vec3 ——
     * 100 节 × 16 条链 = 每帧五万多个对象。现在路径/切线放在复用的 double 数组里，
     * 内层循环只用裸 double，一帧下来零分配。
     *
     * @param scale  链节放大倍数（长链的节距被拉开时，链节同步放大，环才不会断开）
     */
    private static void emitLink(BufferBuilder buffer, Vec3 centre, Vec3 dir, Vec3 perp,
                                 float fade, Vec3 eye, double scale, int pathCount, int sides) {
        double longR = LINK_LONG * scale;
        double shortR = LINK_SHORT * scale;
        // 管径**不**跟节距等比放大：节距拉开是为了减少节数，
        // 但粗细是观感问题 —— 等比放大后普通生物的链子直径会从 0.042 拉到 0.105，
        // 看起来像一根管子。这里只温和增长：普通生物约 0.058，末影龙约 0.11。
        double tube = LINK_TUBE * (0.50D + 0.35D * scale);

        for (int i = 0; i < pathCount; i++) {
            double ang = Math.PI * 2.0D * i / pathCount;
            double c = Math.cos(ang);
            double s = Math.sin(ang);
            // 超椭圆指数 3 → 圆角方环
            double x = Math.copySign(Math.pow(Math.abs(c), 2.0D / 3.0D), c) * longR;
            double y = Math.copySign(Math.pow(Math.abs(s), 2.0D / 3.0D), s) * shortR;
            PX[i] = centre.x + dir.x * x + perp.x * y;
            PY[i] = centre.y + dir.y * x + perp.y * y;
            PZ[i] = centre.z + dir.z * x + perp.z * y;
        }

        for (int i = 0; i < pathCount; i++) {
            int prev = (i + pathCount - 1) % pathCount;
            int next = (i + 1) % pathCount;
            double dx = PX[next] - PX[prev];
            double dy = PY[next] - PY[prev];
            double dz = PZ[next] - PZ[prev];
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1.0E-9D) {
                TX[i] = dir.x;
                TY[i] = dir.y;
                TZ[i] = dir.z;
            } else {
                TX[i] = dx / len;
                TY[i] = dy / len;
                TZ[i] = dz / len;
            }
        }

        for (int i = 0; i < pathCount; i++) {
            int j = (i + 1) % pathCount;
            frame(TX[i], TY[i], TZ[i], NA, BA);
            frame(TX[j], TY[j], TZ[j], NB, BB);

            float v0 = i / (float) pathCount;
            float v1 = (i + 1) / (float) pathCount;

            for (int side = 0; side < sides; side++) {
                double a0 = Math.PI * 2.0D * side / sides;
                double a1 = Math.PI * 2.0D * (side + 1) / sides;
                double ca0 = Math.cos(a0);
                double sa0 = Math.sin(a0);
                double ca1 = Math.cos(a1);
                double sa1 = Math.sin(a1);

                // p0 上的截面两点、p1 上的截面两点
                double x0 = PX[i] + (NA[0] * ca0 + BA[0] * sa0) * tube - eye.x;
                double y0 = PY[i] + (NA[1] * ca0 + BA[1] * sa0) * tube - eye.y;
                double z0 = PZ[i] + (NA[2] * ca0 + BA[2] * sa0) * tube - eye.z;

                double x1 = PX[i] + (NA[0] * ca1 + BA[0] * sa1) * tube - eye.x;
                double y1 = PY[i] + (NA[1] * ca1 + BA[1] * sa1) * tube - eye.y;
                double z1 = PZ[i] + (NA[2] * ca1 + BA[2] * sa1) * tube - eye.z;

                double x2 = PX[j] + (NB[0] * ca1 + BB[0] * sa1) * tube - eye.x;
                double y2 = PY[j] + (NB[1] * ca1 + BB[1] * sa1) * tube - eye.y;
                double z2 = PZ[j] + (NB[2] * ca1 + BB[2] * sa1) * tube - eye.z;

                double x3 = PX[j] + (NB[0] * ca0 + BB[0] * sa0) * tube - eye.x;
                double y3 = PY[j] + (NB[1] * ca0 + BB[1] * sa0) * tube - eye.y;
                double z3 = PZ[j] + (NB[2] * ca0 + BB[2] * sa0) * tube - eye.z;

                float u0 = (float) (ca0 * 0.5D + 0.5D);
                float u1 = (float) (ca1 * 0.5D + 0.5D);

                vertex(buffer, x0, y0, z0, u0, v0, fade);
                vertex(buffer, x1, y1, z1, u1, v0, fade);
                vertex(buffer, x2, y2, z2, u1, v1, fade);
                vertex(buffer, x3, y3, z3, u0, v1, fade);
            }
        }
    }

    /** 沿着切线构造截面的一对正交轴，写进给定的三元数组（不分配）。 */
    private static void frame(double tx, double ty, double tz, double[] outN, double[] outB) {
        // 选一个和切线不平行的参考轴
        double hx = 0.0D;
        double hy = 1.0D;
        double hz = 0.0D;
        if (Math.abs(ty) > 0.9D) {
            hx = 1.0D;
            hy = 0.0D;
        }
        // n = t × h
        double nx = ty * hz - tz * hy;
        double ny = tz * hx - tx * hz;
        double nz = tx * hy - ty * hx;
        double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < 1.0E-9D) {
            nx = 1.0D;
            ny = 0.0D;
            nz = 0.0D;
            nl = 1.0D;
        }
        nx /= nl;
        ny /= nl;
        nz /= nl;
        // b = t × n
        outB[0] = ty * nz - tz * ny;
        outB[1] = tz * nx - tx * nz;
        outB[2] = tx * ny - ty * nx;
        double bl = Math.sqrt(outB[0] * outB[0] + outB[1] * outB[1] + outB[2] * outB[2]);
        if (bl > 1.0E-9D) {
            outB[0] /= bl;
            outB[1] /= bl;
            outB[2] /= bl;
        }
        outN[0] = nx;
        outN[1] = ny;
        outN[2] = nz;
    }

    private static void vertex(BufferBuilder buffer, Vec3 p, float u, float v, float alpha, float links) {
        // r 通道带「链节密度」：着色器用它决定链节大小，否则只能写死，
        // 链条一长链节就被拉成细丝。
        buffer.vertex(p.x, p.y, p.z).uv(u, v).color(links, 1.0F, 1.0F, alpha).endVertex();
    }

    /** 裸坐标版本：省掉内层循环里 `p.subtract(eye)` 产生的 Vec3。 */
    private static void vertex(BufferBuilder buffer, double x, double y, double z,
                               float u, float v, float alpha) {
        buffer.vertex((float) x, (float) y, (float) z)
                .uv(u, v)
                .color(1.0F, 1.0F, 1.0F, alpha)
                .endVertex();
    }
}
