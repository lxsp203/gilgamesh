# -*- coding: utf-8 -*-
"""按游戏条件离线渲染一条天之锁（真 GLSL，不是复算）。

    python tools/emu_chain.py
"""

import math
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "src/main/resources/assets/gilgamesh/shaders/core"
OUT = ROOT / "preview" / "emu_chain.png"
W, H = 900, 420
SIDES = 10
SEGMENTS = 24
RADIUS = 0.14


def build_chain(a, b, radius=RADIUS, sag=0.35):
    """沿 a→b 生成一条圆管（带下垂），返回顶点数组（pos + uv + color）。"""
    a = np.array(a, dtype=float)
    b = np.array(b, dtype=float)
    out = []

    def v(p, u, w, alpha=1.0):
        # r 通道 = 链节密度（和游戏里一样：每节约 3.2 个管径）
        length = float(np.linalg.norm(b - a))
        links = min(max(length / (radius * 3.2), 4.0), 40.0) / 64.0
        out.append((p[0], p[1], p[2], u, w, links, 1.0, 1.0, alpha))

    pts = []
    for i in range(SEGMENTS + 1):
        t = i / SEGMENTS
        p = a + (b - a) * t
        p = p + np.array([0.0, -1.0, 0.0]) * (sag * 4.0 * t * (1.0 - t))
        pts.append(p)

    for s in range(SEGMENTS):
        p0, p1 = pts[s], pts[s + 1]
        seg = p1 - p0
        if np.linalg.norm(seg) < 1e-8:
            continue
        d = seg / np.linalg.norm(seg)
        helper = np.array([1.0, 0.0, 0.0]) if abs(d[1]) > 0.9 else np.array([0.0, 1.0, 0.0])
        u = np.cross(d, helper)
        u /= np.linalg.norm(u)
        v_ = np.cross(d, u)
        v_ /= np.linalg.norm(v_)

        t0, t1 = s / SEGMENTS, (s + 1) / SEGMENTS
        for side in range(SIDES):
            a0 = 2 * math.pi * side / SIDES
            a1 = 2 * math.pi * (side + 1) / SIDES
            na = u * math.cos(a0) + v_ * math.sin(a0)
            nb = u * math.cos(a1) + v_ * math.sin(a1)
            c0 = p0 + na * radius
            c1 = p0 + nb * radius
            c2 = p1 + nb * radius
            c3 = p1 + na * radius
            u0, u1 = side / SIDES, (side + 1) / SIDES
            v(c0, u0, t0)
            v(c1, u1, t0)
            v(c2, u1, t1)
            v(c3, u0, t1)
    return np.array(out, dtype="f4")


def look_at(eye, target, up=(0, 1, 0)):
    eye = np.array(eye, dtype=float)
    target = np.array(target, dtype=float)
    f = target - eye
    f /= np.linalg.norm(f)
    s = np.cross(f, up)
    s /= np.linalg.norm(s)
    u = np.cross(s, f)
    m = np.eye(4)
    m[0, :3] = s
    m[1, :3] = u
    m[2, :3] = -f
    m[:3, 3] = -m[:3, :3] @ eye
    return m


def perspective(fov=60.0, aspect=W / H, near=0.05, far=200.0):
    f = 1.0 / math.tan(math.radians(fov) / 2.0)
    m = np.zeros((4, 4))
    m[0, 0] = f / aspect
    m[1, 1] = f
    m[2, 2] = (far + near) / (near - far)
    m[2, 3] = 2 * far * near / (near - far)
    m[3, 2] = -1.0
    return m


def main():
    import moderngl
    from PIL import Image

    ctx = moderngl.create_standalone_context(require=330)
    prog = ctx.program(vertex_shader=(CORE / "chain.vsh").read_text(encoding="utf-8"),
                       fragment_shader=(CORE / "chain.fsh").read_text(encoding="utf-8"))
    prog["Time"].value = 1.6
    prog["Intensity"].value = 1.0

    verts = build_chain((-2.6, 2.4, -6.0), (0.8, -0.8, -2.2))
    vbo = ctx.buffer(verts.tobytes())
    vao = ctx.vertex_array(prog, [(vbo, "3f 2f 4f", "Position", "UV0", "Color")])

    # 相机在原点看向 (0,0,-4)
    view = look_at((0, 0, 0), (0, 0.2, -4))
    proj = perspective()
    prog["ViewProjection"].write((proj @ view).T.astype("f4").tobytes())

    tex = ctx.texture((W, H), 4, dtype="f1")
    fbo = ctx.framebuffer(color_attachments=[tex])
    fbo.use()
    fbo.clear(0.06, 0.07, 0.09, 1.0)
    ctx.enable(moderngl.BLEND)
    ctx.blend_func = (moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA)
    vao.render(moderngl.TRIANGLES)
    img = np.flipud(np.frombuffer(fbo.read(components=4, dtype="f1"), dtype=np.uint8).reshape(H, W, 4))
    Image.fromarray(img[..., :3]).save(str(OUT))
    print("saved", OUT)


if __name__ == "__main__":
    sys.exit(main())
