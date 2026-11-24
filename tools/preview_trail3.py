"""Trail design preview v3 -- soft-dot tongue, no polygons at all.

A ribbon reads as a band because it has hard edges. These designs build the trail
from overlapping soft dots with decreasing radius, so the silhouette is a glow
tongue with no visible border, then layer sparks and a hot core on top.

K  soft tongue + sparks
L  tongue with white-hot head, deeper tail, more sparks
M  sparse sparks only, thick

Run:    python tools/preview_trail3.py
Output: preview/trail_designs3.png
"""

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 960, 260
PANEL_BG = (8, 7, 6)
GOLD = (255, 176, 48)
HOT = (255, 250, 230)
DEEP = (176, 74, 12)


def trajectory(n=64):
    pts = []
    for i in range(n):
        t = i / (n - 1)
        x = 80 + t * (W - 170)
        y = 132 - math.sin(t * math.pi * 0.6) * 16 + t * t * 8
        pts.append((x, y))
    return pts


def soft_dot(layer, x, y, color, alpha, radius, power=2.0):
    if radius <= 0.2 or alpha <= 0.001:
        return
    x0, x1 = int(max(0, x - radius)), int(min(W, x + radius + 1))
    y0, y1 = int(max(0, y - radius)), int(min(H, y + radius + 1))
    if x0 >= x1 or y0 >= y1:
        return
    ys, xs = np.mgrid[y0:y1, x0:x1]
    d = np.hypot(xs - x, ys - y)
    falloff = np.clip(1.0 - d / radius, 0.0, 1.0) ** power
    for c in range(3):
        layer[y0:y1, x0:x1, c] += color[c] * alpha * falloff


def tongue(layer, pts, head_radius, tail_radius, head_alpha, tail_alpha, color_at, power=2.0):
    """沿弹道叠软光点，靠密度和递减半径形成连续的“光舌”。"""
    n = len(pts) - 1
    for i, (x, y) in enumerate(pts):
        t = i / n
        radius = head_radius + (tail_radius - head_radius) * t
        alpha = head_alpha + (tail_alpha - head_alpha) * t
        soft_dot(layer, x, y, color_at(t), alpha, radius, power)


def spark(layer, x, y, size, color, alpha):
    soft_dot(layer, x, y, color, alpha, size, power=1.6)
    soft_dot(layer, x, y, HOT, alpha * 0.7, max(1.0, size * 0.45), power=1.4)


def scatter_sparks(layer, pts, count, seed, spread, size_min, size_max, alpha_scale):
    rng = np.random.default_rng(seed)
    n = len(pts) - 1
    for _ in range(count):
        t = rng.random() ** 1.5
        i = min(n, int(t * n))
        x, y = pts[i]
        x += (rng.random() - 0.5) * spread * (1 - t)
        y += (rng.random() - 0.5) * spread * (1 - t)
        size = size_min + rng.random() * (size_max - size_min)
        alpha = alpha_scale * (1 - t) ** 1.6 * (0.35 + rng.random() * 0.65)
        spark(layer, x, y, size, GOLD if rng.random() > 0.35 else HOT, alpha)


def design_k(layer, pts):
    tongue(layer, pts, 22, 1.5, 0.30, 0.010,
           color_at=lambda t: tuple(HOT[c] * (1 - t) ** 2 + DEEP[c] * (1 - (1 - t) ** 2) for c in range(3)))
    scatter_sparks(layer, pts, 26, 11, 18, 1.5, 4.0, 0.55)


def design_l(layer, pts):
    tongue(layer, pts, 30, 2.0, 0.34, 0.012,
           color_at=lambda t: tuple(HOT[c] * (1 - t) ** 3 + DEEP[c] * (1 - (1 - t) ** 3) for c in range(3)),
           power=2.4)
    # 核心：头部一颗更小更亮的点，制造“白热”感
    x, y = pts[-1]
    soft_dot(layer, x, y, HOT, 0.85, 11, power=1.3)
    soft_dot(layer, x, y, GOLD, 0.30, 26, power=2.0)
    scatter_sparks(layer, pts, 44, 23, 26, 1.2, 5.0, 0.60)


def design_m(layer, pts):
    scatter_sparks(layer, pts, 120, 5, 30, 1.0, 6.0, 0.75)
    x, y = pts[-1]
    soft_dot(layer, x, y, HOT, 0.9, 13, power=1.3)


def composite(layer):
    x = layer / 255.0
    x = 1.0 - np.exp(-x * 1.25)
    x = np.power(x, 1 / 2.0)
    out = np.asarray(PANEL_BG, dtype=np.float32) / 255.0 * (1.0 - x) + x
    return (np.clip(out, 0, 1) * 255).astype(np.uint8)


DESIGNS = [
    ("K  soft glow tongue + 26 sparks", design_k),
    ("L  white-hot head + deeper tail + 44 sparks", design_l),
    ("M  sparks only, no tongue", design_m),
]


def main():
    font = None
    for path in (r"C:\Windows\Fonts\consola.ttf", r"C:\Windows\Fonts\msyh.ttc"):
        try:
            font = ImageFont.truetype(path, 16)
            break
        except OSError:
            continue
    if font is None:
        font = ImageFont.load_default()

    sheet = Image.new("RGB", (W, H * len(DESIGNS)), (0, 0, 0))
    pts = trajectory()
    for i, (name, fn) in enumerate(DESIGNS):
        layer = np.zeros((H, W, 3), dtype=np.float32)
        fn(layer, pts)
        panel = Image.fromarray(composite(layer))
        d = ImageDraw.Draw(panel)
        x, y = pts[-1]
        d.ellipse([x - 6, y - 6, x + 6, y + 6], fill=(238, 238, 242))
        d.rectangle([x + 5, y - 2, x + 40, y + 2], fill=(188, 188, 196))
        sheet.paste(panel, (0, i * H))
        ImageDraw.Draw(sheet).text((14, i * H + 10), name, fill=(255, 226, 150), font=font)

    os.makedirs("preview", exist_ok=True)
    sheet.save("preview/trail_designs3.png")
    print("saved preview/trail_designs3.png", sheet.size)


if __name__ == "__main__":
    main()
