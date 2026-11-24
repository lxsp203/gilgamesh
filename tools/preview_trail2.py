"""Trail design preview v2 -- no continuous ribbon.

The previous design read as "a band flying out". These three avoid a solid strip:
E  spark streaks   : many short thin segments scattered along the path
F  comet + sparks : tiny hot core at the head, sparks trailing off
G  broken shards  : a few long thin shards with gaps, like glass shards catching light

Run:    python tools/preview_trail2.py
Output: preview/trail_designs2.png
"""

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 960, 260
PANEL_BG = (8, 7, 6)
GOLD = (255, 184, 56)
HOT = (255, 248, 222)
DEEP = (188, 84, 16)


def trajectory(n=40):
    """Straight-ish flight with a very slight drop, sampled densely for smooth streaks."""
    pts = []
    for i in range(n):
        t = i / (n - 1)
        x = 80 + t * (W - 170)
        y = 132 - math.sin(t * math.pi * 0.6) * 18 + t * t * 10
        pts.append((x, y))
    return pts


def soft_dot(layer, x, y, color, alpha, radius, power=2.0):
    x0, x1 = int(max(0, x - radius)), int(min(W, x + radius + 1))
    y0, y1 = int(max(0, y - radius)), int(min(H, y + radius + 1))
    if x0 >= x1 or y0 >= y1:
        return
    ys, xs = np.mgrid[y0:y1, x0:x1]
    d = np.hypot(xs - x, ys - y)
    falloff = np.clip(1.0 - d / radius, 0.0, 1.0) ** power
    for c in range(3):
        layer[y0:y1, x0:x1, c] += color[c] * alpha * falloff


def stroke(layer, pts, i0, i1, width, color, alpha, jitter, rng):
    """Draw one thin streak along pts[i0..i1] with a lateral offset."""
    off = (rng.random() - 0.5) * jitter
    x0, y0 = pts[i0]
    x1, y1 = pts[i1]
    dx, dy = x1 - x0, y1 - y0
    length = math.hypot(dx, dy) or 1.0
    nx, ny = -dy / length, dx / length
    ax, ay = x0 + nx * off, y0 + ny * off
    bx, by = x1 + nx * off, y1 + ny * off

    hw = width * 0.5
    poly = [
        (ax + nx * hw, ay + ny * hw),
        (ax - nx * hw, ay - ny * hw),
        (bx - nx * hw, by - ny * hw),
        (bx + nx * hw, by + ny * hw),
    ]
    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).polygon(poly, fill=255)
    m = np.asarray(mask, dtype=np.float32) / 255.0
    for c in range(3):
        layer[:, :, c] += m * color[c] * alpha

    # 两端各补一个软点，让线段看不到硬切口
    soft_dot(layer, ax, ay, color, alpha * 0.8, max(1.5, width * 1.6))
    soft_dot(layer, bx, by, color, alpha * 0.6, max(1.2, width * 1.2))


def design_sparks(layer, pts):
    """E: 几十条短的细火星，散布在弹道两侧。"""
    rng = np.random.default_rng(21)
    n = len(pts) - 1
    for _ in range(90):
        t0 = rng.random() ** 1.4
        i0 = min(n - 1, int(t0 * n))
        length = int(2 + rng.random() * 7)
        i1 = min(n, i0 + length)
        if i1 <= i0:
            continue
        fade = (1.0 - t0) ** 1.5
        width = 0.8 + rng.random() * 1.8
        alpha = (0.10 + rng.random() * 0.35) * fade
        color = HOT if rng.random() > 0.6 else GOLD
        stroke(layer, pts, i0, i1, width, color, alpha, jitter=26 * (1 - t0), rng=rng)


def design_comet(layer, pts):
    """F: 头部一颗亮核 + 后面稀疏的长火星（完全没有连续带子）。"""
    head = pts[-1]
    soft_dot(layer, head[0], head[1], HOT, 0.9, 16, power=1.6)
    soft_dot(layer, head[0], head[1], GOLD, 0.35, 34, power=2.2)

    rng = np.random.default_rng(33)
    n = len(pts) - 1
    for _ in range(46):
        t0 = rng.random() ** 1.2
        i0 = min(n - 1, int(t0 * n))
        length = int(3 + rng.random() * 10)
        i1 = min(n, i0 + length)
        if i1 <= i0:
            continue
        fade = (1.0 - t0) ** 2.0
        width = 0.7 + rng.random() * 1.5
        alpha = (0.08 + rng.random() * 0.30) * fade
        stroke(layer, pts, i0, i1, width, GOLD if rng.random() > 0.4 else HOT,
               alpha, jitter=16 * (1 - t0), rng=rng)


def design_shards(layer, pts):
    """G: 少数几条长而细的碎片，中间有断口，像被高速拉断的金色碎片。"""
    rng = np.random.default_rng(9)
    n = len(pts) - 1
    for _ in range(12):
        t0 = rng.random() ** 1.1
        i0 = int(t0 * n)
        length = int(8 + rng.random() * 18)
        i1 = min(n, i0 + length)
        if i1 - i0 < 3:
            continue
        fade = (1.0 - t0) ** 1.3
        width = 1.0 + rng.random() * 2.2
        alpha = (0.12 + rng.random() * 0.26) * fade
        stroke(layer, pts, i0, i1, width, GOLD if rng.random() > 0.5 else HOT,
               alpha, jitter=34 * (1 - t0), rng=rng)


def composite(layer):
    x = layer / 255.0
    x = 1.0 - np.exp(-x * 1.30)
    x = np.power(x, 1 / 1.9)
    out = np.asarray(PANEL_BG, dtype=np.float32) / 255.0 * (1.0 - x) + x
    return (np.clip(out, 0, 1) * 255).astype(np.uint8)


DESIGNS = [
    ("E  spark streaks (90 short sparks)", design_sparks),
    ("F  comet core + sparse long sparks", design_comet),
    ("G  broken golden shards", design_shards),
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
        d.ellipse([x - 6, y - 6, x + 6, y + 6], fill=(236, 236, 240))
        d.rectangle([x + 5, y - 2, x + 40, y + 2], fill=(186, 186, 194))
        sheet.paste(panel, (0, i * H))
        ImageDraw.Draw(sheet).text((14, i * H + 10), name, fill=(255, 226, 150), font=font)

    os.makedirs("preview", exist_ok=True)
    sheet.save("preview/trail_designs2.png")
    print("saved preview/trail_designs2.png", sheet.size)


if __name__ == "__main__":
    main()
