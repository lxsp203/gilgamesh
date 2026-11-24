# -*- coding: utf-8 -*-
"""生成可平铺（tileable）的「液态金」颜色图 + 法线图。

做法：频域噪声（1/f^p 的随机相位谱 → 逆 FFT），天然可平铺；
再叠一层更细的涡旋，得到"稠密金属液"的起伏。输出：

    assets/gilgamesh/textures/effect/liquid_gold.png
    assets/gilgamesh/textures/effect/liquid_gold_n.png
"""

import numpy as np
from PIL import Image
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "src/main/resources/assets/gilgamesh/textures/effect"
SIZE = 512
SEED = 20261124


def fbm_tileable(size, power=1.55, seed=0):
    rng = np.random.default_rng(seed)
    f = np.fft.fftfreq(size)
    fx, fy = np.meshgrid(f, f)
    r = np.hypot(fx, fy)
    r[0, 0] = 1.0
    amp = 1.0 / (r ** power)
    amp[0, 0] = 0.0
    phase = rng.uniform(0.0, 2.0 * np.pi, (size, size))
    field = np.real(np.fft.ifft2(amp * np.exp(1j * phase)))
    field -= field.min()
    field /= max(field.max(), 1e-9)
    return field


def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def main():
    OUT.mkdir(parents=True, exist_ok=True)

    big = fbm_tileable(SIZE, 1.75, SEED)
    mid = fbm_tileable(SIZE, 1.35, SEED + 1)
    fine = fbm_tileable(SIZE, 1.05, SEED + 2)

    # 高度：大涡打底，中涡做出"稠密金属液"的鼓包，细纹只留一点点
    h = 0.55 * big + 0.32 * mid + 0.13 * fine
    h = (h - h.min()) / (h.max() - h.min())

    # 轻微的旋涡拉伸，让纹路有"被搅动"的方向感
    yy, xx = np.mgrid[0:SIZE, 0:SIZE] / SIZE
    ang = np.arctan2(yy - 0.5, xx - 0.5)
    swirl = 0.035 * np.sin(ang * 3.0 + h * 6.0)
    xs = ((xx + swirl) % 1.0 * SIZE).astype(int) % SIZE
    ys = ((yy - swirl * 0.6) % 1.0 * SIZE).astype(int) % SIZE
    h = h[ys, xs]
    h = (h - h.min()) / (h.max() - h.min())

    # 颜色：深琥珀 → 金 → 近白的高光脊
    deep = np.array([0.085, 0.018, 0.001])
    amber = np.array([0.870, 0.400, 0.020])
    gold = np.array([1.000, 0.760, 0.240])
    hot = np.array([1.000, 0.950, 0.780])

    t1 = smoothstep(0.05, 0.75, h)[..., None]
    t2 = smoothstep(0.70, 0.94, h)[..., None]
    t3 = smoothstep(0.90, 1.00, h)[..., None]

    color = deep + (amber - deep) * t1
    color = color + (gold - color) * t2
    color = color + (hot - color) * t3 * 0.85

    Image.fromarray((np.clip(color, 0, 1) * 255).astype(np.uint8)).save(OUT / "liquid_gold.png")

    # 法线只取低频形体：先把高度降采样再插值回来，去掉细纹，
    # 湿高光才会成"大块浪"而不是一片砂纸。
    small = Image.fromarray((h * 255).astype(np.uint8)).resize((96, 96), Image.BICUBIC)
    hb = np.asarray(small.resize((SIZE, SIZE), Image.BICUBIC), dtype=float) / 255.0
    dx = (np.roll(hb, -1, axis=1) - np.roll(hb, 1, axis=1)) * 0.5
    dy = (np.roll(hb, -1, axis=0) - np.roll(hb, 1, axis=0)) * 0.5
    strength = 26.0
    nz = np.ones_like(h)
    n = np.stack([-dx * strength, -dy * strength, nz], axis=-1)
    n /= np.linalg.norm(n, axis=-1, keepdims=True)
    n = n * 0.5 + 0.5
    Image.fromarray((np.clip(n, 0, 1) * 255).astype(np.uint8)).save(OUT / "liquid_gold_n.png")

    print("saved", OUT / "liquid_gold.png", OUT / "liquid_gold_n.png")
    print("height range", round(float(h.min()), 3), round(float(h.max()), 3))


if __name__ == "__main__":
    main()
