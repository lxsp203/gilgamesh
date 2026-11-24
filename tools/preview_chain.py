"""天之锁链身设计稿。

渲染方式：把锁链投影成屏幕空间的一条带子，对每个像素反算 (沿程 s, 横向 u)，
再代入链节图案函数求距离场 —— 和最终的 fragment 着色器是同一套数学，
所以这里看到的就是实机效果（只是少了 3D 圆管带来的明暗变化）。

三个方案：
  A  半圆环（参考 Shadertoy 的 WaveSDF：上下交错半圆）
  B  经典锁链（交替椭圆环，环中镂空）
  C  分形链（两层不同频率的半圆环叠加）

输出：preview/chain_designs.png
"""

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 1180, 300
BG = np.array([16, 20, 28], dtype=np.float64)
SILVER = np.array([0.86, 0.62, 0.16])
HILIGHT = np.array([1.00, 0.94, 0.70])

LINKS = 14.0


def wave_sdf(px, py):
    """参考实现的 WaveSDF：按 y 正负平移半格再折叠，得到上下交错半圆。"""
    s = np.where(py > 0.0, 1.0, -1.0)
    x = px + s * 0.5
    x = (np.mod(x * 0.5 + 0.5, 1.0)) * 2.0 - 1.0
    return (np.hypot(x, py) - 0.5) * s


def pattern_a(along, u):
    """A：半圆环。"""
    p = np.stack([along * LINKS + 0.35, u * 1.35], axis=0)
    d = wave_sdf(p[0], p[1])
    return 1.0 - np.abs(d) / 0.16


def pattern_b(along, u):
    """B：交替椭圆环。"""
    n = along * LINKS
    cell = np.mod(n, 1.0)
    idx = np.floor(n)
    p = np.stack([u, cell * 2.0 - 1.0], axis=0)
    swapped = np.mod(idx, 2.0) > 0.5
    px = np.where(swapped, p[1], p[0])
    py = np.where(swapped, p[0], p[1])
    d = np.hypot(px, py * 1.55)
    outer = 1.0 - np.clip((d - 0.75) / 0.20, 0.0, 1.0)
    inner = 1.0 - np.clip((d - 0.40) / 0.15, 0.0, 1.0)
    return outer * (1.0 - inner)


def pattern_b2(along, u):
    """B2：环环相扣 —— 正对镜头的环画成椭圆，侧过来的环压成细竖条。"""
    n = along * LINKS
    cell = np.mod(n, 1.0)
    idx = np.floor(n)
    face = np.mod(idx, 2.0) < 0.5

    py = cell * 2.0 - 1.0
    rx = np.where(face, u / 0.95, u / 0.28)
    ry = np.where(face, py / 0.62, py / 1.05)
    d = np.hypot(rx, ry)
    outer = 1.0 - np.clip((d - 0.86) / 0.16, 0.0, 1.0)
    inner = 1.0 - np.clip((d - 0.50) / 0.16, 0.0, 1.0)
    return outer * (1.0 - inner)


def pattern_b3(along, u, roundness=0.0):
    """B3：方环环环相扣。正对的环是方框，侧过来的压成细竖条。

    roundness = 0 是纯直角方环，1 是圆角方环（介于方与椭圆之间）。
    """
    n = along * LINKS
    cell = np.mod(n, 1.0)
    idx = np.floor(n)
    face = np.mod(idx, 2.0) < 0.5

    py = cell * 2.0 - 1.0
    rx = np.where(face, u / 0.92, u / 0.22)
    ry = np.where(face, py / 0.92, py / 1.05)
    # 方框 SDF（切比雪夫距离）与圆 SDF 混合，得到圆角方环
    box = np.maximum(np.abs(rx), np.abs(ry))
    circle = np.hypot(rx, ry)
    d = box * (1.0 - roundness) + circle * roundness

    outer = 1.0 - np.clip((d - 0.88) / 0.14, 0.0, 1.0)
    inner = 1.0 - np.clip((d - 0.58) / 0.15, 0.0, 1.0)
    return outer * (1.0 - inner)


def pattern_c(along, u):
    """C：分形链，两层频率叠加。"""
    base = pattern_a(along, u)
    p = np.stack([along * LINKS * 2.0 + 0.1, u * 2.7], axis=0)
    d = wave_sdf(p[0], p[1])
    fine = 1.0 - np.abs(d) / 0.13
    return np.maximum(base, fine * 0.75)


DESIGNS = [
    ("B4 square links, rounded corners — GOLD", lambda a, u: pattern_b3(a, u, 0.45)),
]


def render_strip(pattern, origin, target, width0, width1):
    """在 origin→target 这条带子上逐像素求值。"""
    img = np.zeros((H, W, 3), dtype=np.float64) + BG
    ax, ay = origin
    bx, by = target
    dx, dy = bx - ax, by - ay
    length = math.hypot(dx, dy)
    ux, uy = dx / length, dy / length
    nx, ny = -uy, ux

    xs, ys = np.meshgrid(np.arange(W) + 0.5, np.arange(H) + 0.5)
    rx, ry = xs - ax, ys - ay
    s = (rx * ux + ry * uy) / length
    d = rx * nx + ry * ny

    inside = (s >= 0.0) & (s <= 1.0)
    width = width0 + (width1 - width0) * np.clip(s, 0, 1)
    uu = d / np.maximum(width, 1e-6)

    value = np.zeros_like(s)
    value[inside] = pattern(s[inside], uu[inside])
    alpha = np.clip(value, 0.0, 1.0)

    # 金属着色：越靠边缘越亮
    sheen = 0.45 + 0.55 * np.clip(1.0 - np.abs(uu), 0.0, 1.0)
    colour = SILVER[None, None, :] * (1 - sheen[..., None]) + HILIGHT[None, None, :] * sheen[..., None]

    for c in range(3):
        img[:, :, c] = img[:, :, c] * (1 - alpha) + colour[:, :, c] * 255 * alpha
    return img


def draw_head(img, target, angle, size):
    pil = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))
    d = ImageDraw.Draw(pil)
    tx, ty = target
    ux, uy = math.cos(angle), math.sin(angle)
    nx, ny = -uy, ux
    tip = (tx + ux * size * 1.9, ty + uy * size * 1.9)
    base1 = (tx - ux * size * 0.5 + nx * size * 0.62, ty - uy * size * 0.5 + ny * size * 0.62)
    base2 = (tx - ux * size * 0.5 - nx * size * 0.62, ty - uy * size * 0.5 - ny * size * 0.62)
    d.polygon([tip, base1, base2], fill=(226, 232, 244))
    d.line([base1, tip], fill=(255, 255, 255), width=2)
    return pil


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
    origin = (60, 250)
    target = (1040, 90)

    for i, (name, pattern) in enumerate(DESIGNS):
        img = render_strip(pattern, origin, target, 22, 12)
        angle = math.atan2(target[1] - origin[1], target[0] - origin[0])
        panel = draw_head(img, target, angle, 13)
        d = ImageDraw.Draw(panel)
        d.ellipse([origin[0] - 16, origin[1] - 16, origin[0] + 16, origin[1] + 16],
                  outline=(255, 200, 90), width=2)
        d.text((origin[0] - 10, origin[1] + 20), "gate", fill=(255, 200, 90), font=font)
        sheet.paste(panel, (0, i * H))
        ImageDraw.Draw(sheet).text((16, i * H + 10), name, fill=(255, 226, 150), font=font)

    os.makedirs("preview", exist_ok=True)
    sheet.save("preview/chain_designs.png")
    print("saved preview/chain_designs.png", sheet.size)


if __name__ == "__main__":
    main()
