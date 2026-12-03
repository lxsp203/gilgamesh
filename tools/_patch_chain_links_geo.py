# -*- coding: utf-8 -*-
"""把天之锁从「圆管 + 方环距离场」换成「一节一节的立体链环」。

几何算法与 tools/emu_chain_links.py 一致（那边先验过比例）。
"""

from pathlib import Path

P = Path(__file__).resolve().parents[1] / "src/main/java/dev/gilgamesh/client/render/ChainClient.java"

OLD_CONST = """    private static final int SIDES = 10;
    private static final int SEGMENTS = 24;
    private static final float RADIUS = 0.140F;"""

NEW_CONST = """    private static final int SEGMENTS = 24;
    private static final float RADIUS = 0.140F;
    /** 链环：长半轴 / 短半轴 / 环管半径 / 环间距（都是格）。 */
    private static final float LINK_LONG = 0.42F;
    private static final float LINK_SHORT = 0.26F;
    private static final float LINK_TUBE = 0.058F;
    private static final float LINK_SPACING = 0.36F;
    private static final int LINK_PATH = 16;
    private static final int LINK_SIDES = 6;"""

OLD_BODY_START = """        // 链身：0 → 0.92，用 8 边
        int bodySegments = (int) Math.round(SEGMENTS * 0.92D);"""

NEW_BODY = """        // 链身：一节一节的立体链环（交替 90° 旋转，环环相扣）
        double curveLength = 0.0D;
        for (int i = 0; i < SEGMENTS; i++) {
            curveLength += pts[i].distanceTo(pts[i + 1]);
        }
        Vec3 chainDir = b.subtract(a).normalize();
        Vec3 helper = Math.abs(chainDir.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 ringU = chainDir.cross(helper).normalize();
        Vec3 ringV = chainDir.cross(ringU).normalize();

        int linkCount = Math.max(2, (int) Math.round(curveLength / LINK_SPACING));
        for (int i = 0; i < linkCount; i++) {
            double f = (i + 0.5D) / linkCount;
            // 在折线上取中心点（带下垂）
            int seg = Math.min(SEGMENTS - 1, (int) (f * SEGMENTS));
            double local = f * SEGMENTS - seg;
            Vec3 centre = pts[seg].add(pts[seg + 1].subtract(pts[seg]).scale(local));
            Vec3 tangent = pts[seg + 1].subtract(pts[seg]).normalize();
            Vec3 perp = (i % 2 == 0) ? ringU : ringV;
            emitLink(buffer, centre, tangent, perp, fade, eye);
        }

        int bodySegments = (int) Math.round(SEGMENTS * 0.92D);"""

HELPER = '''
    /** 一节链环：沿圆角椭圆路径扫一圈小圆管，放在 centre 处、两轴为 dir / perp。 */
    private static void emitLink(BufferBuilder buffer, Vec3 centre, Vec3 dir, Vec3 perp,
                                 float fade, Vec3 eye) {
        Vec3[] path = new Vec3[LINK_PATH];
        Vec3[] tans = new Vec3[LINK_PATH];
        for (int i = 0; i < LINK_PATH; i++) {
            double ang = Math.PI * 2.0D * i / LINK_PATH;
            double c = Math.cos(ang);
            double s = Math.sin(ang);
            // 超椭圆指数 3 → 圆角方环
            double x = Math.copySign(Math.pow(Math.abs(c), 2.0D / 3.0D), c) * LINK_LONG;
            double y = Math.copySign(Math.pow(Math.abs(s), 2.0D / 3.0D), s) * LINK_SHORT;
            path[i] = centre.add(dir.scale(x)).add(perp.scale(y));
        }
        for (int i = 0; i < LINK_PATH; i++) {
            Vec3 t = path[(i + 1) % LINK_PATH].subtract(path[(i + LINK_PATH - 1) % LINK_PATH]);
            tans[i] = t.lengthSqr() < 1.0E-9D ? dir : t.normalize();
        }

        for (int i = 0; i < LINK_PATH; i++) {
            Vec3 p0 = path[i];
            Vec3 p1 = path[(i + 1) % LINK_PATH];
            Vec3 t0 = tans[i];
            Vec3 t1 = tans[(i + 1) % LINK_PATH];

            Vec3 h0 = Math.abs(t0.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 n0 = t0.cross(h0).normalize();
            Vec3 b0 = t0.cross(n0).normalize();
            Vec3 h1 = Math.abs(t1.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 n1 = t1.cross(h1).normalize();
            Vec3 b1 = t1.cross(n1).normalize();

            float v0 = i / (float) LINK_PATH;
            float v1 = (i + 1) / (float) LINK_PATH;

            for (int side = 0; side < LINK_SIDES; side++) {
                double a0 = Math.PI * 2.0D * side / LINK_SIDES;
                double a1 = Math.PI * 2.0D * (side + 1) / LINK_SIDES;

                Vec3 c0 = p0.add(n0.scale(Math.cos(a0)).add(b0.scale(Math.sin(a0))).scale(LINK_TUBE));
                Vec3 c1 = p0.add(n0.scale(Math.cos(a1)).add(b0.scale(Math.sin(a1))).scale(LINK_TUBE));
                Vec3 c2 = p1.add(n1.scale(Math.cos(a1)).add(b1.scale(Math.sin(a1))).scale(LINK_TUBE));
                Vec3 c3 = p1.add(n1.scale(Math.cos(a0)).add(b1.scale(Math.sin(a0))).scale(LINK_TUBE));

                vertex(buffer, c0.subtract(eye), (float) (Math.cos(a0) * 0.5D + 0.5D), v0, fade, 1.0F);
                vertex(buffer, c1.subtract(eye), (float) (Math.cos(a1) * 0.5D + 0.5D), v0, fade, 1.0F);
                vertex(buffer, c2.subtract(eye), (float) (Math.cos(a1) * 0.5D + 0.5D), v1, fade, 1.0F);
                vertex(buffer, c3.subtract(eye), (float) (Math.cos(a0) * 0.5D + 0.5D), v1, fade, 1.0F);
            }
        }
    }
'''


def main():
    text = P.read_text(encoding="utf-8")

    assert OLD_CONST in text, "constants not found"
    text = text.replace(OLD_CONST, NEW_CONST, 1)

    assert OLD_BODY_START in text, "body block not found"
    text = text.replace(OLD_BODY_START, NEW_BODY, 1)

    # 在 vertex() 前面插入 emitLink
    anchor = "    private static void vertex(BufferBuilder buffer"
    assert anchor in text
    text = text.replace(anchor, HELPER + "\n" + anchor, 1)

    P.write_text(text, encoding="utf-8")
    print("chain geometry replaced")


if __name__ == "__main__":
    main()
