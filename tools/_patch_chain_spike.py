# -*- coding: utf-8 -*-
"""链环缩小 + 链头改回明显的尖刺。"""

from pathlib import Path

P = Path(__file__).resolve().parents[1] / "src/main/java/dev/gilgamesh/client/render/ChainClient.java"

OLD_CONST = """    private static final float LINK_LONG = 0.42F;
    private static final float LINK_SHORT = 0.26F;
    private static final float LINK_TUBE = 0.058F;
    private static final float LINK_SPACING = 0.36F;"""

NEW_CONST = """    private static final float LINK_LONG = 0.24F;
    private static final float LINK_SHORT = 0.145F;
    private static final float LINK_TUBE = 0.036F;
    private static final float LINK_SPACING = 0.20F;"""

OLD_LOOP = """        int linkCount = Math.max(2, (int) Math.round(curveLength / LINK_SPACING));
        for (int i = 0; i < linkCount; i++) {
            double f = (i + 0.5D) / linkCount;"""

NEW_LOOP = """        int linkCount = Math.max(2, (int) Math.round(curveLength / LINK_SPACING));
        for (int i = 0; i < linkCount; i++) {
            // 链环只铺到 90%，最后 10% 留给链头的尖刺
            double f = (i + 0.5D) / linkCount * 0.90D;"""

OLD_HEAD = """        int bodySegments = (int) Math.round(SEGMENTS * 0.92D);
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
                vertex(buffer, p0, 0.0F, 0.97F, fade, links);
                vertex(buffer, p1, 1.0F, 0.97F, fade, links);
                vertex(buffer, apex, 1.0F, 0.99F, fade, links);
                vertex(buffer, apex, 0.0F, 0.99F, fade, links);
            }
        }
    }"""

NEW_HEAD = """        // 链头：从 90% 处收成一枚尖刺，扎进地面（参考图里最底下那截）
        int spikeFrom = (int) Math.round(SEGMENTS * 0.90D);
        Vec3 spikeBase = pts[spikeFrom];
        Vec3 spikeTip = pts[SEGMENTS];
        Vec3 spikeAxis = spikeTip.subtract(spikeBase);
        if (spikeAxis.lengthSqr() > 1.0E-8D) {
            Vec3 spikeDir = spikeAxis.normalize();
            Vec3 helper = Math.abs(spikeDir.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 su = spikeDir.cross(helper).normalize();
            Vec3 sv = spikeDir.cross(su).normalize();

            Vec3 apex = spikeTip.subtract(eye);
            double spikeRadius = LINK_SHORT * 1.25D;
            for (int side = 0; side < 8; side++) {
                double a0 = Math.PI * 2.0D * side / 8.0D;
                double a1 = Math.PI * 2.0D * (side + 1) / 8.0D;
                Vec3 n0 = su.scale(Math.cos(a0)).add(sv.scale(Math.sin(a0)));
                Vec3 n1 = su.scale(Math.cos(a1)).add(sv.scale(Math.sin(a1)));

                Vec3 p0 = spikeBase.add(n0.scale(spikeRadius)).subtract(eye);
                Vec3 p1 = spikeBase.add(n1.scale(spikeRadius)).subtract(eye);

                // uv.y 取 0.96~0.99：着色器把这一段按"实心尖刺"提亮
                vertex(buffer, p0, 0.0F, 0.96F, fade, 1.0F);
                vertex(buffer, p1, 1.0F, 0.96F, fade, 1.0F);
                vertex(buffer, apex, 1.0F, 0.99F, fade, 1.0F);
                vertex(buffer, apex, 0.0F, 0.99F, fade, 1.0F);
            }
        }
    }"""


def main():
    text = P.read_text(encoding="utf-8")
    assert OLD_CONST in text, "const"
    assert OLD_LOOP in text, "loop"
    assert OLD_HEAD in text, "head"
    text = text.replace(OLD_CONST, NEW_CONST, 1)
    text = text.replace(OLD_LOOP, NEW_LOOP, 1)
    text = text.replace(OLD_HEAD, NEW_HEAD, 1)
    P.write_text(text, encoding="utf-8")
    print("links shrunk, spike restored")


if __name__ == "__main__":
    main()
