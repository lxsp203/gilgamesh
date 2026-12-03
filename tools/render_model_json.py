# -*- coding: utf-8 -*-
"""把 Blockbench 的 model.json 渲染成六视图，每个 element 一种颜色 + 序号。

Blockbench 约定：单位 1/16 格，X 右 / Y 上 / Z 朝南（模型正面朝 -Z）。

六个视角：
    front  从 -Z 看（模型正面）      right  从 +X 看
    back   从 +Z 看                  left   从 -X 看
    top    从 +Y 看                  iso    等轴测

产物：preview/model_elements.png
"""
from __future__ import division, print_function

import json
import math
import os

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SRC = os.path.join(os.path.dirname(ROOT), "model.json")
OUT = os.path.join(ROOT, "preview", "model_elements.png")

PW, PH = 470, 400
COLS, ROWS = 3, 2
GAP = 16
W = GAP + COLS * (PW + GAP)
H = 120 + ROWS * (PH + 46) + GAP

COLOURS = [
    (232, 76, 76),
    (98, 210, 120),
    (96, 156, 240),
    (235, 190, 80),
    (196, 120, 235),
    (90, 220, 220),
]

# (名字, 屏幕右轴, 屏幕上轴, 深度轴)
VIEWS = [
    ("front · 从 -Z 看", (1, 0, 0), (0, 1, 0), (0, 0, 1)),
    ("back · 从 +Z 看", (-1, 0, 0), (0, 1, 0), (0, 0, -1)),
    ("right · 从 +X 看", (0, 0, -1), (0, 1, 0), (-1, 0, 0)),
    ("left · 从 -X 看", (0, 0, 1), (0, 1, 0), (1, 0, 0)),
    ("top · 从 +Y 看", (1, 0, 0), (0, 0, -1), (0, 1, 0)),
    ("iso · 等轴测", None, None, None),
]

FONTS = [r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"]


def font(size):
    for p in FONTS:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                break
    return ImageFont.load_default()


def faces_of(el):
    x0, y0, z0 = el["from"]
    x1, y1, z1 = el["to"]
    return [
        ([(x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (x1, y0, z1)], (1, 0, 0)),
        ([(x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)], (-1, 0, 0)),
        ([(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)], (0, 1, 0)),
        ([(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)], (0, -1, 0)),
        ([(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)], (0, 0, 1)),
        ([(x0, y0, z0), (x0, y1, z0), (x1, y1, z0), (x1, y0, z0)], (0, 0, -1)),
    ]


def draw_view(d, elements, ox, oy, view, f_lbl, f_small):
    name, ra, ua, da = view
    iso = ra is None
    scale = 15.0 if iso else 17.0
    cx, cy = ox + PW * 0.5, oy + PH * 0.5 + 10

    def proj(p):
        x, y, z = p
        if iso:
            c, s = math.cos(math.radians(30)), math.sin(math.radians(30))
            return (cx + (x - z) * c * scale, cy + ((x + z) * s - y) * scale)
        return (cx + (x * ra[0] + y * ra[1] + z * ra[2]) * scale,
                cy - (x * ua[0] + y * ua[1] + z * ua[2]) * scale)

    def depth(p):
        if iso:
            return p[0] + p[1] + p[2]
        return p[0] * da[0] + p[1] * da[1] + p[2] * da[2]

    light = (0.42, 0.78, 0.46)
    ln = math.sqrt(sum(v * v for v in light))
    light = tuple(v / ln for v in light)

    polys = []
    for i, el in enumerate(elements):
        colour = COLOURS[i % len(COLOURS)]
        for corners, normal in faces_of(el):
            if iso:
                facing = normal[0] + normal[1] + normal[2]
                if facing <= 0:
                    continue
            else:
                if sum(n * dd for n, dd in zip(normal, da)) <= 0:
                    continue
            shade = 0.45 + 0.55 * max(0.0, sum(n * l for n, l in zip(normal, light)))
            rgb = tuple(int(min(255, c * shade)) for c in colour)
            polys.append((sum(depth(p) for p in corners) / 4.0, corners, rgb))
    polys.sort(key=lambda t: t[0])
    for _, corners, rgb in polys:
        d.polygon([proj(p) for p in corners], fill=rgb, outline=(14, 14, 18))

    for i, el in enumerate(elements):
        colour = COLOURS[i % len(COLOURS)]
        c = [(el["from"][j] + el["to"][j]) / 2.0 for j in range(3)]
        sx, sy = proj(c)
        r = 12
        d.ellipse([sx - r, sy - r, sx + r, sy + r], fill=(12, 12, 15, 240), outline=colour + (255,), width=2)
        t = str(i + 1)
        tw = d.textlength(t, font=f_small)
        d.text((sx - tw / 2, sy - 8), t, font=f_small, fill=colour)

    d.rectangle([ox, oy, ox + PW, oy + PH], outline=(70, 72, 82))
    d.text((ox + 10, oy + 8), name, font=f_lbl, fill=(226, 218, 200))


def main():
    with open(SRC, "r", encoding="utf-8") as f:
        model = json.load(f)
    elements = model["elements"]

    img = Image.new("RGB", (W, H), (16, 17, 21))
    d = ImageDraw.Draw(img, "RGBA")
    f_big, f_lbl, f_small = font(28), font(19), font(15)

    d.text((GAP, 16), "model.json · 5 个 element · 六视图", font=f_big, fill=(238, 228, 208))
    d.text((GAP, 52), "序号颜色一一对应；每个 element 一种颜色。正面约定为 -Z。",
           font=f_small, fill=(150, 145, 132))

    for k, view in enumerate(VIEWS):
        col, row = k % COLS, k // COLS
        ox = GAP + col * (PW + GAP)
        oy = 90 + row * (PH + 46)
        draw_view(d, elements, ox, oy, view, f_lbl, f_small)

    img.save(OUT)
    print("写出", OUT, img.size)


if __name__ == "__main__":
    main()
