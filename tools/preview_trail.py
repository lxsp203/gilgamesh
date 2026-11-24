"""Trail design preview.

Renders the same ballistic arc (slight drop) side-on in 2D with additive blending,
four trail designs side by side. Design first, then port the winner into the mod.

Run:    python tools/preview_trail.py
Output: preview/trail_designs.png
"""

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 960, 260
PANEL_BG = (10, 9, 7)
GOLD = (255, 184, 56)
HOT = (255, 246, 214)
DEEP = (196, 92, 18)


def trajectory(n=14):
    pts = []
    for i in range(n):
        t = i / (n - 1)
        x = 90 + t * (W - 190)
        y = 150 - math.sin(t * math.pi * 0.85) * 46 + t * t * 34
        pts.append((x, y))
    return pts


def add_glow(layer, x, y, color, alpha, radius):
    x0, x1 = int(max(0, x - radius)), int(min(W, x + radius + 1))
    y0, y1 = int(max(0, y - radius)), int(min(H, y + radius + 1))
    if x0 >= x1 or y0 >= y1:
        return
    ys, xs = np.mgrid[y0:y1, x0:x1]
    d = np.hypot(xs - x, ys - y)
    falloff = np.clip(1.0 - d / radius, 0.0, 1.0) ** 2
    for c in range(3):
        layer[y0:y1, x0:x1, c] += color[c] * alpha * falloff


def draw_ribbon(layer, pts, width_fn, color_fn, alpha_fn):
    segments = len(pts) - 1
    for i in range(segments):
        (x0, y0), (x1, y1) = pts[i], pts[i + 1]
        dx, dy = x1 - x0, y1 - y0
        length = math.hypot(dx, dy) or 1.0
        nx, ny = -dy / length, dx / length
        t0 = i / segments
        t1 = (i + 1) / segments
        w0, w1 = width_fn(t0), width_fn(t1)
        c0, c1 = color_fn(t0), color_fn(t1)
        a0, a1 = alpha_fn(t0), alpha_fn(t1)

        mask = Image.new("L", (W, H), 0)
        poly = [
            (x0 + nx * w0, y0 + ny * w0),
            (x0 - nx * w0, y0 - ny * w0),
            (x1 - nx * w1, y1 - ny * w1),
            (x1 + nx * w1, y1 + ny * w1),
        ]
        ImageDraw.Draw(mask).polygon(poly, fill=255)
        m = np.asarray(mask, dtype=np.float32) / 255.0

        for c in range(3):
            layer[:, :, c] += m * (c0[c] + c1[c]) * 0.5 * (a0 + a1) * 0.5


def composite(layer):
    x = layer / 255.0
    x = 1.0 - np.exp(-x * 1.35)
    x = np.power(x, 1 / 1.9)
    out = np.asarray(PANEL_BG, dtype=np.float32) / 255.0 * (1.0 - x) + x
    return (np.clip(out, 0, 1) * 255).astype(np.uint8)


def design_plain(layer, pts):
    draw_ribbon(layer, pts,
                width_fn=lambda t: 9.0,
                color_fn=lambda t: GOLD,
                alpha_fn=lambda t: 0.15 * (1 - t * 0.6))


def design_taper(layer, pts):
    def width(t):
        return 2.0 + 13.0 * (1 - t) ** 1.6

    def color(t):
        k = 1 - t
        return tuple(HOT[c] * k + DEEP[c] * (1 - k) for c in range(3))

    draw_ribbon(layer, pts,
                width_fn=width,
                color_fn=color,
                alpha_fn=lambda t: 0.55 * (1 - t) ** 1.2)


def design_glow(layer, pts):
    design_taper(layer, pts)
    for i, (x, y) in enumerate(pts):
        t = i / (len(pts) - 1)
        add_glow(layer, x, y, GOLD, 0.16 * (1 - t) ** 2, 26)
        add_glow(layer, x, y, HOT, 0.10 * (1 - t) ** 3, 12)

    rng = np.random.default_rng(7)
    for _ in range(38):
        t = rng.random() ** 1.7
        idx = min(len(pts) - 2, int(t * (len(pts) - 1)))
        x0, y0 = pts[idx]
        x1, y1 = pts[idx + 1]
        f = rng.random()
        x = x0 + (x1 - x0) * f + (rng.random() - 0.5) * 26 * (1 - t)
        y = y0 + (y1 - y0) * f + (rng.random() - 0.5) * 26 * (1 - t)
        add_glow(layer, x, y, HOT if rng.random() > 0.5 else GOLD,
                 0.35 * (1 - t) ** 2, 2.5 + rng.random() * 3.5)


def design_afterimage(layer, pts):
    for scale, alpha_scale, color in ((3.4, 0.10, DEEP), (2.1, 0.16, GOLD), (1.0, 0.55, HOT)):
        draw_ribbon(layer, pts,
                    width_fn=lambda t, s=scale: (2.0 + 13.0 * (1 - t) ** 1.6) * s,
                    color_fn=lambda t, c=color: c,
                    alpha_fn=lambda t, a=alpha_scale: a * (1 - t) ** 1.5)


DESIGNS = [
    ("A  current: constant width, low alpha", design_plain),
    ("B  taper + hot head to deep tail", design_taper),
    ("C  taper + outer glow + sparks", design_glow),
    ("D  taper + three afterimage shells", design_afterimage),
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
        d.ellipse([x - 7, y - 7, x + 7, y + 7], fill=(232, 232, 236))
        d.rectangle([x + 6, y - 2, x + 44, y + 2], fill=(180, 180, 190))
        sheet.paste(panel, (0, i * H))
        ImageDraw.Draw(sheet).text((14, i * H + 10), name, fill=(255, 226, 150), font=font)

    os.makedirs("preview", exist_ok=True)
    sheet.save("preview/trail_designs.png")
    print("saved preview/trail_designs.png", sheet.size)


if __name__ == "__main__":
    main()
