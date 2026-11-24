package dev.gilgamesh.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.gilgamesh.entity.ThrownWeaponEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 宝具光尾：沿着弹道生成的**三维光管**。
 *
 * <p>不是平面、也不是粒子：每个采样点长出一圈截面顶点（默认 8 边形），相邻两圈连成环带，
 * 所以它是一条真正有粗细、有体积的管子，从任何角度看都是圆的。
 *
 * <p>「发光体积」的错觉靠菲涅耳：每圈顶点的 alpha 按 {@code 1 - |法线·视线|} 算，
 * 正对镜头的部分接近透明、边缘最亮。这和发光圆柱在真实渲染里的样子一致，
 * 也避免了实心管子的“塑料感”。
 */
public final class TrailClient {
    /** 每个弹体保留多少个采样点。 */
    private static final int TRAIL_LENGTH = 6;
    /** 截面边数。 */
    private static final int SIDES = 12;
    /** 管子半径（格）：全程一致，做成一条细线。 */
    private static final float RADIUS = 0.075F;
    /** 离相机多近的采样点跳过（弹道起点在身后的门里）。 */
    private static final double MIN_CAMERA_DISTANCE = 1.2D;

    private static final float[] GOLD = {0.95F, 0.60F, 0.16F};
    private static final float[] AMBER = {0.92F, 0.42F, 0.06F};

    private static final Map<Integer, Deque<Vec3>> TRAILS = new HashMap<>();
    private static ShaderInstance shader;

    private TrailClient() {
    }

    public static void setShader(ShaderInstance value) {
        shader = value;
    }

    public static void clear() {
        TRAILS.clear();
    }

    /** 每客户端 tick 采样位置。 */
    public static void tick(Minecraft minecraft) {
        if (minecraft.level == null) {
            TRAILS.clear();
            return;
        }
        Set<Integer> alive = new HashSet<>();
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof ThrownWeaponEntity)) continue;
            alive.add(entity.getId());
            Deque<Vec3> points = TRAILS.computeIfAbsent(entity.getId(), ignored -> new ArrayDeque<>());
            Vec3 now = entity.position();
            if (points.isEmpty() || points.peekLast().distanceToSqr(now) > 1.0E-4D) {
                points.addLast(now);
            }
            while (points.size() > TRAIL_LENGTH) {
                points.removeFirst();
            }
        }
        TRAILS.keySet().retainAll(alive);
    }

    public static void render(RenderLevelStageEvent event) {
        if (shader == null || TRAILS.isEmpty()) return;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;

        Vec3 eye = event.getCamera().getPosition();
        Matrix4f viewProjection = new Matrix4f(event.getProjectionMatrix())
                .mul(event.getPoseStack().last().pose());

        try (GlState ignored = new GlState()) {
            RenderSystem.setShader(() -> shader);
            shader.safeGetUniform("ViewProjection").set(viewProjection);
            shader.safeGetUniform("Time").set(EffectClock.seconds());
            shader.safeGetUniform("Intensity").set(1.0F);

            // 普通 alpha 混合，而不是加法。
            // 加法在白天会三通道一起截断成白色（天空本身就 0.6~0.95 亮），
            // 只有夜里才显得金；alpha 混合是“盖一层金上去”，白天也能看出金色。
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableDepthTest();

            BufferBuilder buffer = RenderBuffers.begin(VertexFormat.Mode.QUADS,
                    DefaultVertexFormat.POSITION_TEX_COLOR);
            for (Deque<Vec3> deque : TRAILS.values()) {
                tube(buffer, deque, eye);
            }
            BufferBuilder.RenderedBuffer mesh = buffer.end();
            if (!mesh.isEmpty()) BufferUploader.drawWithShader(mesh);
            else mesh.release();

            blendDebug();
        }
    }

    /** 把一串采样点连成三维管子。 */
    private static void tube(BufferBuilder buffer, Deque<Vec3> deque, Vec3 eye) {
        int count = deque.size();
        if (count < 2) return;
        Vec3[] points = deque.toArray(new Vec3[0]);

        for (int i = 0; i < count - 1; i++) {
            Vec3 a = points[i];
            Vec3 b = points[i + 1];

            if (a.distanceTo(eye) < MIN_CAMERA_DISTANCE || b.distanceTo(eye) < MIN_CAMERA_DISTANCE) continue;

            Vec3 axis = b.subtract(a);
            if (axis.lengthSqr() < 1.0E-7D) continue;
            axis = axis.normalize();

            // 构造与轴垂直的两个基向量
            Vec3 helper = Math.abs(axis.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 u = axis.cross(helper).normalize();
            Vec3 v = axis.cross(u).normalize();

            float t0 = i / (float) (count - 1);
            float t1 = (i + 1) / (float) (count - 1);
            double r0 = radius(t0);
            double r1 = radius(t1);

            for (int side = 0; side < SIDES; side++) {
                double a0 = 2.0D * Math.PI * side / SIDES;
                double a1 = 2.0D * Math.PI * (side + 1) / SIDES;

                Vec3 n0 = u.scale(Math.cos(a0)).add(v.scale(Math.sin(a0)));
                Vec3 n1 = u.scale(Math.cos(a1)).add(v.scale(Math.sin(a1)));

                // 一圈（采样点 a）与本圈（采样点 b）各取相邻两个顶点，拼出一个四边形
                Vec3 pa0 = a.add(n0.scale(r0)).subtract(eye);
                Vec3 pa1 = a.add(n1.scale(r0)).subtract(eye);
                Vec3 pb1 = b.add(n1.scale(r1)).subtract(eye);
                Vec3 pb0 = b.add(n0.scale(r1)).subtract(eye);

                float rimA0 = rim(n0, a, eye);
                float rimA1 = rim(n1, a, eye);
                float rimB0 = rim(n0, b, eye);
                float rimB1 = rim(n1, b, eye);

                float alphaA0 = alpha(rimA0, t0);
                float alphaA1 = alpha(rimA1, t0);
                float alphaB0 = alpha(rimB0, t1);
                float alphaB1 = alpha(rimB1, t1);

                float u0 = side / (float) SIDES;
                float u1 = (side + 1) / (float) SIDES;

                vertex(buffer, pa0, u0, t0, colour(t0, rimA0), alphaA0);
                vertex(buffer, pa1, u1, t0, colour(t0, rimA1), alphaA1);
                vertex(buffer, pb1, u1, t1, colour(t1, rimB1), alphaB1);
                vertex(buffer, pb0, u0, t1, colour(t1, rimB0), alphaB0);
            }
        }
    }

    /** 菲涅耳边缘强度：0 = 正对镜头，1 = 完全侧对。 */
    private static float rim(Vec3 normal, Vec3 point, Vec3 eye) {
        Vec3 toEye = eye.subtract(point);
        if (toEye.lengthSqr() < 1.0E-6D) return 0.0F;
        double facing = Math.abs(normal.normalize().dot(toEye.normalize()));
        return (float) Math.pow(1.0D - facing, 1.6D);
    }

    /** 由边缘强度与纵向位置得到透明度。 */
    private static float alpha(float rim, float t) {
        double fade = t * t;
        return (float) Math.min(0.75D, rim * fade * 0.90D + 0.020D);
    }

    /**
     * 管子半径：全程一致，就是一条等粗的线。
     *
     * <p>不用纺锤形（两头收尖），也不做头粗尾细 —— 那两种从侧面看都会变成箭头。
     * 亮度上仍然靠 alpha 的 t² 做尾部淡出，形状本身保持等粗。
     */
    private static double radius(float t) {
        return RADIUS;
    }

    /** 诊断：确认绘制那一刻 GL 的混合状态真的是我们设的那样。 */
    private static long lastBlendDebug;

    private static void blendDebug() {
        long now = System.currentTimeMillis();
        if (now - lastBlendDebug < 3000L) return;
        lastBlendDebug = now;
        dev.gilgamesh.util.Debug.log(
                "tube gl: blend={} srcRgb=0x{} dstRgb=0x{}",
                GL11.glIsEnabled(GL11.GL_BLEND),
                Integer.toHexString(GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB)),
                Integer.toHexString(GL11.glGetInteger(GL14.GL_BLEND_DST_RGB)));
    }

    /**
     * 颜色：金色打底，越靠近边缘越混入白色。
     *
     * <p>门之所以看起来发白，是因为 gate.fsh 里除了金色还有白色亮环和高光。
     * 拖尾如果只有纯金色，在加法混合下红色先饱和，就会显得比门更橙、更“脏”。
     *
     * @param t    沿弹道的参数
     * @param rim  该顶点的菲涅耳强度（0 正对镜头，1 边缘）
     */
    private static float[] colour(float t, double rim) {
        double white = Math.min(1.0D, rim * 0.35D);
        return new float[]{
                (float) (GOLD[0] + (1.00F - GOLD[0]) * white),
                (float) (GOLD[1] + (0.97F - GOLD[1]) * white),
                (float) (GOLD[2] + (0.90F - GOLD[2]) * white),
        };
    }

    private static void vertex(BufferBuilder buffer, Vec3 p, float u, float v, float[] c, float alpha) {
        // 属性顺序必须是 position → uv → color
        buffer.vertex(p.x, p.y, p.z).uv(u, v).color(c[0], c[1], c[2], alpha).endVertex();
    }
}
