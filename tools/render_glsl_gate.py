# -*- coding: utf-8 -*-
"""按游戏条件渲染门：场景快照 + 门层 → 合成，与 GateScene/GateComposite 一致。

几何与 GateRenderer 相同：前盘 + 后盘 + 16 段侧壁；部件 id 塞在顶点色 g 通道。

    python tools/render_glsl_gate.py
"""

import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "src/main/resources/assets/gilgamesh/shaders/core"
OUT = ROOT / "preview" / "gate_glsl.png"
SIZE = 512
SEGMENTS = 16
THICKNESS = 0.18
RADIUS = 0.30
INTENSITY = 1.0


def gate_vertices(radius=RADIUS, variant=0.6, seed=0.37, age=0.6, alpha=1.0):
    half = radius * THICKNESS * 0.5
    out = []

    def v(x, y, z, u, w, part, a=alpha):
        out.append((x, y, z, u, w, seed, part + variant * 0.1, age, a))

    def quad(p0, p1, p2, p3, part, a=alpha):
        v(*p0, part, a)
        v(*p1, part, a)
        v(*p2, part, a)
        v(*p0, part, a)
        v(*p2, part, a)
        v(*p3, part, a)

    corners = [(-1.0, -1.0, -1.0, -1.0), (-1.0, 1.0, -1.0, 1.0),
               (1.0, 1.0, 1.0, 1.0), (1.0, -1.0, 1.0, -1.0)]

    quad(*[(x * radius, y * radius, half, u, w) for x, y, u, w in corners], part=0.0)
    quad(*[(x * radius * 0.98, y * radius * 0.98, -half, u, w) for x, y, u, w in corners], part=1.0)

    for i in range(SEGMENTS):
        a0 = 2.0 * np.pi * i / SEGMENTS
        a1 = 2.0 * np.pi * (i + 1) / SEGMENTS
        c0, s0 = float(np.cos(a0)), float(np.sin(a0))
        c1, s1 = float(np.cos(a1)), float(np.sin(a1))
        quad((c0 * radius, s0 * radius, half, c0, s0),
             (c1 * radius, s1 * radius, half, c1, s1),
             (c1 * radius, s1 * radius, -half, c1, s1),
             (c0 * radius, s0 * radius, -half, c0, s0),
             part=2.0, a=alpha * 0.85)

    return np.array(out, dtype="f4")


def rotation(yaw_deg, pitch_deg):
    y = np.radians(yaw_deg)
    x = np.radians(pitch_deg)
    ry = np.array([[np.cos(y), 0, np.sin(y)], [0, 1, 0], [-np.sin(y), 0, np.cos(y)]], dtype="f4")
    rx = np.array([[1, 0, 0], [0, np.cos(x), -np.sin(x)], [0, np.sin(x), np.cos(x)]], dtype="f4")
    m = np.eye(4, dtype="f4")
    m[:3, :3] = rx @ ry
    return np.ascontiguousarray(m.T)


def sky_texture():
    """模拟画门之前的世界画面：上深下浅的天空。"""
    ys = np.linspace(0.0, 1.0, SIZE)[:, None, None]
    rgb = (0.38 + 0.20 * (1.0 - ys)) * np.array([0.55, 0.72, 1.00])[None, None, :]
    rgba = np.concatenate([np.broadcast_to(rgb, (SIZE, SIZE, 3)), np.ones((SIZE, SIZE, 1))], axis=2)
    return (np.clip(rgba, 0, 1) * 255).astype(np.uint8)


def render(ctx, moderngl, glow):
    mgl = moderngl

    gate = ctx.program(
        vertex_shader=(CORE / "gate.vsh").read_text(encoding="utf-8"),
        fragment_shader=(CORE / "gate.fsh").read_text(encoding="utf-8"),
    )
    gate["ViewProjection"].write(rotation(0.0, 0.0).tobytes())
    gate["Time"].value = 6.4
    gate["Intensity"].value = INTENSITY
    gate["Ambient"].value = 1.0

    verts = gate_vertices()
    vbo = ctx.buffer(np.ascontiguousarray(verts, dtype="f4").tobytes())
    vao = ctx.vertex_array(gate, [(vbo, "3f 2f 4f", "Position", "UV0", "Color")])

    layer = ctx.texture((SIZE, SIZE), 4, dtype="f1")
    layer.filter = (mgl.LINEAR, mgl.LINEAR)
    fbo_layer = ctx.framebuffer(color_attachments=[layer])
    fbo_layer.use()
    fbo_layer.clear(0, 0, 0, 0)
    vao.render(mgl.TRIANGLES)

    quad = ctx.buffer(np.array([-1, -1, 0, 0, -1, 1, 0, 1, 1, 1, 1, 1, 1, -1, 1, 0], dtype="f4").tobytes())
    comp = ctx.program(
        vertex_shader=(CORE / "gate_composite.vsh").read_text(encoding="utf-8"),
        fragment_shader=(CORE / "gate_composite.fsh").read_text(encoding="utf-8"),
    )
    vao_comp = ctx.vertex_array(comp, [(quad, "2f 2f", "Position", "UV0")])

    final = ctx.texture((SIZE, SIZE), 4, dtype="f1")
    fbo_final = ctx.framebuffer(color_attachments=[final])
    fbo_final.use()
    fbo_final.clear(0, 0, 0, 0)
    layer.use(0)
    comp["DiffuseSampler"].value = 0
    comp["Glow"].value = 1.0 if glow else 0.0
    vao_comp.render(mgl.TRIANGLE_FAN, vertices=4)

    raw = fbo_final.read(components=4, dtype="f1")
    data = np.frombuffer(raw, dtype=np.uint8).reshape(SIZE, SIZE, 4)
    return np.flipud(data)


def main():
    import moderngl

    ctx = moderngl.create_standalone_context(require=330)
    ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND | moderngl.CULL_FACE)

    ys = np.linspace(0.0, 1.0, SIZE)[:, None, None]
    sky = np.broadcast_to((0.38 + 0.20 * (1.0 - ys)) * np.array([0.55, 0.72, 1.00])[None, None, :],
                          (SIZE, SIZE, 3))

    def over_sky(raw):
        rgb = raw[..., :3].astype(np.float32) / 255.0
        a = raw[..., 3:4].astype(np.float32) / 255.0
        return (np.clip(rgb + sky * (1.0 - a), 0.0, 1.0) * 255).astype(np.uint8)

    on = over_sky(render(ctx, moderngl, True))
    off = over_sky(render(ctx, moderngl, False))

    from PIL import Image, ImageDraw, ImageFont

    font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 18)

    def label(rgb, text):
        pic = Image.fromarray(rgb)
        d = ImageDraw.Draw(pic)
        d.rectangle([0, 0, 190, 26], fill=(0, 0, 0))
        d.text((6, 3), text, fill=(255, 220, 140), font=font)
        return pic

    panels = [label(on, "游戏条件（辉光开）"), label(off, "游戏条件（辉光关）")]
    Image.fromarray(np.concatenate([np.asarray(p) for p in panels], axis=1)).save(str(OUT))
    print("saved", OUT)
    return 0


if __name__ == "__main__":
    sys.exit(main())
