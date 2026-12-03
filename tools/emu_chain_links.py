# -*- coding: utf-8 -*-
"""链环几何原型：每节链环是一个"圆角椭圆环"的管，交替 90° 旋转。

先在 Python 里把比例调好，再往 ChainClient 里搬。
"""

import math
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "preview" / "emu_chain_links.png"
W, H = 900, 420

LINK_LONG = 0.145      # 链环长半轴
LINK_SHORT = 0.088     # 链环短半轴
LINK_TUBE = 0.021      # 环本身的管径
SPACING = 0.12        # 相邻链环中心间距（< 2*LONG 才会互相咬合）
PATH_POINTS = 20
CROSS_SIDES = 6


def ring_path(long_axis, short_axis, points=PATH_POINTS):
    """圆角矩形（超椭圆）路径，返回 (点, 切线)。"""
    pts, tans = [], []
    for i in range(points):
        a = 2.0 * math.pi * i / points
        c, s = math.cos(a), math.sin(a)
        # 超椭圆指数 3 → 圆角方环
        x = math.copysign(abs(c) ** (2.0 / 3.0), c) * long_axis
        y = math.copysign(abs(s) ** (2.0 / 3.0), s) * short_axis
        pts.append(np.array([x, y, 0.0]))
    for i in range(points):
        t = pts[(i + 1) % points] - pts[i - 1]
        n = np.linalg.norm(t)
        tans.append(t / n if n > 1e-9 else np.array([1.0, 0.0, 0.0]))
    return pts, tans


def emit_link(out, centre, axis, perp, alpha=1.0):
    """在 centre 处、以 axis 为链方向、perp 为环平面内的副轴，放一节链环。"""
    pts, tans = ring_path(LINK_LONG, LINK_SHORT)

    world_pts = []
    for p in pts:
        world_pts.append(centre + axis * p[0] + perp * p[1])

    world_tans = []
    for t in tans:
        world_tans.append(axis * t[0] + perp * t[1])

    for i in range(len(world_pts)):
        p0 = world_pts[i]
        p1 = world_pts[(i + 1) % len(world_pts)]
        t0 = world_tans[i]
        t1 = world_tans[(i + 1) % len(world_pts)]

        for seg in ((p0, p1, t0, t1),):
            a0, b0 = seg[0], seg[2]
            helper = np.array([0.0, 0.0, 1.0]) if abs(seg[2][2]) < 0.9 else np.array([1.0, 0.0, 0.0])
            n0 = np.cross(seg[2], helper)
            n0 /= np.linalg.norm(n0)
            b0 = np.cross(seg[2], n0)
            b0 /= np.linalg.norm(b0)

            n1 = np.cross(seg[3], helper)
            n1 /= np.linalg.norm(n1)
            b1 = np.cross(seg[3], n1)
            b1 /= np.linalg.norm(b1)

            u0 = i / len(world_pts)
            u1 = (i + 1) / len(world_pts)
            for side in range(CROSS_SIDES):
                a = 2.0 * math.pi * side / CROSS_SIDES
                b = 2.0 * math.pi * (side + 1) / CROSS_SIDES
                c0 = seg[0] + (n0 * math.cos(a) + b0 * math.sin(a)) * LINK_TUBE
                c1 = seg[0] + (n0 * math.cos(b) + b0 * math.sin(b)) * LINK_TUBE
                c2 = seg[1] + (n1 * math.cos(b) + b1 * math.sin(b)) * LINK_TUBE
                c3 = seg[1] + (n1 * math.cos(a) + b1 * math.sin(a)) * LINK_TUBE
                for p, uu in ((c0, a), (c1, b), (c2, b), (c3, a)):
                    out.append((p[0], p[1], p[2], (math.cos(uu) * 0.5 + 0.5), u0, 1.0, 1.0, 1.0, alpha))


def build_chain(a, b):
    out = []
    a = np.array(a, dtype=float)
    b = np.array(b, dtype=float)
    length = np.linalg.norm(b - a)
    dirn = (b - a) / length

    # 环平面副轴：交替用两个垂直方向
    helper = np.array([0.0, 1.0, 0.0])
    u = np.cross(dirn, helper)
    u /= np.linalg.norm(u)
    v = np.cross(dirn, u)
    v /= np.linalg.norm(v)

    count = max(2, int(length / SPACING))
    for i in range(count):
        t = (i + 0.5) / count
        centre = a + (b - a) * t
        perp = u if i % 2 == 0 else v
        emit_link(out, centre, dirn, perp)
    return np.array(out, dtype="f4")


def look_at(eye, target, up=(0, 1, 0)):
    eye = np.array(eye, dtype=float)
    target = np.array(target, dtype=float)
    f = target - eye
    f /= np.linalg.norm(f)
    s = np.cross(f, np.array(up, dtype=float))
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


SHADER_FRAG = """
#version 150
uniform float Intensity;
in vec2 vUv;
in vec4 vTint;
out vec4 fragColor;
const vec3 DEEP = vec3(0.85, 0.40, 0.02);
const vec3 GOLD = vec3(1.00, 0.84, 0.16);
const vec3 HOT  = vec3(1.00, 0.99, 0.86);
void main() {
    float across = vUv.x * 2.0 - 1.0;
    float sheen = sqrt(max(0.0, 1.0 - across * across));
    vec3 c = mix(DEEP, GOLD, sheen);
    c = mix(c, HOT, pow(sheen, 6.0) * 0.90);
    float a = (0.35 + 0.65 * sheen) * clamp(vTint.a, 0.0, 1.0) * Intensity;
    fragColor = vec4(c, a);
}
"""

SHADER_VERT = """
#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ViewProjection;
out vec2 vUv;
out vec4 vTint;
void main() {
    gl_Position = ViewProjection * vec4(Position, 1.0);
    vUv = UV0;
    vTint = Color;
}
"""


def main():
    import moderngl
    from PIL import Image

    ctx = moderngl.create_standalone_context(require=330)
    prog = ctx.program(vertex_shader=SHADER_VERT, fragment_shader=SHADER_FRAG)
    prog["Intensity"].value = 1.0

    verts = build_chain((-2.8, 2.6, -7.0), (0.9, -1.0, -2.0))
    vao = ctx.vertex_array(prog, [(ctx.buffer(verts.tobytes()), "3f 2f 4f", "Position", "UV0", "Color")])

    view = look_at((0, 0.4, 0), (0, 0.2, -4))
    prog["ViewProjection"].write((perspective() @ view).T.astype("f4").tobytes())

    tex = ctx.texture((W, H), 4, dtype="f1")
    fbo = ctx.framebuffer(color_attachments=[tex])
    fbo.use()
    fbo.clear(0.06, 0.07, 0.09, 1.0)
    ctx.enable(moderngl.BLEND)
    ctx.blend_func = (moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA)
    vao.render(moderngl.TRIANGLES)
    img = np.flipud(np.frombuffer(fbo.read(components=4, dtype="f1"), dtype=np.uint8).reshape(H, W, 4))
    Image.fromarray(img[..., :3]).save(str(OUT))
    print("saved", OUT, "verts", len(verts))


if __name__ == "__main__":
    sys.exit(main())
