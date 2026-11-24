# -*- coding: utf-8 -*-
"""A/B 两种液金方案的真实 GLSL 渲染。

A：多层涡管 —— 每层独立高度/法线/高光，靠层的堆叠做前后关系。
B：2D 叠层 —— 压暗的底涡 + 5 层加色螺旋笔触 + 管壁暗边，不用任何法线。

做法：读正式 gate.fsh，把 gateBody 整段替换掉，其余（点阵、铭文、泛光、合成）完全不动。
所以两张图除了门体之外，其他条件完全一致。

    python tools/variants.py
"""

import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "src/main/resources/assets/gilgamesh/shaders/core"
TMP = ROOT / "build/tmp_variants"
OUT = ROOT / "preview/liquid_variants.png"
SIZE = 512


BODY_A = r"""
vec3 gateBody(vec2 p, float q, float angle, float t, float seed) {
    vec3 deep  = vec3(0.070, 0.020, 0.002);
    vec3 amber = vec3(0.950, 0.300, 0.015);
    vec3 gold  = vec3(1.000, 0.560, 0.120);
    vec3 hot   = vec3(1.000, 0.820, 0.420);

    vec3 color = deep * 0.70;
    float baseH = fbm(vec2(cos(angle + q * 2.2 - t * 0.25), sin(angle + q * 2.2 - t * 0.25)) * (1.4 + q * 2.0) + seed * 7.0);
    color += amber * baseH * 0.35;

    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float r0 = 0.30 + 0.20 * fi;
        // 让环变成螺旋臂：半径随角度摆动
        float wob = 0.16 * sin(angle * 2.0 + fi * 1.6 - t * (0.45 + 0.10 * fi) + seed * 6.0);
        float d = q - (r0 + wob);
        float width = 0.065 - 0.008 * fi;
        float band = exp(-pow(d / width, 2.0));

        float h = sqrt(max(band, 0.0));
        vec2 grad = vec2(dFdx(h), dFdy(h)) / max(fwidth(h), 1.0e-4);
        grad = clamp(grad, -2.5, 2.5);

        vec3 N = normalize(vec3(-grad * 2.2, 1.0));
        vec3 L = normalize(vec3(-0.45, 0.60, 0.68));
        vec3 Hv = normalize(L + vec3(0.0, 0.0, 1.0));
        float diff = clamp(dot(N, L), 0.0, 1.0);
        float spec = pow(clamp(dot(N, Hv), 0.0, 1.0), 34.0);

        vec3 tint = mix(gold, amber, fi * 0.25);
        color += tint * band * (0.28 + 1.05 * diff);
        color += hot * spec * band * 2.20;
    }

    color += hot * exp(-pow((q - 0.930) / 0.035, 2.0)) * 1.20;
    color += hot * exp(-q * q * 60.0) * 0.50;
    return color;
}
"""


BODY_B = r"""
vec3 gateBody(vec2 p, float q, float angle, float t, float seed) {
    vec3 deep  = vec3(0.045, 0.012, 0.001);
    vec3 amber = vec3(0.950, 0.300, 0.015);
    vec3 gold  = vec3(1.000, 0.560, 0.110);
    vec3 hot   = vec3(1.000, 0.840, 0.440);

    // 底层：压暗的涡，只提供"里面有东西"的暗示
    float under = fbm(vec2(cos(angle + q * 2.0 - t * 0.22), sin(angle + q * 2.0 - t * 0.22)) * (1.2 + q * 2.2) + seed * 7.0);
    vec3 color = mix(deep, amber * 0.35, smoothstep(0.0, 1.0, q)) * (0.22 + 0.55 * under);

    // 管壁：外圈一圈暗，把"涡口"的厚度垫出来
    float wall = exp(-pow((q - 0.85) / 0.10, 2.0));
    color *= 1.0 - 0.60 * wall;

    // 六层加色笔触：越往后越细、越快
    for (int i = 0; i < 6; i++) {
        float fi = float(i);
        float spin = 0.40 + 0.26 * fi;
        float ph = angle * (2.0 + 0.30 * fi) + q * (8.0 + 1.4 * fi) - t * spin + seed * 9.0 + fi * 1.70;
        float stroke = 0.5 + 0.5 * sin(ph);
        stroke = pow(stroke, 26.0 - 2.0 * fi);
        float reach = smoothstep(0.08, 0.28, q) * (1.0 - smoothstep(0.72 + 0.03 * fi, 0.99, q));
        color += gold * (stroke * reach) * (0.55 - 0.04 * fi);
        color += hot * pow(stroke, 3.0) * reach * 0.10;
    }

    // 涡眼：中心压暗
    color *= mix(0.40, 1.0, smoothstep(0.0, 0.30, q));

    // 亮唇边 + 外溢
    color += hot * exp(-pow((q - 0.930) / 0.035, 2.0)) * 1.20;
    color += gold * exp(-max(q - 0.92, 0.0) * 12.0) * 0.35;

    return color;
}
"""


def replace_body(text, body):
    start = text.index("vec3 gateBody(")
    brace = text.index("{", start)
    depth = 0
    for i in range(brace, len(text)):
        if text[i] == "{":
            depth += 1
        elif text[i] == "}":
            depth -= 1
            if depth == 0:
                return text[:start] + body.strip() + text[i + 1:]
    raise RuntimeError("unbalanced gateBody")


def render(ctx, moderngl, fragment_path):
    import moderngl as mgl

    gate = ctx.program(
        vertex_shader=(CORE / "gate.vsh").read_text(encoding="utf-8"),
        fragment_shader=Path(fragment_path).read_text(encoding="utf-8"),
    )
    gate["ViewProjection"].write(np.eye(4, dtype="f4").tobytes())
    gate["Time"].value = 6.4
    gate["Intensity"].value = 0.35
    gate["Ambient"].value = 0.9

    verts = np.array([
        (-1.0, -1.0, 0.0, -1.0, -1.0, 0.37, 0.6, 0.6, 1.0),
        (-1.0, 1.0, 0.0, -1.0, 1.0, 0.37, 0.6, 0.6, 1.0),
        (1.0, 1.0, 0.0, 1.0, 1.0, 0.37, 0.6, 0.6, 1.0),
        (1.0, -1.0, 0.0, 1.0, -1.0, 0.37, 0.6, 0.6, 1.0),
    ], dtype="f4")
    vbo = ctx.buffer(verts.tobytes())
    vao = ctx.vertex_array(gate, [(vbo, "3f 2f 4f", "Position", "UV0", "Color")])

    layer = ctx.texture((SIZE, SIZE), 4, dtype="f1")
    layer.filter = (mgl.LINEAR, mgl.LINEAR)
    fbo_layer = ctx.framebuffer(color_attachments=[layer])
    fbo_layer.use()
    fbo_layer.clear(0, 0, 0, 0)
    vao.render(mgl.TRIANGLE_FAN, vertices=4)

    bloom = ctx.program(
        vertex_shader=(CORE / "gate_composite.vsh").read_text(encoding="utf-8"),
        fragment_shader=(CORE / "gate_bloom.fsh").read_text(encoding="utf-8"),
    )
    quad_buf = ctx.buffer(np.array([-1, -1, 0, 0, -1, 1, 0, 1, 1, 1, 1, 1, 1, -1, 1, 0], dtype="f4").tobytes())
    vao_quad = ctx.vertex_array(bloom, [(quad_buf, "2f 2f", "Position", "UV0")])

    source = layer
    levels = []
    for i in range(3):
        size = max(1, SIZE >> (i + 1))
        tex = ctx.texture((size, size), 4, dtype="f1")
        tex.filter = (mgl.LINEAR, mgl.LINEAR)
        fbo = ctx.framebuffer(color_attachments=[tex])
        fbo.use()
        fbo.clear(0, 0, 0, 0)
        source.use(0)
        bloom["InputSampler"].value = 0
        vao_quad.render(mgl.TRIANGLE_FAN, vertices=4)
        levels.append(tex)
        source = tex

    comp = ctx.program(
        vertex_shader=(CORE / "gate_composite.vsh").read_text(encoding="utf-8"),
        fragment_shader=(CORE / "gate_composite.fsh").read_text(encoding="utf-8"),
    )
    vao_comp = ctx.vertex_array(comp, [(quad_buf, "2f 2f", "Position", "UV0")])
    final = ctx.texture((SIZE, SIZE), 4, dtype="f1")
    fbo_final = ctx.framebuffer(color_attachments=[final])
    fbo_final.use()
    fbo_final.clear(0, 0, 0, 0)
    layer.use(0)
    for i, tex in enumerate(levels):
        tex.use(i + 1)
    comp["DiffuseSampler"].value = 0
    comp["Bloom0"].value = 1
    comp["Bloom1"].value = 2
    comp["Bloom2"].value = 3
    comp["BloomStrength"].value = 1.0
    vao_comp.render(mgl.TRIANGLE_FAN, vertices=4)

    raw = fbo_final.read(components=4, dtype="f1")
    data = np.frombuffer(raw, dtype=np.uint8).reshape(SIZE, SIZE, 4)
    return np.flipud(data)[..., :3]


def main():
    import moderngl

    TMP.mkdir(parents=True, exist_ok=True)
    base = (CORE / "gate.fsh").read_text(encoding="utf-8")

    ctx = moderngl.create_standalone_context(require=330)
    ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND | moderngl.CULL_FACE)

    images = []
    for name, body in (("A", BODY_A), ("B", BODY_B)):
        path = TMP / ("gate_%s.fsh" % name)
        path.write_text(replace_body(base, body), encoding="utf-8")
        images.append(render(ctx, moderngl, path))
        print("rendered", name)

    from PIL import Image, ImageDraw, ImageFont

    font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 18)
    ref = Image.open(ROOT.parent / "屏幕截图 2026-10-24 193717.png").convert("RGB")
    ref = ref.crop((620, 380, 1060, 820)).resize((SIZE, SIZE), Image.LANCZOS)

    panels = []

    def label(image, text):
        pic = Image.fromarray(image) if isinstance(image, np.ndarray) else image
        d = ImageDraw.Draw(pic)
        d.rectangle([0, 0, 190, 26], fill=(0, 0, 0))
        d.text((6, 3), text, fill=(255, 220, 140), font=font)
        return np.asarray(pic)

    panels.append(label(ref, "参考"))
    panels.append(label(images[0], "A 多层涡管"))
    panels.append(label(images[1], "B 2D 叠层"))
    Image.fromarray(np.concatenate(panels, axis=1)).save(str(OUT))
    print("saved", OUT)
    return 0


if __name__ == "__main__":
    sys.exit(main())
