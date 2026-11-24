"""光尾重构稿 v6：逐像素光线求交渲染。

上一版是把带子拆成小四边形来画，结果全是网格缝隙。这一版改成对每个像素
求「到弹道直线的最近点」，由此得到 (t, u)，直接代入和着色器完全相同的数学，
所以画出来就是最终效果，没有栅格化痕迹。

拖尾由七层构成（和门同样的做法）：
  L1 核心丝   锐利的白热中线
  L2 柔光体   包裹核心的体积光
  L3 边缘扰动 fbm 调制带宽，轮廓不是直线
  L4 液态纹理 fbm 调制内部明暗
  L5 行波     三道亮带沿 t 向弹头移动
  L6 头部爆发 弹头处径向光
  L7 余烬     沿路径撒的细光点

输出：preview/trail_design_v6.png
"""

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 1240, 620
FOV = math.radians(70.0)
F = 1.0 / math.tan(FOV / 2.0)

AMBER = np.array([0.92, 0.42, 0.06])
GOLD = np.array([1.00, 0.80, 0.32])
WHITE = np.array([1.00, 0.97, 0.88])

# 弹道：从左侧近处扫向右前方，跨越整个画面
A = np.array([-9.0, 2.2, -13.0])
B = np.array([7.0, -1.6, -8.0])
V = B - A


def vnoise(x, y, seed=0):
    xi = np.floor(x)
    yi = np.floor(y)
    xf = x - xi
    yf = y - yi
    xf = xf * xf * (3 - 2 * xf)
    yf = yf * yf * (3 - 2 * yf)
    xi = xi.astype(np.int64)
    yi = yi.astype(np.int64)

    def h(a, b):
        n = (a * 374761393 + b * 668265263 + (seed * 1013904223) % 4294967296) & 0xFFFFFFFF
        n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
        return ((n ^ (n >> 16)) & 0xFFFF) / 65535.0

    return ((h(xi, yi) * (1 - xf) + h(xi + 1, yi) * xf) * (1 - yf)
            + (h(xi, yi + 1) * (1 - xf) + h(xi + 1, yi + 1) * xf) * yf)


def fbm(x, y, octaves=3, seed=0):
    total = np.zeros_like(x, dtype=np.float64)
    amp = 0.5
    for i in range(octaves):
        total += amp * vnoise(x, y, seed + i * 17)
        x = x * 2.03
        y = y * 2.03
        amp *= 0.5
    return total


def half_width(t):
    return 0.10 + 0.95 * t ** 1.2


def shade(t, u):
    """核心着色函数：t 沿弹道 0..1，u 横跨带子（-1..1 之外为背景）。"""
    warp = fbm(t * 5.0 + 3.0, u * 0.8 + 1.0, seed=11) * 0.30
    uu = u / (0.70 + warp)

    core = np.exp(-(uu / 0.13) ** 2)
    glow = np.exp(-(uu / 1.00) ** 2) * 0.45
    aura = np.exp(-(uu / 2.20) ** 2) * 0.10

    # 液态金：高频噪声，让金在流动
    liquid = 0.35 + 1.30 * fbm(t * 16.0, uu * 3.5, seed=23)

    # 内部细丝：把噪声抬到高位、再立方，得到细而亮的丝
    filament = np.clip(fbm(t * 13.0, uu * 5.0 + 7.0, seed=57) - 0.52, 0.0, None) * 3.2
    filament = filament ** 1.6

    wave = np.zeros_like(t)
    for k in range(3):
        centre = (t * 1.10 + k / 3.0) % 1.10
        wave += np.exp(-((t - centre) / 0.09) ** 2) * (0.55 - 0.12 * k)

    length = np.clip(t, 0, 1) ** 1.4
    body = core * 1.20 + glow + aura
    intensity = body * (liquid + filament * (0.35 + core * 0.9)) * (0.55 + wave) * length

    colour = AMBER + (GOLD - AMBER) * np.clip(intensity * 1.5, 0, 1)[..., None]
    colour = colour + (WHITE - colour) * np.clip(core * 0.55 + filament * 0.25, 0, 1)[..., None]
    return colour, intensity


def render():
    # ---- 每个像素的射线方向
    xs = np.arange(W) + 0.5
    ys = np.arange(H) + 0.5
    dx = ((xs - W * 0.5) / (F * H * 0.5))[None, :]
    dy = (-(ys - H * 0.5) / (F * H * 0.5))[:, None]
    D = np.stack([np.broadcast_to(dx, (H, W)),
                  np.broadcast_to(dy, (H, W)),
                  np.full((H, W), -1.0)], axis=-1)

    # ---- 射线与弹道直线的最近点
    a = np.sum(D * D, axis=-1)
    b = D @ V
    c = float(V @ V)
    d = -(D @ A)
    e = -float(V @ A)
    denom = a * c - b * b
    denom = np.where(np.abs(denom) < 1e-9, 1e-9, denom)

    s = (b * e - c * d) / denom          # 射线参数
    t = (a * e - b * d) / denom          # 弹道参数
    t_raw = t
    t = np.clip(t, 0.0, 1.0)

    Q = A + t[..., None] * V             # 弹道上最近点
    S = s[..., None] * D                 # 射线上最近点
    offset = Q - S
    dist = np.linalg.norm(offset, axis=-1)

    # 横向符号：以「弹道方向 × 视线方向」为基准
    mid = A + 0.5 * V
    perp = np.cross(V / np.linalg.norm(V), mid / np.linalg.norm(mid))
    perp /= np.linalg.norm(perp)
    signed = offset @ perp

    width_noise = 0.60 + 1.00 * fbm(t * 9.0, np.zeros_like(t) + 0.5, seed=41)
    u = signed / (half_width(t) * width_noise)
    colour, intensity = shade(t, u)

    # 只有接近带子本体的像素才有贡献
    end_mask = ((t_raw > 0.0) & (s > 0.0)).astype(np.float64)
    end_mask *= np.clip((1.0 - t_raw) / 0.06, 0.0, 1.0)   # 头部平滑收尾，避免硬切口
    alpha = np.clip(intensity, 0.0, 1.0) * np.clip(end_mask, 0.0, 1.0) \
        * np.exp(-(np.maximum(dist - 1.2, 0.0) / 3.0) ** 2)
    rgb = colour * alpha[..., None] * 255.0

    # ---- L6 头部爆发
    for centre, radius, power in ((B, 16.0, 0.9), (B, 5.0, 1.4)):
        p = centre
        depth = -p[2]
        px = W * 0.5 + (p[0] / depth) * (F * H * 0.5)
        py = H * 0.5 - (p[1] / depth) * (F * H * 0.5)
        ys2, xs2 = np.mgrid[0:H, 0:W]
        dd = np.hypot(xs2 - px, ys2 - py) / radius
        flare = np.exp(-dd * dd) * power
        rgb += flare[..., None] * WHITE * 255 * 0.45

    # ---- 背景
    grad = np.linspace(0.11, 0.02, H)[:, None, None] * np.array([0.6, 0.7, 0.95])
    rgb = rgb + grad * 255.0

    # ---- L7 余烬：必须加法叠加，不能像 PIL 那样覆盖像素（否则会在亮带子上打出黑洞）
    rng = np.random.default_rng(9)
    ys3, xs3 = np.mgrid[0:H, 0:W]
    for _ in range(90):
        tt = rng.random() ** 1.6
        p3 = A + tt * V
        jitter = (rng.random() - 0.5) * 1.1 * half_width(tt)
        p3 = p3 + perp * jitter
        depth = -p3[2]
        px = W * 0.5 + (p3[0] / depth) * (F * H * 0.5)
        py = H * 0.5 - (p3[1] / depth) * (F * H * 0.5)
        r = 0.9 + rng.random() * 2.2
        dd = np.hypot(xs3 - px, ys3 - py) / r
        dot = np.exp(-dd * dd) * 0.55 * (1.0 - tt * 0.5)
        tint = WHITE if rng.random() > 0.4 else GOLD
        rgb += dot[..., None] * tint * 255.0 * 0.6

    x = rgb / 255.0
    x = 1.0 - np.exp(-x * 1.2)
    image = (np.clip(x, 0, 1) * 255).astype(np.uint8)
    pil = Image.fromarray(image)
    draw = ImageDraw.Draw(pil)

    # ---- 弹头画一把剑
    head = B
    tail = A + 0.97 * V
    depth = -head[2]
    hx = W * 0.5 + (head[0] / depth) * (F * H * 0.5)
    hy = H * 0.5 - (head[1] / depth) * (F * H * 0.5)
    dt = -tail[2]
    tx = W * 0.5 + (tail[0] / dt) * (F * H * 0.5)
    ty = H * 0.5 - (tail[1] / dt) * (F * H * 0.5)
    ux, uy = hx - tx, hy - ty
    n = math.hypot(ux, uy) or 1.0
    ux, uy = ux / n, uy / n
    nx, ny = -uy, ux
    draw.polygon([(hx + ux * 30, hy + uy * 30),
                  (hx - ux * 16 + nx * 4, hy - uy * 16 + ny * 4),
                  (hx - ux * 16 - nx * 4, hy - uy * 16 - ny * 4)],
                 fill=(238, 240, 248, 255))

    return pil


def main():
    image = render()
    draw = ImageDraw.Draw(image)
    font = None
    for p in (r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"):
        try:
            font = ImageFont.truetype(p, 19)
            break
        except OSError:
            continue
    if font is None:
        font = ImageFont.load_default()
    draw.text((22, 16), "光尾重构稿 v6｜核心丝 + 柔光体 + 边缘扰动 + 液态纹理 + 行波 + 头部爆发 + 余烬",
              fill=(255, 226, 150), font=font)

    os.makedirs("preview", exist_ok=True)
    image.save("preview/trail_design_v6.png")
    print("saved preview/trail_design_v6.png", image.size)


if __name__ == "__main__":
    main()
