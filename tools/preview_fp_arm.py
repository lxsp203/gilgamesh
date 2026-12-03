# -*- coding: utf-8 -*-
"""第一人称手臂布局 · 三档对比标注图。

几何算法与 FirstPersonArm.java 相同（视图空间 x 右 / y 上 / z = 距离，fov 70，16:9）。

三档只有「手（拳头）在哪」不同，肩方向固定、臂长 0.75、粗 0.25：
    A  持物锚点 (0.56, -0.52, 0.72)   ← 现在代码用的，在画面 82% / 100%（几乎出屏）
    B  拳头     (0.45, -0.40, 1.10)   ← 屏幕约 67% / 77%
    C  拳头偏右 (0.60, -0.46, 1.05)   ← 屏幕约 74% / 79%

产物：preview/fp_arm_layout.png
"""
from __future__ import division, print_function

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
OUT = os.path.join(ROOT, "preview", "fp_arm_layout.png")

PW, PH = 820, 470
GAP = 20
W, H = PW * 3 + GAP * 4, PH + 140
FOV = 70.0

UPPER = 0.375
FORE = 0.375
THICK = 0.25
REACH = 0.70
GATE_R = 0.26

# 肩相对手的方向（固定）
DIR_SHOULDER = np.array([0.55, -0.70, -0.45])

VARIANTS = [
    ("A · 持物锚点 (0.56,-0.52,0.72)", np.array([0.56, -0.52, 0.72])),
    ("B · 拳头 (0.45,-0.40,1.10)", np.array([0.45, -0.40, 1.10])),
    ("C · 拳头偏右 (0.60,-0.46,1.05)", np.array([0.60, -0.46, 1.05])),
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


F = 0.5 * PH / math.tan(math.radians(FOV) * 0.5)


def project(p):
    z = max(p[2], 1e-4)
    return (PW * 0.5 + F * p[0] / z, PH * 0.5 - F * p[1] / z)


def screen_pct(p):
    x, y = project(p)
    return 100.0 * x / PW, 100.0 * y / PH


def solve_elbow(s, h):
    axis = h - s
    d = np.linalg.norm(axis)
    d = max(abs(UPPER - FORE) + 1e-3, min(UPPER + FORE - 1e-3, d))
    dv = axis / np.linalg.norm(axis)
    a = (d * d + UPPER * UPPER - FORE * FORE) / (2.0 * d)
    b = math.sqrt(max(0.0, UPPER * UPPER - a * a))
    perp = np.cross(dv, np.array([1.0, 0.0, 0.0]))
    if np.linalg.norm(perp) < 1e-6:
        perp = np.array([0.0, 1.0, 0.0])
    perp = perp / np.linalg.norm(perp)
    if perp[1] > 0:
        perp = -perp
    return s + dv * a + perp * b


def segment_faces(a, b, thick):
    axis = b - a
    ln = np.linalg.norm(axis)
    y = axis / ln
    c = (a + b) * 0.5
    to_eye = -c
    z = to_eye - y * np.dot(to_eye, y)
    z = z / np.linalg.norm(z) if np.linalg.norm(z) > 1e-6 else np.array([0.0, 0.0, -1.0])
    x = np.cross(y, z)
    x = x / np.linalg.norm(x)
    hw = thick * 0.5
    hx, hz, hy = x * hw, z * hw, y * (ln * 0.5)
    pts = {
        "000": c - hx - hy - hz, "001": c - hx - hy + hz,
        "010": c - hx + hy - hz, "011": c - hx + hy + hz,
        "100": c + hx - hy - hz, "101": c + hx - hy + hz,
        "110": c + hx + hy - hz, "111": c + hx + hy + hz,
    }
    light = np.array([-0.35, 0.55, -0.75])
    light = light / np.linalg.norm(light)
    faces = []
    for key, normal in ((("001", "101", "111", "011"), -x), (("100", "000", "010", "110"), x),
                        (("000", "001", "011", "010"), -z), (("101", "100", "110", "111"), z),
                        (("011", "111", "110", "010"), y), (("000", "100", "101", "001"), -y)):
        shade = 0.45 + 0.55 * max(0.0, float(np.dot(normal, light)))
        faces.append(([pts[k] for k in key], shade))
    return faces


def draw_faces(d, faces, colour):
    polys = sorted(((sum(p[2] for p in pts) / len(pts), pts, shade)
                    for pts, shade in faces), key=lambda t: -t[0])
    for _, pts, shade in polys:
        xy = [project(p) for p in pts]
        rgb = tuple(int(min(255, c * shade)) for c in colour)
        d.polygon(xy, fill=rgb, outline=(18, 18, 22))


def panel(hand, title, f_lbl, f_small):
    img = Image.new("RGBA", (PW, PH), (18, 19, 23, 255))
    d = ImageDraw.Draw(img, "RGBA")

    d.line([(PW // 2, 0), (PW // 2, PH)], fill=(58, 60, 68, 255), width=1)
    d.line([(0, PH // 2), (PW, PH // 2)], fill=(58, 60, 68, 255), width=1)

    gate = hand + np.array([0.0, 0.20, 0.10])
    dirn = DIR_SHOULDER / np.linalg.norm(DIR_SHOULDER)
    shoulder = hand + dirn * REACH
    elbow = solve_elbow(shoulder, hand)

    ring = [gate + np.array([math.cos(2 * math.pi * i / 64) * GATE_R, 0.0,
                             math.sin(2 * math.pi * i / 64) * GATE_R]) for i in range(64)]
    d.polygon([project(p) for p in ring], fill=(200, 150, 60, 110), outline=(255, 214, 120, 210))

    draw_faces(d, segment_faces(shoulder, elbow, THICK), (34, 158, 168))
    draw_faces(d, segment_faces(elbow, hand, THICK), (178, 128, 96))

    def mark(p, text, colour, dx=12, dy=-12):
        x, y = project(p)
        d.ellipse([x - 5, y - 5, x + 5, y + 5], fill=(10, 10, 12, 255), outline=colour + (255,), width=2)
        tw = d.textlength(text, font=f_small)
        ax = x + dx + (4 if dx >= 0 else -4 - tw)
        d.rectangle([ax - 3, y + dy - 2, ax + tw + 3, y + dy + 18], fill=(6, 6, 8, 210))
        d.text((ax, y + dy - 1), text, font=f_small, fill=colour)

    mark(hand, "手", (150, 255, 170), 12, 20)
    mark(gate, "门", (255, 214, 110), 12, -26)
    mark(shoulder, "肩", (255, 140, 120), 10, 8)

    d.rectangle([0, 0, PW - 1, PH - 1], outline=(80, 82, 92, 255))
    d.text((10, 8), title, font=f_lbl, fill=(238, 228, 208))
    return img


def main():
    canvas = Image.new("RGB", (W, H), (10, 11, 14))
    d = ImageDraw.Draw(canvas)
    f_big, f_lbl, f_small = font(28), font(20), font(15)

    d.text((GAP, 14), "第一人称手臂 · 三档对比（fov 70 / 16:9，灰十字 = 画面中心）",
           font=f_big, fill=(236, 226, 206))
    d.text((GAP, 50), "三档只有拳头位置不同；肩在手右下方 0.70 格，臂长 0.75，粗 0.25，门在手上方 0.20 格",
           font=f_small, fill=(150, 145, 132))

    for i, (title, hand) in enumerate(VARIANTS):
        x = GAP + i * (PW + GAP)
        img = panel(hand, title, f_lbl, f_small)
        canvas.paste(img.convert("RGB"), (x, 80))
        px, py = screen_pct(hand)
        d.text((x, PH + 92), "拳头在屏幕上：%.0f%% 宽 / %.0f%% 高" % (px, py),
               font=f_small, fill=(186, 178, 162))

    canvas.save(OUT)
    print("写出", OUT, canvas.size)


if __name__ == "__main__":
    main()
