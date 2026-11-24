# -*- coding: utf-8 -*-
"""按**当前**游戏管线离线复算：RGBA16F 门层 → 三级泛光 → 合成。

和 emu_gate.py 的区别：那一个还是 8 位门层 + 旧合成，HDR 和泛光都没算进去。

    python tools/emu_hdr.py            # 默认 2.2 格处一扇门
    GATE_DIST=3.0 python tools/emu_hdr.py
"""

import math
import os
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "src/main/resources/assets/gilgamesh/shaders/core"
W, H = 960, 540
FOV = 70.0
BLOOM_STRENGTH = 0.22
THICKNESS = 0.18
SEGMENTS = 16


def byte_color(values):
    """游戏里顶点色是 UBYTE normalized，先量化再除回来。"""
    return [int(np.float32(v) * 255.0) & 0xFF for v in values]


def gate_vertices(radius=0.48, variant=0.5, seed=0.37, age=0.5, alpha=1.0,
                  distance=2.2, quantize=True):
    half = radius * THICKNESS * 0.5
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
    quad(*[(x * radius, y * radius, -half, u, w) for x, y, u, w in corners], part=0.0)
    quad(*[(x * radius * 0.98, y * radius * 0.98, half, u, w) for x, y, u, w in corners], part=1.0)
    for i in range(SEGMENTS):
        a0 = 2.0 * math.pi * i / SEGMENTS
        a1 = 2.0 * math.pi * (i + 1) / SEGMENTS
        c0, s0 = math.cos(a0), math.sin(a0)
        c1, s1 = math.cos(a1), math.sin(a1)
        quad((c0 * radius, s0 * radius, -half, c0, s0),
             (c1 * radius, s1 * radius, -half, c1, s1),
             (c1 * radius, s1 * radius, half, c1, s1),
             (c0 * radius, s0 * radius, half, c0, s0),
             part=2.0, a=alpha * 0.85)
    return np.array(out, dtype="f4")


def perspective(fov_deg, aspect, near, far):
    f = 1.0 / math.tan(math.radians(fov_deg) / 2.0)
    m = np.zeros((4, 4), dtype="f4")
    m[0, 0] = f / aspect
    m[1, 1] = f
    m[2, 2] = (far + near) / (near - far)
    m[2, 3] = 2 * far * near / (near - far)
    m[3, 2] = -1.0
    return np.ascontiguousarray(m.T)


def sky_u8():
    ys = np.linspace(0.0, 1.0, H)[:, None]
    sky = np.broadcast_to((0.30 + 0.26 * (1.0 - ys))[..., None] * np.array([0.55, 0.70, 1.00]),
                          (H, W, 3))
    rgba = np.concatenate([sky, np.ones((H, W, 1))], axis=2)
    return (np.clip(rgba, 0, 1) * 255).astype("u1")


def main():
    import moderngl
    from PIL import Image

    distance = float(os.environ.get("GATE_DIST", "2.2"))
    out_path = ROOT / "preview" / f"hdr_gate_{distance}.png"

    ctx = moderngl.create_standalone_context(require=330)
    gate = ctx.program(vertex_shader=(CORE / "gate.vsh").read_text(encoding="utf-8"),
                       fragment_shader=(CORE / "gate.fsh").read_text(encoding="utf-8"))
    gate["ViewProjection"].write(perspective(FOV, W / H, 0.05, 512.0).tobytes())
    gate["Time"].value = 6.4
    gate["Intensity"].value = 1.0
    gate["Ambient"].value = 1.0

    # 液态金贴图（和游戏里绑的是同一张）
    from PIL import Image as _Image
    tex_dir = ROOT / "src/main/resources/assets/gilgamesh/textures/effect"
    for name, unit in (("liquid_gold.png", 0), ("liquid_gold_n.png", 1)):
        pic = _Image.open(tex_dir / name).convert("RGB")
        tex = ctx.texture(pic.size, 3, pic.tobytes())
        tex.filter = (moderngl.LINEAR, moderngl.LINEAR)
        tex.repeat_x = True
        tex.repeat_y = True
        tex.use(unit)
    gate["LiquidSampler"].value = 0
    gate["LiquidNormal"].value = 1

    verts = gate_vertices(distance=distance)
    vao = ctx.vertex_array(gate, [(ctx.buffer(verts.tobytes()), "3f 2f 4f", "Position", "UV0", "Color")])

    # 门层：半浮点，HDR 保留
    layer = ctx.texture((W, H), 4, dtype="f2")
    layer.filter = (moderngl.LINEAR, moderngl.LINEAR)
    fbo_layer = ctx.framebuffer(color_attachments=[layer])
    fbo_layer.use()
    fbo_layer.clear(0, 0, 0, 0)
    ctx.enable(moderngl.BLEND)
    ctx.blend_equation = moderngl.MAX
    ctx.blend_func = (moderngl.ONE, moderngl.ONE)
    vao.render(moderngl.TRIANGLES)
    ctx.disable(moderngl.BLEND)

    raw = np.frombuffer(fbo_layer.read(components=4, dtype="f2"), dtype=np.float16)
    layer_hdr = np.flipud(raw.reshape(H, W, 4).astype(np.float32))
    print("layer  max rgb =", layer_hdr[..., :3].max(axis=(0, 1)).round(2),
          " coverage =", int((layer_hdr[..., 3] > 0.01).sum()))

    # 三级泛光
    bloom = ctx.program(vertex_shader=(CORE / "gate_composite.vsh").read_text(encoding="utf-8"),
                        fragment_shader=(CORE / "gate_bloom.fsh").read_text(encoding="utf-8"))
    quadbuf = ctx.buffer(np.array([-1, -1, 0, 0, -1, 1, 0, 1, 1, 1, 1, 1, 1, -1, 1, 0],
                                  dtype="f4").tobytes())
    vao_bloom = ctx.vertex_array(bloom, [(quadbuf, "2f 2f", "Position", "UV0")])

    levels = []
    source = layer
    for i in range(3):
        tw, th = max(1, W >> (i + 1)), max(1, H >> (i + 1))
        tex = ctx.texture((tw, th), 4, dtype="f2")
        tex.filter = (moderngl.LINEAR, moderngl.LINEAR)
        fbo = ctx.framebuffer(color_attachments=[tex])
        fbo.use()
        fbo.clear(0, 0, 0, 0)
        source.use(0)
        bloom["InputSampler"].value = 0
        vao_bloom.render(moderngl.TRIANGLE_FAN, vertices=4)
        levels.append(tex)
        source = tex

    # 合成到天空上
    comp = ctx.program(vertex_shader=(CORE / "gate_composite.vsh").read_text(encoding="utf-8"),
                       fragment_shader=(CORE / "gate_composite.fsh").read_text(encoding="utf-8"))
    vao_comp = ctx.vertex_array(comp, [(quadbuf, "2f 2f", "Position", "UV0")])

    world = ctx.texture((W, H), 4, dtype="f1")
    world.write(sky_u8().tobytes())
    fbo_world = ctx.framebuffer(color_attachments=[world])
    fbo_world.use()
    fbo_world.clear(0, 0, 0, 0)
    world.write(sky_u8().tobytes())

    layer.use(0)
    levels[0].use(1)
    levels[1].use(2)
    levels[2].use(3)
    comp["DiffuseSampler"].value = 0
    comp["Bloom0"].value = 1
    comp["Bloom1"].value = 2
    comp["Bloom2"].value = 3
    comp["BloomStrength"].value = BLOOM_STRENGTH

    ctx.enable(moderngl.BLEND)
    ctx.blend_equation = moderngl.FUNC_ADD
    ctx.blend_func = (moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA)
    vao_comp.render(moderngl.TRIANGLE_FAN, vertices=4)
    ctx.disable(moderngl.BLEND)

    img = np.flipud(np.frombuffer(fbo_world.read(components=4, dtype="f1"),
                                  dtype=np.uint8).reshape(H, W, 4))
    rgb = img[..., :3].astype(int)
    mask = (rgb[..., 0] - rgb[..., 2]) > 30
    if mask.any():
        px = rgb[mask]
        lum = (0.2126 * px[:, 0] + 0.7152 * px[:, 1] + 0.0722 * px[:, 2])
        sat = px.max(axis=1) - px.min(axis=1)
        print(f"composite: gold={mask.mean() * 100:5.1f}%  mean={px.mean(axis=0).round(0)}  "
              f"sat={sat.mean():5.1f}  lum>235={100 * (lum > 235).mean():4.1f}%  "
              f"lum<70={100 * (lum < 70).mean():4.1f}%")

    # ---- 径向剖面（调试）----
    cy, cx = H // 2, W // 2
    print(' r(px)   layer(rgb)           final(rgb)')
    for dx in range(0, 120, 8):
        l = layer_hdr[cy, cx + dx, :3]
        f = img[cy, cx + dx, :3]
        print('%5d   %s   %s' % (dx, l.round(2), f))
    Image.fromarray(img[..., :3]).save(str(out_path))
    print("saved", out_path)


if __name__ == "__main__":
    sys.exit(main())
