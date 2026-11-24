"""Trail design preview v4 -- drawn in perspective, like the real in-game view.

A projectile leaves a gate to the player's left, crosses the view and flies
toward the crosshair 22 blocks ahead. Four trail treatments are rendered on the
same path so the shapes can be compared directly.

Run:    python tools/preview_trail4.py
Output: preview/trail_designs4.png
"""

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 900, 420
FOV = math.radians(70.0)
F = 1.0 / math.tan(FOV / 2.0)
PANEL = 4

SKY_TOP = np.array([26, 38, 58], dtype=np.float32)
SKY_BOTTOM = np.array([78, 92, 112], dtype=np.float32)
GROUND = np.array([38, 54, 32], dtype=np.float32)

GOLD = (1.00, 0.68, 0.18)
AMBER = (0.92, 0.42, 0.06)
HOT = (1.00, 0.96, 0.86)


def project(p):
    """camera space (looking down -Z) -> screen."""
    depth = -p[2]
    if depth < 0.05:
        return None
    sx = W * 0.5 + (p[0] / depth) * (F * H * 0.5)
    sy = H * 0.5 - (p[1] / depth) * (F * H * 0.5)
    return sx, sy, depth


def path_points(n=64):
    start = np.array([-1.5, 0.28, -1.9])
    end = np.array([0.30, -0.42, -12.0])
    return [start + (end - start) * (i / (n - 1)) for i in range(n)]


def background():
    img = np.zeros((H, W, 3), dtype=np.float32)
    for y in range(H):
        k = y / (H - 1)
        img[y, :, :] = SKY_TOP * (1 - k) + SKY_BOTTOM * k
    horizon = int(H * 0.62)
    img[horizon:, :, :] = GROUND
    return img


def blend_poly(buf, pts, colour, alpha):
    """加法混合一个多边形（近似）。"""
    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).polygon(pts, fill=255)
    m = np.asarray(mask, dtype=np.float32) / 255.0 * alpha
    for c in range(3):
        buf[:, :, c] += m * colour[c] * 255.0


def blend_dot(buf, x, y, radius, colour, alpha):
    if radius < 0.3 or alpha <= 0.002:
        return
    x0, x1 = int(max(0, x - radius)), int(min(W, x + radius + 1))
    y0, y1 = int(max(0, y - radius)), int(min(H, y + radius + 1))
    if x0 >= x1 or y0 >= y1:
        return
    ys, xs = np.mgrid[y0:y1, x0:x1]
    d = np.hypot(xs - x, ys - y) / radius
    falloff = np.clip(1.0 - d, 0.0, 1.0) ** 2.0
    for c in range(3):
        buf[y0:y1, x0:x1, c] += colour[c] * alpha * falloff * 255.0


def colour_at(t):
    """t: 0 tail -> 1 head"""
    return tuple(AMBER[c] * (1 - t) + GOLD[c] * t for c in range(3))


def ribbon(buf, pts, width_head, width_tail, profile, alpha_scale=1.0):
    pts = [pts[0]] + [pts[i].__add__((pts[i+1]-pts[i])*k/4.0) for i in range(len(pts)-1) for k in (1,2,3,4)]
    """Draw a tapering ribbon following the projected path."""
    proj = [project(p) for p in pts]
    for i in range(len(pts) - 1):
        a, b = proj[i], proj[i + 1]
        if a is None or b is None:
            continue
        t = i / (len(pts) - 2)
        dx, dy = b[0] - a[0], b[1] - a[1]
        length = math.hypot(dx, dy) or 1.0
        nx, ny = -dy / length, dx / length
        w = (width_tail + (width_head - width_tail) * t) * (F * H * 0.5) / a[2]
        alpha = profile(t) * alpha_scale
        quad = [
            (a[0] + nx * w, a[1] + ny * w),
            (a[0] - nx * w, a[1] - ny * w),
            (b[0] - nx * w, b[1] - ny * w),
            (b[0] + nx * w, b[1] + ny * w),
        ]
        blend_poly(buf, quad, colour_at(t), alpha)


# ---------------------------------------------------------------- 四种方案

def design_a(buf, pts):
    """A: 单层，高斯截面（当前实现）"""
    ribbon(buf, pts, 0.22, 0.03, lambda t: 0.55 * (t ** 1.6))


def design_b(buf, pts):
    """B: 不画带子，只画一串软光点 + 火星"""
    proj = [project(p) for p in pts]
    rng = np.random.default_rng(4)
    for i, pr in enumerate(proj):
        t = i / (len(proj) - 1)
        radius = (0.02 + 0.30 * t) * (F * H * 0.5) / pr[2]
        blend_dot(buf, pr[0], pr[1], radius, colour_at(t), 0.30 * t ** 1.2)
    for _ in range(46):
        t = rng.random() ** 1.4
        idx = min(len(proj) - 2, int(t * (len(proj) - 1)))
        x = proj[idx][0] + (rng.random() - 0.5) * 40 * (1 - t)
        y = proj[idx][1] + (rng.random() - 0.5) * 40 * (1 - t)
        blend_dot(buf, x, y, 1.2 + rng.random() * 3.0, HOT if rng.random() > 0.5 else GOLD,
                  0.45 * t ** 1.5)


def design_c(buf, pts):
    """C: 双层——宽柔光 + 细亮芯"""
    ribbon(buf, pts, 0.46, 0.06, lambda t: 0.22 * (t ** 1.4))
    ribbon(buf, pts, 0.12, 0.01, lambda t: 0.75 * (t ** 1.8))


def design_d(buf, pts):
    """D: 断续流动的光片"""
    rng = np.random.default_rng(11)
    proj = [project(p) for p in pts]
    for k in range(9):
        start = int(len(pts) * (k / 9.0))
        end = min(len(pts) - 1, start + 4)
        sub = pts[start:end + 1]
        if len(sub) < 2:
            continue
        t0 = start / (len(pts) - 1)
        ribbon(buf, sub, 0.30, 0.05, lambda t, t0=t0: 0.40 * t0 ** 0.8)
    for _ in range(22):
        idx = rng.integers(0, len(proj) - 1)
        t = idx / (len(proj) - 1)
        blend_dot(buf, proj[idx][0], proj[idx][1], 2.0 + rng.random() * 3.0,
                  HOT, 0.35 * t)


def draw_sword(buf, pts):
    """弹头画一把简化的剑，方便看朝向。"""
    head = project(pts[-1])
    prev = project(pts[-4])
    if head is None or prev is None:
        return
    dx, dy = head[0] - prev[0], head[1] - prev[1]
    length = math.hypot(dx, dy) or 1.0
    ux, uy = dx / length, dy / length
    nx, ny = -uy, ux

    tip = (head[0] + ux * 26, head[1] + uy * 26)
    base = (head[0] - ux * 16, head[1] - uy * 16)
    quad = [
        (tip[0], tip[1]),
        (base[0] + nx * 3.4, base[1] + ny * 3.4),
        (base[0] - nx * 3.4, base[1] - ny * 3.4),
    ]
    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).polygon(quad, fill=255)
    m = np.asarray(mask, dtype=np.float32) / 255.0
    for c, value in enumerate((0.93, 0.94, 0.98)):
        buf[:, :, c] = buf[:, :, c] * (1 - m) + value * 255 * m


def draw_gate(buf, pts):
    """起点画一个门环，表明拖尾从门里出来。"""
    p = project(pts[0])
    if p is None:
        return
    radius = 0.55 * (F * H * 0.5) / p[2]
    ys, xs = np.mgrid[0:H, 0:W]
    d = np.hypot(xs - p[0], ys - p[1]) / max(radius, 1.0)
    ring = np.exp(-((d - 1.0) ** 2) / 0.004) * 0.9 + np.clip(1.0 - d, 0, 1) ** 2 * 0.25
    for c, value in enumerate(GOLD):
        buf[:, :, c] += ring * value * 180


DESIGNS = [
    ("A  single ribbon, gaussian cross-section (current)", design_a),
    ("B  soft dots + sparks", design_b),
    ("C  wide glow + thin bright core", design_c),
    ("D  broken flowing sheets", design_d),
]


def main():
    font = None
    for path in (r"C:\Windows\Fonts\consola.ttf", r"C:\Windows\Fonts\msyh.ttc"):
        try:
            font = ImageFont.truetype(path, 15)
            break
        except OSError:
            continue
    if font is None:
        font = ImageFont.load_default()

    pts = path_points()
    sheet = Image.new("RGB", (W, H * len(DESIGNS)), (0, 0, 0))

    for i, (name, fn) in enumerate(DESIGNS):
        buf = background()
        draw_gate(buf, pts)
        fn(buf, pts)
        draw_sword(buf, pts)
        # 轻度色调映射，避免加法叠加处直接爆白
        x = buf / 255.0
        x = 1.0 - np.exp(-x * 1.25)
        panel = (np.clip(x, 0, 1) * 255).astype(np.uint8)
        image = Image.fromarray(panel)
        sheet.paste(image, (0, i * H))
        ImageDraw.Draw(sheet).text((12, i * H + 10), name, fill=(255, 226, 150), font=font)

    os.makedirs("preview", exist_ok=True)
    sheet.save("preview/trail_designs4.png")
    print("saved preview/trail_designs4.png", sheet.size)


if __name__ == "__main__":
    main()
