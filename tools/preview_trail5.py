"""拖尾重构设计稿：把拖尾按门的做法拆成几层来画。

门（gate.fsh）的构成是：液态金(fbm) + 漩涡细丝 + 三道扩散涟漪 + 贴边亮环 + 放射光。
拖尾用同一套语言重做：

  L1 核心丝   exp(-(u/0.22)^2)              一条锐利的白热中线
  L2 柔光体   exp(-(u/0.95)^2) * 0.35       包裹核心的体积光
  L3 边缘扰动  用 fbm 调制带宽，轮廓不再是直线
  L4 液态纹理  fbm(t*9, u*2) 调制内部明暗，金在流动
  L5 行波      3 道高斯亮带沿 t 向弹头移动
  L6 头部爆发  弹头处一团径向光
  L7 余烬      沿路径撒细小光点

输出：preview/trail_design_v5.png（主图 + 分层拆解）
"""

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 1240, 760
FOV = math.radians(70.0)
F = 1.0 / math.tan(FOV / 2.0)

AMBER = np.array([0.92, 0.42, 0.06])
GOLD = np.array([1.00, 0.80, 0.32])
WHITE = np.array([1.00, 0.97, 0.88])


# ------------------------------------------------------------------ 噪声

def value_noise(x, y, seed=0):
    """双线性插值的 value noise。"""
    xi = np.floor(x).astype(np.int64)
    yi = np.floor(y).astype(np.int64)
    xf = x - xi
    yf = y - yi
    xf = xf * xf * (3 - 2 * xf)
    yf = yf * yf * (3 - 2 * yf)

    def h(a, b):
        n = ((a.astype(np.int64) * 374761393 + b.astype(np.int64) * 668265263
              + (seed * 1442695040888963407) % 4294967296) & 0xFFFFFFFF)
        n = ((n ^ (n >> 13)) * 1274126177 & 0xFFFFFFFF)
        return ((n ^ (n >> 16)) & 0xFFFF) / 65535.0

    v00 = h(xi, yi)
    v10 = h(xi + 1, yi)
    v01 = h(xi, yi + 1)
    v11 = h(xi + 1, yi + 1)
    return (v00 * (1 - xf) + v10 * xf) * (1 - yf) + (v01 * (1 - xf) + v11 * xf) * yf


def fbm(x, y, octaves=3, seed=0):
    total = np.zeros_like(x, dtype=np.float64)
    amp = 0.5
    for i in range(octaves):
        total += amp * value_noise(x, y, seed + i)
        x = x * 2.03
        y = y * 2.03
        amp *= 0.5
    return total


# ------------------------------------------------------------------ 投影

def project(p):
    depth = -p[2]
    if depth < 0.05:
        return None
    return (W * 0.5 + (p[0] / depth) * (F * H * 0.5),
            H * 0.5 - (p[1] / depth) * (F * H * 0.5),
            depth)


def path_centre(t):
    """相机空间的弹道：从左侧近处扫向右前方的准星。"""
    a = np.array([-8.5, 1.6, -13.0])
    b = np.array([6.0, -1.4, -9.5])
    return a + (b - a) * t


def path_dir(t):
    a = np.array([-8.5, 1.6, -13.0])
    b = np.array([6.0, -1.4, -9.5])
    d = b - a
    return d / np.linalg.norm(d)


# ------------------------------------------------------------------ 采样层

def sample(t, u, time=0.0):
    """返回 (颜色, 强度)。t: 0 尾 1 头；u: -1..1 横跨带子。"""
    t = np.clip(t, 0.0, 1.0)
    u = np.clip(u, -1.0, 1.0)

    # L3 边缘扰动：用 fbm 让带宽呼吸，轮廓不是直线
    warp = fbm(t * 5.0 + 3.0, u * 0.8 + 1.0, seed=11) * 0.35
    uu = u / (0.75 + warp)

    # L1 核心 / L2 柔光
    core = np.exp(-(uu / 0.22) ** 2)
    glow = np.exp(-(uu / 0.95) ** 2) * 0.35

    # L4 液态金纹理
    liquid = 0.55 + 0.75 * fbm(t * 9.0, uu * 2.2 + t * 1.5, seed=23)

    # L5 三道向弹头移动的行波
    wave = np.zeros_like(t)
    for k in range(3):
        centre = ((t * 1.15 + k / 3.0 + time * 0.15) % 1.15)
        wave += np.exp(-((t - centre) / 0.10) ** 2) * (0.55 - 0.12 * k)

    # 纵向包络：尾端消失、头部最亮
    length = np.clip(t, 0, 1) ** 1.5
    intensity = (core * 1.25 + glow) * liquid * (0.55 + wave) * length

    colour = AMBER + (GOLD - AMBER) * np.clip(intensity * 1.6, 0, 1)[..., None]
    colour = colour + (WHITE - colour) * np.clip(core * 1.1, 0, 1)[..., None]
    return colour, intensity


def half_width(t):
    return 0.10 + 0.95 * t ** 1.2


# ------------------------------------------------------------------ 渲染

def render(embers=True, waves=True, label=""):
    buf = np.zeros((H, W, 3), dtype=np.float64)
    # 夜空背景：一眼能看清金色
    grad = np.linspace(0.10, 0.03, H)[:, None, None]
    buf += grad * np.array([0.55, 0.62, 0.85])

    along_steps = 96
    across_steps = 14

    # 由远到近画，近似遮挡
    for i in range(along_steps - 1, -1, -1):
        t0 = i / along_steps
        t1 = (i + 1) / along_steps
        c0 = path_centre(t0)
        c1 = path_centre(t1)
        d0 = path_dir(t0)
        d1 = path_dir(t1)
        mid = (c0 + c1) * 0.5
        perp0 = np.cross(d0, mid / np.linalg.norm(mid))
        perp1 = np.cross(d1, mid / np.linalg.norm(mid))
        if np.linalg.norm(perp0) < 1e-6 or np.linalg.norm(perp1) < 1e-6:
            continue
        perp0 /= np.linalg.norm(perp0)
        perp1 /= np.linalg.norm(perp1)

        w0 = half_width(t0)
        w1 = half_width(t1)

        for j in range(across_steps):
            u0 = -1 + 2 * j / across_steps
            u1 = -1 + 2 * (j + 1) / across_steps

            p00 = project(c0 + perp0 * w0 * u0)
            p01 = project(c0 + perp0 * w0 * u1)
            p10 = project(c1 + perp1 * w1 * u0)
            p11 = project(c1 + perp1 * w1 * u1)
            if None in (p00, p01, p10, p11):
                continue

            colour, intensity = sample(np.array(t0 + 0.5 / along_steps),
                                       np.array((u0 + u1) * 0.5), 0.0)
            alpha = float(np.clip(intensity, 0, 1)) * 0.95
            if alpha < 0.004:
                continue

            mask = Image.new("L", (W, H), 0)
            ImageDraw.Draw(mask).polygon(
                [(p00[0], p00[1]), (p01[0], p01[1]), (p11[0], p11[1]), (p10[0], p10[1])],
                fill=255)
            m = np.asarray(mask, dtype=np.float64) / 255.0 * alpha
            for c in range(3):
                buf[:, :, c] += m * colour[c] * 255.0

    # L6 头部爆发
    head = project(path_centre(1.0))
    if head is not None:
        ys, xs = np.mgrid[0:H, 0:W]
        d = np.hypot(xs - head[0], ys - head[1])
        flare = np.exp(-(d / 26.0) ** 2) * 1.2 + np.exp(-(d / 7.0) ** 2) * 1.5
        for c in range(3):
            buf[:, :, c] += flare * WHITE[c] * 255 * 0.55

    # L7 余烬
    if embers:
        rng = np.random.default_rng(5)
        for _ in range(70):
            t = rng.random() ** 1.5
            c = path_centre(t)
            jitter = (rng.random() - 0.5) * half_width(t) * 2.6
            perp = np.cross(path_dir(t), c / np.linalg.norm(c))
            if np.linalg.norm(perp) < 1e-6:
                continue
            perp /= np.linalg.norm(perp)
            p = project(c + perp * jitter)
            if p is None:
                continue
            radius = 0.8 + rng.random() * 2.6
            ys, xs = np.mgrid[0:H, 0:W]
            d = np.hypot(xs - p[0], ys - p[1]) / radius
            dot = np.exp(-d * d) * 0.55
            for k in range(3):
                buf[:, :, k] += dot * (WHITE[k] if rng.random() > 0.4 else GOLD[k]) * 255 * 0.6

    # 弹头画一把剑
    head = project(path_centre(1.0))
    tail = project(path_centre(0.93))
    if head is not None and tail is not None:
        dx, dy = head[0] - tail[0], head[1] - tail[1]
        length = math.hypot(dx, dy) or 1.0
        ux, uy = dx / length, dy / length
        nx, ny = -uy, ux
        tip = (head[0] + ux * 34, head[1] + uy * 34)
        base = (head[0] - ux * 18, head[1] - uy * 18)
        mask = Image.new("L", (W, H), 0)
        ImageDraw.Draw(mask).polygon(
            [tip, (base[0] + nx * 4.2, base[1] + ny * 4.2), (base[0] - nx * 4.2, base[1] - ny * 4.2)],
            fill=255)
        m = np.asarray(mask, dtype=np.float64) / 255.0
        for c, value in enumerate((0.94, 0.95, 0.99)):
            buf[:, :, c] = buf[:, :, c] * (1 - m) + value * 255 * m

    # 柔和色调映射
    x = buf / 255.0
    x = 1.0 - np.exp(-x * 1.15)
    return (np.clip(x, 0, 1) * 255).astype(np.uint8)


def main():
    image = Image.fromarray(render())
    draw = ImageDraw.Draw(image)
    font = None
    for p in (r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"):
        try:
            font = ImageFont.truetype(p, 20)
            break
        except OSError:
            continue
    if font is None:
        font = ImageFont.load_default()

    draw.text((24, 20), "光尾重构稿 v5：核心丝 + 柔光体 + 边缘扰动 + 液态纹理 + 行波 + 头部爆发 + 余烬",
              fill=(255, 226, 150), font=font)

    os.makedirs("preview", exist_ok=True)
    image.save("preview/trail_design_v5.png")
    print("saved preview/trail_design_v5.png", image.size)


if __name__ == "__main__":
    main()
