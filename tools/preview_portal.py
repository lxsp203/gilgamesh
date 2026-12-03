# -*- coding: utf-8 -*-
"""门的视觉预览：直接用 moderngl 渲染真实的 portal.vsh / portal.fsh。

这是唯一可信的预览途径。之前 preview_gate.py / emu_gate.py 是拿 numpy 手抄一遍
着色器数学，抄着抄着就和 GLSL 漂移了（预览是红盘子，游戏里是铜色盘子）。
这里喂进去的就是 assets 下的原文件，改一行 GLSL 立刻能看到。

    python tools/preview_portal.py

产物：
    preview/portal_look.png     四个视角的拼图
    preview/portal_closeup.png  单扇门大图，用来抠材质
"""

from __future__ import annotations

import os
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
CORE = os.path.join(ROOT, "src", "main", "resources", "assets", "gilgamesh", "shaders", "core")
OUT = os.path.join(ROOT, "preview", "portal_look.png")
OUT_CLOSE = os.path.join(ROOT, "preview", "portal_closeup.png")

# ---------------------------------------------------------------- 几何参数
#
# 和 Java 侧 GateRenderer 里的车削体必须完全一致：这边是"设计稿"，
# Java 只是把同一组数字换成顶点。
# 剖面 (v, 半径, 轴向 z)，半径归一化到 1。前段 (v 0..0.7) 是正对镜头的环面，
# 接近平环；后段弯进喉部。唇只占 x 1.00→0.885，盘面能露出九成。
PROFILE = [
    (0.00, 1.000, 0.010),
    (0.40, 0.976, -0.020),
    (0.75, 0.932, -0.070),
    (1.00, 0.900, -0.150),
]
SEGMENTS = 28
DISC_RADIUS = 0.925
DISC_Z = -0.145
HALO_RADIUS = 2.2

PART_DISC = 1.0
PART_LIP = 2.0
PART_HALO = 3.0


def _vertex(out, x, y, z, u, v, radial, seed, part, alpha):
    # color = (seed, part, radial, alpha)：radial 给唇部用，让它可以和盘面共用 swirl()
    out.append((x, y, z, u, v, seed, part, radial, alpha))


def basis(normal):
    """给定门面法线，构造 (right, up, normal) 正交基。"""
    n = np.asarray(normal, dtype="f4")
    n = n / np.linalg.norm(n)
    helper = np.array([0.0, 1.0, 0.0], dtype="f4")
    if abs(float(n @ helper)) > 0.95:
        helper = np.array([1.0, 0.0, 0.0], dtype="f4")
    right = np.cross(helper, n)
    right = right / np.linalg.norm(right)
    up = np.cross(n, right)
    return right, up, n


def portal_vertices(centre, normal, radius, seed=0.37, alpha=1.0):
    """一扇门：内盘 + 车削唇部，返回 (N, 9) 顶点数组。"""
    right, up, n = basis(normal)
    out = []
    centre = np.asarray(centre, dtype="f4")

    # --- 门外晕：比门大一圈的方片，UV 是以门半径為单位的局部坐标
    hr = HALO_RADIUS * radius
    hz = -0.02 * radius
    for hx, hy in ((-1, -1), (1, -1), (1, 1), (-1, -1), (1, 1), (-1, 1)):
        p = centre + right * (hx * hr) + up * (hy * hr) + n * hz
        _vertex(out, p[0], p[1], p[2], float(hx * HALO_RADIUS), float(hy * HALO_RADIUS),
                0.0, seed, PART_HALO, alpha)

    # --- 内盘：一个四边形，UV 就是 -1..1 的盘面坐标
    corners = [(-1, -1), (-1, 1), (1, 1), (1, -1)]
    for i in (0, 1, 2, 0, 2, 3):
        cx, cy = corners[i]
        p = (centre + right * (cx * DISC_RADIUS * radius)
             + up * (cy * DISC_RADIUS * radius) + n * (DISC_Z * radius))
        _vertex(out, p[0], p[1], p[2], float(cx), float(cy), 0.0, seed, PART_DISC, alpha)

    # --- 唇部：绕法线的车削体
    #
    # 这是 TRIANGLES，一个四边形必须写 6 个顶点（两个三角形）。
    # 写 4 个会让后面的三角形整体错位，看上去就是一圈互相穿插的碎片。
    for seg in range(SEGMENTS):
        a0 = seg / SEGMENTS
        a1 = (seg + 1) / SEGMENTS
        c0, s0 = np.cos(a0 * 2 * np.pi), np.sin(a0 * 2 * np.pi)
        c1, s1 = np.cos(a1 * 2 * np.pi), np.sin(a1 * 2 * np.pi)
        d0 = right * c0 + up * s0
        d1 = right * c1 + up * s1
        for k in range(len(PROFILE) - 1):
            v0, r0, z0 = PROFILE[k]
            v1, r1, z1 = PROFILE[k + 1]
            p00 = centre + d0 * (r0 * radius) + n * (z0 * radius)
            p01 = centre + d0 * (r1 * radius) + n * (z1 * radius)
            p11 = centre + d1 * (r1 * radius) + n * (z1 * radius)
            p10 = centre + d1 * (r0 * radius) + n * (z0 * radius)
            for p, u, vv, rad in ((p00, a0, v0, r0), (p01, a0, v1, r1), (p11, a1, v1, r1),
                                  (p00, a0, v0, r0), (p11, a1, v1, r1), (p10, a1, v0, r0)):
                _vertex(out, p[0], p[1], p[2], u, vv, rad, seed, PART_LIP, alpha)
    return np.array(out, dtype="f4")


def look_at(eye, target, up=(0.0, 1.0, 0.0)):
    eye = np.asarray(eye, dtype="f8")
    target = np.asarray(target, dtype="f8")
    up = np.asarray(up, dtype="f8")
    f = target - eye
    f = f / np.linalg.norm(f)
    s = np.cross(f, up)
    if np.linalg.norm(s) < 1e-6:
        s = np.cross(f, np.array([1.0, 0.0, 0.0]))
    s = s / np.linalg.norm(s)
    u = np.cross(s, f)
    m = np.zeros((4, 4), dtype="f8")
    m[0, :3] = s
    m[1, :3] = u
    m[2, :3] = -f
    m[3, 3] = 1.0
    return m


def perspective(fovy_deg, aspect, near=0.05, far=200.0):
    f = 1.0 / np.tan(np.radians(fovy_deg) / 2.0)
    m = np.zeros((4, 4), dtype="f8")
    m[0, 0] = f / aspect
    m[1, 1] = f
    m[2, 2] = (far + near) / (near - far)
    m[2, 3] = (2 * far * near) / (near - far)
    m[3, 2] = -1.0
    return m


def dome_gates(count=44, centre=(0.0, 1.4, 0.0), radius=4.2, seed=0x9E3779B9):
    """穹顶布点：球面上均匀撒，法线指向球心（= 施术者）。"""
    rng = np.random.default_rng(seed)
    pts = []
    golden = np.pi * (3.0 - np.sqrt(5.0))
    for i in range(count):
        y = 1.0 - (i + 0.5) * 2.0 / count
        r = np.sqrt(max(0.0, 1.0 - y * y))
        th = golden * i
        d = np.array([np.cos(th) * r, y, np.sin(th) * r])
        # 半径抖动 + 尺寸抖动，避免完美球壳的机械感
        dist = radius * (0.82 + 0.36 * rng.random())
        pos = np.asarray(centre) + d * dist
        pts.append(dict(centre=pos, normal=-d, radius=float(0.62 + 0.30 * rng.random()),
                        seed=float(rng.random())))
    return pts


def render_layer(ctx, mgl, gates, eye, target, width, height, time, fov=72.0, cull_distance=0.9):
    prog = ctx.program(
        vertex_shader=open(os.path.join(CORE, "portal.vsh"), encoding="utf-8").read(),
        fragment_shader=open(os.path.join(CORE, "portal.fsh"), encoding="utf-8").read(),
    )
    view = look_at(eye, target)
    proj = perspective(fov, width / height)
    # look_at 只含旋转、不含平移（顶点本来就是相对相机的坐标），
    # 所以这里不能再去清零 vp 的平移列 —— projection 自己的 z 偏移就写在那里。
    vp = proj @ view

    eye = np.asarray(eye, dtype="f8")
    # 贴脸的门会把整屏糊住（游戏里靠距离淡出处理），预览里直接剔除
    visible = [g for g in gates if np.linalg.norm(np.asarray(g["centre"]) - eye) > cull_distance]
    verts = []
    for g in sorted(visible, key=lambda g: -np.linalg.norm(np.asarray(g["centre"]) - eye)):
        verts.append(portal_vertices(g["centre"] - eye, g["normal"], g["radius"], g["seed"]))
    data = np.concatenate(verts, axis=0) if verts else np.zeros((0, 9), dtype="f4")

    vbo = ctx.buffer(np.ascontiguousarray(data, dtype="f4").tobytes())
    vao = ctx.vertex_array(prog, [(vbo, "3f 2f 4f", "Position", "UV0", "Color")])

    prog["ViewProjection"].write(np.ascontiguousarray(vp.T, dtype="f4").tobytes())
    prog["Time"].value = float(time)
    prog["Intensity"].value = 1.0
    prog["Ambient"].value = 1.0

    tex = ctx.texture((width, height), 4, dtype="f2")
    tex.filter = (mgl.LINEAR, mgl.LINEAR)
    fbo = ctx.framebuffer(color_attachments=[tex])
    fbo.use()
    fbo.clear(0.0, 0.0, 0.0, 0.0)
    ctx.enable(mgl.BLEND)
    ctx.blend_func = mgl.ONE, mgl.ONE_MINUS_SRC_ALPHA
    ctx.disable(mgl.DEPTH_TEST)
    ctx.disable(mgl.CULL_FACE)
    vao.render(mgl.TRIANGLES)

    raw = fbo.read(components=4, dtype="f2")
    layer = np.frombuffer(raw, dtype="float16").reshape(height, width, 4).astype(np.float32)
    layer = np.flipud(layer)

    vbo.release()
    vao.release()
    fbo.release()
    tex.release()
    prog.release()
    return layer


def _downsample(img, k):
    h = (img.shape[0] // k) * k
    w = (img.shape[1] // k) * k
    trimmed = img[:h, :w]
    return trimmed.reshape(h // k, k, w // k, k, img.shape[2]).mean(axis=(1, 3))


def _upsample_bilinear(img, height, width):
    """双线性放大（纯 numpy，PIL 不收 float 图像）。"""
    h, w = img.shape[:2]
    ys = np.linspace(0, h - 1, height, dtype=np.float32)
    xs = np.linspace(0, w - 1, width, dtype=np.float32)
    y0 = np.floor(ys).astype(int)
    x0 = np.floor(xs).astype(int)
    y1 = np.minimum(y0 + 1, h - 1)
    x1 = np.minimum(x0 + 1, w - 1)
    fy = (ys - y0)[:, None, None]
    fx = (xs - x0)[None, :, None]
    top = img[y0][:, x0] * (1 - fx) + img[y0][:, x1] * fx
    bot = img[y1][:, x0] * (1 - fx) + img[y1][:, x1] * fx
    return top * (1 - fy) + bot * fy


def _box_blur(img, radius):
    out = img
    for _ in range(2):
        pad = np.pad(out, ((radius, radius), (radius, radius), (0, 0)), mode="edge")
        acc = np.zeros_like(out)
        n = 0
        for dy in range(-radius, radius + 1):
            for dx in range(-radius, radius + 1):
                acc += pad[radius + dy:pad.shape[0] - radius + dy,
                           radius + dx:pad.shape[1] - radius + dx]
                n += 1
        out = acc / n
    return out


def bloom(layer, strength=0.30):
    """近似 Java 侧的三级泛光：缩小 → 模糊 → 放大叠加。"""
    rgb = layer[..., :3]
    total = np.zeros_like(rgb)
    for level, weight in ((4, 0.55), (8, 0.35), (16, 0.25)):
        small = _box_blur(_downsample(rgb, level), 2)
        total += _upsample_bilinear(small, rgb.shape[0], rgb.shape[1]) * weight
    return np.concatenate([rgb + total * strength, layer[..., 3:4]], axis=2)


def tonemap(rgb, exposure=0.90):
    """保色相软肩 + gamma，和 gate_composite.fsh 一致。"""
    c = np.maximum(rgb * exposure, 0.0)
    peak = c.max(axis=2, keepdims=True)
    mapped = 0.75 + 0.25 * (1.0 - np.exp(-np.maximum(peak - 0.75, 0.0) * 1.1))
    scale = np.where(peak > 0.75, mapped / np.maximum(peak, 1e-5), 1.0)
    c = c * scale
    return np.clip(c, 0.0, 1.0) ** (1.0 / 2.2)


def backdrop(width, height, haze=1.0):
    """参考图的背景是一片金色雾，不是天空；预览里压暗，免得盖过门本身。"""
    yy, xx = np.mgrid[0:height, 0:width].astype(np.float32)
    yy /= height
    xx /= width
    d = np.hypot((xx - 0.5) * 1.15, (yy - 0.45) * 1.35)
    glow = np.clip(1.0 - d * 1.25, 0.0, 1.0) ** 2.0
    base = np.array([0.090, 0.042, 0.008], dtype=np.float32)
    hot = np.array([0.980, 0.620, 0.150], dtype=np.float32)
    return base + (hot - base) * (glow[..., None] * 0.55 * haze)


def compose(layer, width, height, haze=1.0):
    lit = bloom(layer)
    bg = backdrop(width, height, haze)
    return tonemap(lit[..., :3] + bg * (1.0 - lit[..., 3:4]))


def closeup(ctx, mgl, path, size=760, dist=2.6):
    one = [dict(centre=(0.0, 0.0, 0.0), normal=(0.0, 0.0, -1.0), radius=1.0, seed=0.37)]
    layer = render_layer(ctx, mgl, one, (0.0, 0.05, -dist), (0.0, 0.0, 0.0), size, size, 7.3)
    img = compose(layer, size, size, haze=0.12)
    _save(img, path)


def _save(img, path):
    from PIL import Image
    Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8)).save(path)


def main() -> int:
    import moderngl
    from PIL import Image, ImageDraw, ImageFont

    ctx = moderngl.create_standalone_context(require=330)
    W, H = 640, 400
    TIME = 7.3

    panels = []

    # 1) 近景：三档视角，看形体是不是"环"而不是"盘"
    one = [dict(centre=(0.0, 0.0, 0.0), normal=(0.0, 0.0, -1.0), radius=1.0, seed=0.37)]
    for label, deg in (("正面", 0.0), ("斜 45°", 45.0), ("斜 70°", 70.0)):
        a = np.radians(deg)
        eye = (np.sin(a) * 2.9, 0.28, -np.cos(a) * 2.9)
        layer = render_layer(ctx, moderngl, one, eye, (0.0, 0.0, 0.0), W, H, TIME)
        panels.append((label, compose(layer, W, H, haze=0.18)))

    # 2) 穹顶全景：看构图
    gates = dome_gates(44, centre=(0.0, 1.35, 0.0), radius=3.9)
    eye = (0.0, 1.95, 5.2)
    layer = render_layer(ctx, moderngl, gates, eye, (0.0, 1.35, 0.0), W, H, TIME, cull_distance=1.5)
    panels.append(("穹顶 44 扇（第三人称机位）", compose(layer, W, H, haze=0.55)))

    try:
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 20)
    except Exception:
        font = ImageFont.load_default()

    sheet = Image.new("RGB", (W * 2, H * 2), (8, 6, 4))
    draw = ImageDraw.Draw(sheet)
    for i, (label, img) in enumerate(panels):
        x = (i % 2) * W
        y = (i // 2) * H
        sheet.paste(Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8)), (x, y))
        draw.rectangle([x, y, x + 250, y + 26], fill=(0, 0, 0))
        draw.text((x + 6, y + 3), label, fill=(255, 214, 130), font=font)
    sheet.save(OUT)

    closeup(ctx, moderngl, OUT_CLOSE)
    print("saved", OUT)
    print("saved", OUT_CLOSE)
    ctx.release()
    return 0


if __name__ == "__main__":
    sys.exit(main())
