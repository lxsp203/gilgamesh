# -*- coding: utf-8 -*-
"""按游戏真实管线离线复算一扇门，用来定位“画出来是白团”的原因。

和 render_glsl_gate.py 的区别（那一个只是看着像，不是游戏条件）：
  1. 顶点色按 BYTE 量化（游戏里 POSITION_TEX_COLOR 的 Color 是 UBYTE normalized，
     BufferBuilder.color(float) 会 (byte)(int)(v*255)，不 clamp）；
  2. 门层用 GL_MAX + ONE/ONE 混合（GateRenderer）；
  3. 合成 pass 用 ONE/ONE_MINUS_SRC_ALPHA 叠到“世界”图上（GateComposite）。

    python tools/emu_gate.py
"""

import os
import struct
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "src/main/resources/assets/gilgamesh/shaders/core"
OUT = ROOT / "preview" / ("emu_gate_" + __import__("os").environ.get("GATE_DIST", "3.0") + ".png")
SIZE = 512


def byte_color(values):
    """复刻 BufferBuilder.color(float)：f2i -> i2b，溢出回绕，不做 clamp。"""
    return [int(np.float32(v) * 255.0) & 0xFF for v in values]


def gate_vertices(radius=0.48, variant=0.5, seed=0.37, age=0.5, alpha=1.0, thickness=0.18,
                  segments=16, distance=3.0, quantize=True):
    """quantize=True 时颜色先按游戏里的 BYTE 量化再除回 0..1，等价于 UBYTE normalized。"""
    half = radius * thickness * 0.5
    out = []

    def v(x, y, z, u, w, part, a=alpha):
        values = (seed, part + variant * 0.1, age, a)
        colors = [b / 255.0 for b in byte_color(values)] if quantize else list(values)
        out.append((x, y, z - distance, u, w, *colors))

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

    for i in range(segments):
        a0 = 2.0 * np.pi * i / segments
        a1 = 2.0 * np.pi * (i + 1) / segments
        c0, s0 = float(np.cos(a0)), float(np.sin(a0))
        c1, s1 = float(np.cos(a1)), float(np.sin(a1))
        quad((c0 * radius, s0 * radius, half, c0, s0),
             (c1 * radius, s1 * radius, half, c1, s1),
             (c1 * radius, s1 * radius, -half, c1, s1),
             (c0 * radius, s0 * radius, -half, c0, s0),
             part=2.0, a=alpha * 0.85)
    return np.array(out, dtype="f4")


def perspective(fov_deg=70.0, aspect=16 / 9, near=0.05, far=512.0):
    f = 1.0 / np.tan(np.radians(fov_deg) / 2.0)
    m = np.zeros((4, 4), dtype="f4")
    m[0, 0] = f / aspect
    m[1, 1] = f
    m[2, 2] = (far + near) / (near - far)
    m[2, 3] = 2 * far * near / (near - far)
    m[3, 2] = -1.0
    return np.ascontiguousarray(m.T)


def main():
    import moderngl
    from PIL import Image

    ctx = moderngl.create_standalone_context(require=330)

    gate = ctx.program(vertex_shader=(CORE / "gate.vsh").read_text(encoding="utf-8"),
                       fragment_shader=(CORE / "gate.fsh").read_text(encoding="utf-8"))
    gate["ViewProjection"].write(perspective().tobytes())
    gate["Time"].value = 6.4
    gate["Intensity"].value = 1.0
    gate["Ambient"].value = 1.0

    verts = gate_vertices(distance=float(os.environ.get("GATE_DIST", "3.0")))
    vbo = ctx.buffer(verts.tobytes())
    vao = ctx.vertex_array(gate, [(vbo, "3f 2f 4f", "Position", "UV0", "Color")])

    gate_tex = ctx.texture((SIZE, SIZE), 4, dtype="f1")
    gate_tex.filter = (moderngl.LINEAR, moderngl.LINEAR)
    fbo_gate = ctx.framebuffer(color_attachments=[gate_tex])
    fbo_gate.use()
    fbo_gate.clear(0, 0, 0, 0)

    # 游戏里门的混合：GL_MAX + ONE/ONE
    ctx.enable(moderngl.BLEND)
    ctx.blend_equation = moderngl.MAX
    ctx.blend_func = (moderngl.ONE, moderngl.ONE)
    vao.render(moderngl.TRIANGLES)
    ctx.disable(moderngl.BLEND)

    layer_raw = np.frombuffer(fbo_gate.read(components=4, dtype="f1"), dtype=np.uint8)
    layer_img = np.flipud(layer_raw.reshape(SIZE, SIZE, 4))
    mask = layer_img[..., 3] > 8
    rgb = layer_img[..., :3]
    print("gate layer: max rgb =", rgb.max(axis=(0, 1)),
          " max alpha =", layer_img[..., 3].max(),
          " gate px =", int(mask.sum()))
    for name, channel in (("R", 0), ("G", 1), ("B", 2)):
        clipped = (rgb[..., channel][mask] >= 254).mean() * 100.0
        print(f"  {name} >=254: {clipped:5.1f}% of gate pixels")
    near_white = (rgb[mask].min(axis=1) > 200).mean() * 100.0
    print(f"  near-white (min channel >200): {near_white:5.1f}%")
    print("  mean rgb on gate =", rgb[mask].mean(axis=0).round(1))
    Image.fromarray(rgb).save(str(ROOT / "preview" / "emu_gate_layer.png"))

    # 世界背景：天空
    ys = np.linspace(0.0, 1.0, SIZE)[:, None, None]
    sky = np.broadcast_to((0.38 + 0.20 * (1.0 - ys)) * np.array([0.55, 0.72, 1.00])[None, None, :],
                          (SIZE, SIZE, 3))
    sky_rgba = np.concatenate([sky, np.ones((SIZE, SIZE, 1))], axis=2)
    sky_u8 = (np.clip(sky_rgba, 0.0, 1.0) * 255.0 + 0.5).astype("u1")
    world = ctx.texture((SIZE, SIZE), 4, dtype="f1")
    world.write(sky_u8.tobytes())
    fbo_world = ctx.framebuffer(color_attachments=[world])

    quadbuf = ctx.buffer(np.array([-1, -1, 0, 0, -1, 1, 0, 1, 1, 1, 1, 1, 1, -1, 1, 0],
                                  dtype="f4").tobytes())
    comp = ctx.program(vertex_shader=(CORE / "gate_composite.vsh").read_text(encoding="utf-8"),
                       fragment_shader=(CORE / "gate_composite.fsh").read_text(encoding="utf-8"))
    vao_comp = ctx.vertex_array(comp, [(quadbuf, "2f 2f", "Position", "UV0")])

    results = []
    for glow in (0.0, 1.0):
        fbo_world.use()
        fbo_world.clear(0, 0, 0, 0)
        world.write(sky_u8.tobytes())
        gate_tex.use(0)
        comp["DiffuseSampler"].value = 0
        comp["Glow"].value = glow

        ctx.enable(moderngl.BLEND)
        ctx.blend_equation = moderngl.FUNC_ADD
        ctx.blend_func = (moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA)
        vao_comp.render(moderngl.TRIANGLE_FAN, vertices=4)
        ctx.disable(moderngl.BLEND)

        data = np.frombuffer(fbo_world.read(components=4, dtype="f1"), dtype=np.uint8)
        results.append(np.flipud(data.reshape(SIZE, SIZE, 4)))

    for name, image in zip(("glow=0", "glow=1"), results):
        px = image[SIZE // 2 - 40:SIZE // 2 + 40, SIZE // 2 - 40:SIZE // 2 + 40, :3]
        print(name, "center mean rgb =", px.reshape(-1, 3).mean(axis=0).round(1),
              " max =", px.reshape(-1, 3).max(axis=0))

    panels = []
    for image in results:
        rgb = image[..., :3]
        cy, cx = SIZE // 2, SIZE // 2
        panels.append(rgb[cy - 128:cy + 128, cx - 128:cx + 128])
    left = np.asarray(Image.fromarray(panels[0]).resize((SIZE, SIZE), Image.NEAREST))
    right = np.asarray(Image.fromarray(panels[1]).resize((SIZE, SIZE), Image.NEAREST))
    strip = np.concatenate([left, right], axis=1)

    Image.fromarray(strip).save(str(OUT))
    print("saved", OUT, strip.shape)
    return 0


if __name__ == "__main__":
    sys.exit(main())
