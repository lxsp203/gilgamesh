package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;

/**
 * 一扇门的网格：内盘 + 车削的唇/喉部。
 *
 * <p>顶点格式仍然是 {@code POSITION_TEX_COLOR}，三个通道一个都不能浪费：
 * <ul>
 *   <li>Position —— 相对相机的世界坐标；</li>
 *   <li>UV0 —— 内盘是 -1..1 的盘面坐标，唇部是（绕圈 0..1，剖面 0..1）；</li>
 *   <li>Color —— r=seed、g=部件 id(+variant*0.1)、b=归一化半径、a=透明度。</li>
 * </ul>
 *
 * <p>b 通道那个「归一化半径」是这一版的关键：唇部把它传给着色器，唇就能和盘面
 * 共用同一个 {@code swirl()}。如果两段各画一套图案，接缝上必然出现一个干净的
 * 「塑料垫圈」——参考图里没有那种东西，它是一整片连续卷进去的光。
 *
 * <p>剖面参数与 {@code tools/preview_portal.py} 里的 PROFILE 必须保持一致：
 * 那边是设计稿，这边只是把同一组数字换成顶点。
 */
final class PortalMesh {
    /** 剖面：(剖面参数 v, 半径, 轴向 z)。半径归一化到门的半径。 */
    private static final float[][] PROFILE = {
            {0.00F, 1.000F, 0.010F},
            {0.40F, 0.976F, -0.020F},
            {0.75F, 0.932F, -0.070F},
            {1.00F, 0.900F, -0.150F},
    };
    /**
     * 绕轴的分段数。
     *
     * <p>20 段在满屏门阵下已经看不出棱；28 段会让顶点数涨 40%，
     * 而多出来的收益只在贴着镜头看单扇门时才看得出来。
     */
    static final int SEGMENTS = 20;

    static final float DISC_RADIUS = 0.925F;
    static final float DISC_Z = -0.145F;

    /** 门外晕的方片半边长，单位是门半径。和 portal.fsh 里 halo() 的 2.2 对齐。 */
    static final float HALO_RADIUS = 2.2F;

    static final float PART_DISC = 1.0F;
    static final float PART_LIP = 2.0F;
    static final float PART_HALO = 3.0F;

    private PortalMesh() {
    }

    /**
     * 一扇门的全部顶点。
     *
     * @param centre  门中心的相机相对坐标
     * @param right   门面内的一条轴
     * @param up      门面内的另一条轴
     * @param normal  门面法线
     * @param radius  门的半径（格）
     * @param seed    每扇门不同，驱动旋涡相位
     * @param variant 0..1，叠加到部件 id 的小数位里
     * @param alpha   整体透明度
     */
    static void emit(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                     float radius, float seed, float variant, float alpha) {
        // 先画外晕：它整片在门外面，晚画也不会盖住门，但早画能让后面的盘/唇压在它上面
        emitHalo(out, centre, right, up, normal, radius, seed, variant, alpha);
        emitDisc(out, centre, right, up, normal, radius, seed, variant, alpha);
        emitLip(out, centre, right, up, normal, radius, seed, variant, alpha);
    }

    /**
     * 门外晕：一张比门大一圈的方片，UV 直接给"以门半径为单位"的局部坐标，
     * 片元里 length(UV) = 1 就是门环。
     */
    private static void emitHalo(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                                 float radius, float seed, float variant, float alpha) {
        float r = HALO_RADIUS * radius;
        float part = PART_HALO + variant * 0.1F;
        // 稍微往门后挪一点，避免和唇的深度打架
        double z = -0.02D * radius;

        haloPoint(out, centre, right, up, normal, -r, -r, z, -HALO_RADIUS, -HALO_RADIUS, part, seed, alpha);
        haloPoint(out, centre, right, up, normal, r, -r, z, HALO_RADIUS, -HALO_RADIUS, part, seed, alpha);
        haloPoint(out, centre, right, up, normal, r, r, z, HALO_RADIUS, HALO_RADIUS, part, seed, alpha);

        haloPoint(out, centre, right, up, normal, -r, -r, z, -HALO_RADIUS, -HALO_RADIUS, part, seed, alpha);
        haloPoint(out, centre, right, up, normal, r, r, z, HALO_RADIUS, HALO_RADIUS, part, seed, alpha);
        haloPoint(out, centre, right, up, normal, -r, r, z, -HALO_RADIUS, HALO_RADIUS, part, seed, alpha);
    }

    private static void haloPoint(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                                  float x, float y, double z, float u, float v,
                                  float part, float seed, float alpha) {
        point(out, centre, right, up, normal, x, y, (float) z, u, v, 0.0F, part, seed, alpha);
    }

    private static void emitDisc(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                                 float radius, float seed, float variant, float alpha) {
        double r = DISC_RADIUS * radius;
        double z = DISC_Z * radius;
        float part = PART_DISC + variant * 0.1F;

        // 两个三角形；UV 直接给 -1..1 的盘面坐标（和 radius 无关），
        // 片元里 length(UV) 就是归一化半径。
        discPoint(out, centre, right, up, normal, -r, -r, z, -1.0F, -1.0F, part, seed, alpha);
        discPoint(out, centre, right, up, normal, r, -r, z, 1.0F, -1.0F, part, seed, alpha);
        discPoint(out, centre, right, up, normal, r, r, z, 1.0F, 1.0F, part, seed, alpha);

        discPoint(out, centre, right, up, normal, -r, -r, z, -1.0F, -1.0F, part, seed, alpha);
        discPoint(out, centre, right, up, normal, r, r, z, 1.0F, 1.0F, part, seed, alpha);
        discPoint(out, centre, right, up, normal, -r, r, z, -1.0F, 1.0F, part, seed, alpha);
    }

    private static void discPoint(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                                  double x, double y, double z, float u, float v,
                                  float part, float seed, float alpha) {
        point(out, centre, right, up, normal, (float) x, (float) y, (float) z, u, v, 0.0F,
                part, seed, alpha);
    }

    private static void emitLip(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                                float radius, float seed, float variant, float alpha) {
        float part = PART_LIP + variant * 0.1F;
        double step = Math.PI * 2.0D / SEGMENTS;

        for (int seg = 0; seg < SEGMENTS; seg++) {
            double a0 = seg * step;
            double a1 = (seg + 1) * step;
            float c0 = (float) Math.cos(a0);
            float s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1);
            float s1 = (float) Math.sin(a1);
            float u0 = seg / (float) SEGMENTS;
            float u1 = (seg + 1) / (float) SEGMENTS;

            for (int k = 0; k < PROFILE.length - 1; k++) {
                float v0 = PROFILE[k][0];
                float r0 = PROFILE[k][1] * radius;
                float z0 = PROFILE[k][2] * radius;
                float v1 = PROFILE[k + 1][0];
                float r1 = PROFILE[k + 1][1] * radius;
                float z1 = PROFILE[k + 1][2] * radius;

                // 一个四边形 → 两个三角形。这里必须写 6 个顶点：
                // QUADS 模式虽然收 4 个，但预览脚本按 TRIANGLES 跑，
                // 两边顶点顺序必须一致，否则预览和游戏会看到不同的东西。
                quad(out, centre, right, up, normal,
                        c0 * r0, s0 * r0, z0, u0, v0, PROFILE[k][1],
                        c0 * r1, s0 * r1, z1, u0, v1, PROFILE[k + 1][1],
                        c1 * r1, s1 * r1, z1, u1, v1, PROFILE[k + 1][1],
                        c1 * r0, s1 * r0, z0, u1, v0, PROFILE[k][1],
                        part, seed, alpha);
            }
        }
    }

    private static void quad(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                             float xa, float ya, float za, float ua, float va, float ra,
                             float xb, float yb, float zb, float ub, float vb, float rb,
                             float xc, float yc, float zc, float uc, float vc, float rc,
                             float xd, float yd, float zd, float ud, float vd, float rd,
                             float part, float seed, float alpha) {
        point(out, centre, right, up, normal, xa, ya, za, ua, va, ra, part, seed, alpha);
        point(out, centre, right, up, normal, xb, yb, zb, ub, vb, rb, part, seed, alpha);
        point(out, centre, right, up, normal, xc, yc, zc, uc, vc, rc, part, seed, alpha);

        point(out, centre, right, up, normal, xa, ya, za, ua, va, ra, part, seed, alpha);
        point(out, centre, right, up, normal, xc, yc, zc, uc, vc, rc, part, seed, alpha);
        point(out, centre, right, up, normal, xd, yd, zd, ud, vd, rd, part, seed, alpha);
    }

    /**
     * 局部坐标 → 世界（相机相对）坐标，然后写一个顶点。
     *
     * <p>局部坐标里 x 沿 right、y 沿 up、z 沿 normal；radius 已经在调用方乘过。
     */
    private static void point(VertexConsumer out, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal,
                              float x, float y, float z, float u, float v, float radial,
                              float part, float seed, float alpha) {
        double wx = centre.x + right.x * x + up.x * y + normal.x * z;
        double wy = centre.y + right.y * x + up.y * y + normal.y * z;
        double wz = centre.z + right.z * x + up.z * y + normal.z * z;

        out.vertex(wx, wy, wz)
                .uv(u, v)
                .color(seed, part, radial, alpha)
                .endVertex();
    }
}
