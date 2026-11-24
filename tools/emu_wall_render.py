# -*- coding: utf-8 -*-
"""把 150 扇门按 GateLayout 摆好，从第三人称相机渲染，看玩家到底看到什么。

    python tools/emu_wall_render.py
"""

import importlib.util
import math
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "src/main/resources/assets/gilgamesh/shaders/core"
SPEC = importlib.util.spec_from_file_location("analyze_wall", ROOT / "tools" / "analyze_wall.py")
aw = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(aw)

SIZE_W, SIZE_H = 960, 540
FOV = 70.0
NEAR, FAR = 0.05, 512.0
THICKNESS = 0.18
SEGMENTS = 16


def byte_color(values):
    return [int(np.float32(v) * 255.0) & 0xFF for v in values]


def camera_basis(forward):
    f = np.asarray(forward, dtype=float)
    f /= np.linalg.norm(f)
    up = np.array([0.0, 1.0, 0.0])
    z = -f
    x = np.cross(up, z)
    x /= np.linalg.norm(x)
    y = np.cross(z, x)
    return x, y, z


def build_gates():
    points = aw.positions()
    verts = []
    seed = 0.0
    for index, (px, py, pz) in enumerate(points):
        seed = (index * 0.37) % 1.0
        radius = aw.HALF_SIZE
        half = radius * THICKNESS * 0.5
        variant = 0.5
        age = 0.5
        alpha = 1.0

        def v(x, y, z, u, w, part, a=alpha):
            colors = [b / 255.0 for b in byte_color((seed, part + variant * 0.1, age, a))]
            verts.append((px + x, py + y, pz + z, u, w, *colors))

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
            a0 = 2.0 * np.pi * i / SEGMENTS
            a1 = 2.0 * np.pi * (i + 1) / SEGMENTS
            c0, s0 = float(np.cos(a0)), float(np.sin(a0))
            c1, s1 = float(np.cos(a1)), float(np.sin(a1))
            quad((c0 * radius, s0 * radius, -half, c0, s0),
                 (c1 * radius, s1 * radius, -half, c1, s1),
                 (c1 * radius, s1 * radius, half, c1, s1),
                 (c0 * radius, s0 * radius, half, c0, s0),
                 part=2.0, a=alpha * 0.85)
    return np.array(verts, dtype="f4")


def perspective(fov_deg, aspect, near, far):
    f = 1.0 / math.tan(math.radians(fov_deg) / 2.0)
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
    comp = ctx.program(vertex_shader=(CORE / "gate_composite.vsh").read_text(encoding="utf-8"),
                       fragment_shader=(CORE / "gate_composite.fsh").read_text(encoding="utf-8"))

    world = build_gates()
    comp_proj = perspective(FOV, SIZE_W / SIZE_H, NEAR, FAR)

    views = {
        "back": ((0.0, 1.62, -4.0), (0.0, 0.0, 1.0)),
        "front": ((0.0, 1.62, 4.0), (0.0, 0.0, -1.0)),
        "near_wall": ((0.0, 1.62, -8.5), (0.0, 0.0, 1.0)),
    }

    quadbuf = ctx.buffer(np.array([-1, -1, 0, 0, -1, 1, 0, 1, 1, 1, 1, 1, 1, -1, 1, 0],
                                  dtype="f4").tobytes())
    vao_comp = ctx.vertex_array(comp, [(quadbuf, "2f 2f", "Position", "UV0")])

    panels = []
    for name, (cam, forward) in views.items():
        x_axis, y_axis, z_axis = camera_basis(forward)
        cam = np.array(cam)

        local = world[:, :3] - cam
        view = np.stack([local @ x_axis, local @ y_axis, local @ z_axis], axis=1)
        data = np.concatenate([view, world[:, 3:]], axis=1).astype("f4")

        gate_tex = ctx.texture((SIZE_W, SIZE_H), 4, dtype="f1")
        gate_tex.filter = (moderngl.LINEAR, moderngl.LINEAR)
        fbo_gate = ctx.framebuffer(color_attachments=[gate_tex])
        fbo_gate.use()
        fbo_gate.clear(0, 0, 0, 0)

        gate["ViewProjection"].write(comp_proj.tobytes())
        gate["Time"].value = 6.4
        gate["Intensity"].value = 1.0
        gate["Ambient"].value = 1.0
        vbo = ctx.buffer(data.tobytes())
        vao = ctx.vertex_array(gate, [(vbo, "3f 2f 4f", "Position", "UV0", "Color")])

        ctx.enable(moderngl.DEPTH_TEST)
        ctx.enable(moderngl.BLEND)
        ctx.blend_equation = moderngl.MAX
        ctx.blend_func = (moderngl.ONE, moderngl.ONE)
        vao.render(moderngl.TRIANGLES)
        ctx.disable(moderngl.BLEND)
        ctx.disable(moderngl.DEPTH_TEST)

        # 背景：天空 + 地面
        ys = np.linspace(0.0, 1.0, SIZE_H)[:, None]
        horizon = 0.42
        sky = np.array([0.42, 0.60, 0.92])[None, None, :] * (1.0 - 0.35 * ys[..., None])
        ground = np.array([0.24, 0.36, 0.16])[None, None, :]
        base = np.where(ys[..., None] < horizon, sky, ground)
        base = np.broadcast_to(base, (SIZE_H, SIZE_W, 3))
        rgba = np.concatenate([base, np.ones((SIZE_H, SIZE_W, 1))], axis=2)
        world_tex = ctx.texture((SIZE_W, SIZE_H), 4, dtype="f1")
        world_tex.write((np.clip(rgba, 0, 1) * 255).astype("u1").tobytes())
        fbo_world = ctx.framebuffer(color_attachments=[world_tex])
        fbo_world.use()
        fbo_world.clear(0, 0, 0, 0)
        world_tex.write((np.clip(rgba, 0, 1) * 255).astype("u1").tobytes())

        gate_tex.use(0)
        comp["DiffuseSampler"].value = 0
        comp["Glow"].value = 0.0
        ctx.enable(moderngl.BLEND)
        ctx.blend_equation = moderngl.FUNC_ADD
        ctx.blend_func = (moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA)
        vao_comp.render(moderngl.TRIANGLE_FAN, vertices=4)
        ctx.disable(moderngl.BLEND)

        img = np.flipud(np.frombuffer(fbo_world.read(components=4, dtype="f1"),
                                      dtype=np.uint8).reshape(SIZE_H, SIZE_W, 4))
        panels.append((name, img[..., :3]))

    strip = np.concatenate([p[1] for p in panels], axis=1)
    out = ROOT / "preview" / "wall_render.png"
    Image.fromarray(strip).save(str(out))
    for name, img in panels:
        print(name, "max", img.max(), "mean", img.mean().round(1))
    print("saved", out, strip.shape)


if __name__ == "__main__":
    sys.exit(main())
