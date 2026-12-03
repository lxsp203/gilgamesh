# -*- coding: utf-8 -*-
"""把「每单位长度的链节数」通过顶点色 r 通道传给 chain.fsh。"""

from pathlib import Path

P = Path(__file__).resolve().parents[1] / "src/main/java/dev/gilgamesh/client/render/ChainClient.java"

OLD_VERTEX = """    private static void vertex(BufferBuilder buffer, Vec3 p, float u, float v, float alpha) {
        buffer.vertex(p.x, p.y, p.z).uv(u, v).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
    }"""

NEW_VERTEX = """    private static void vertex(BufferBuilder buffer, Vec3 p, float u, float v, float alpha, float links) {
        // r 通道带「链节密度」：着色器用它决定链节大小，否则只能写死，
        // 链条一长链节就被拉成细丝。
        buffer.vertex(p.x, p.y, p.z).uv(u, v).color(links, 1.0F, 1.0F, alpha).endVertex();
    }"""

OLD_FADE = """        float fade = net.minecraft.util.Mth.clamp((chain.endMs() - now) / 320.0F, 0.0F, 1.0F);
        if (fade <= 0.0F) return;

        Vec3 a = chain.from();"""

NEW_FADE = """        float fade = net.minecraft.util.Mth.clamp((chain.endMs() - now) / 320.0F, 0.0F, 1.0F);
        if (fade <= 0.0F) return;

        // 每节大约 3.2 个管径长：链条越长链节越多，观感才一致
        float links = net.minecraft.util.Mth.clamp(
                (float) (chain.from().distanceTo(chain.to()) / (RADIUS * 3.2)), 4.0F, 40.0F) / 64.0F;

        Vec3 a = chain.from();"""

CALLS = [
    ("vertex(buffer, c0, u0, t0, fade);", "vertex(buffer, c0, u0, t0, fade, links);"),
    ("vertex(buffer, c1, u1, t0, fade);", "vertex(buffer, c1, u1, t0, fade, links);"),
    ("vertex(buffer, c2, u1, t1, fade);", "vertex(buffer, c2, u1, t1, fade, links);"),
    ("vertex(buffer, c3, u0, t1, fade);", "vertex(buffer, c3, u0, t1, fade, links);"),
    ("vertex(buffer, p0, 0.0F, 0.97F, fade);", "vertex(buffer, p0, 0.0F, 0.97F, fade, links);"),
    ("vertex(buffer, p1, 1.0F, 0.97F, fade);", "vertex(buffer, p1, 1.0F, 0.97F, fade, links);"),
    ("vertex(buffer, apex, 1.0F, 0.99F, fade);", "vertex(buffer, apex, 1.0F, 0.99F, fade, links);"),
    ("vertex(buffer, apex, 0.0F, 0.99F, fade);", "vertex(buffer, apex, 0.0F, 0.99F, fade, links);"),
]


def main():
    text = P.read_text(encoding="utf-8")
    assert OLD_VERTEX in text, "vertex helper not found"
    assert OLD_FADE in text, "fade block not found"
    text = text.replace(OLD_VERTEX, NEW_VERTEX, 1)
    text = text.replace(OLD_FADE, NEW_FADE, 1)
    for old, new in CALLS:
        assert old in text, old
        text = text.replace(old, new)
    P.write_text(text, encoding="utf-8")
    print("patched", len(CALLS), "call sites")


if __name__ == "__main__":
    main()
