"""试验：把 tan(r^2)*cos(s) = cos(r^2) 这门铭文放进王财门体的四种处理方式。

同一帧、同一门（age/seed/variant/clock 全部固定），只换铭文的用法：
  1 暗刻      —— 现状：线条把门体压暗，靠反光才看得见
  2 金线      —— 线条自身发光，外加一圈软晕
  3 涟漪扫亮  —— 线常暗，门体的三道扩散涟漪扫过时才亮
  4 同心环    —— 只取 tan(r^2) 那一半，去掉 cos(x+y) 的斜纹

在 CPU 上复算 gate.fsh，与着色器一一对应；只用于比较构图，不是游戏截图。
"""

import importlib.util
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("pg", ROOT / "tools/preview_gate.py")
pg = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pg)

SIZE = 512
OUT = ROOT / "preview" / "inscription_modes.png"

GOLD = pg.GOLD
WHITE = pg.WHITE

INK_K = pg.INK_K
INK_DEPTH = pg.INK_DEPTH

LABELS = [
    ("1  暗刻（现状）", "engrave"),
    ("2  金线常亮", "gold"),
    ("3  扫光点亮", "sweep"),
    ("4  只取同心环", "rings"),
]


def ink_of(f):
    """|f| 折算到屏幕线宽：一个像素内 f 的变化量，等于着色器里的 fwidth。"""
    gy, gx = np.gradient(f)
    w = np.maximum(np.sqrt(gx * gx + gy * gy) * 2.0, 1.0e-9)
    return 1.0 - np.clip(np.abs(f) / w, 0.0, 1.0)


def sweep_light(angle, t, seed):
    """门体那道沿盘面滑动的镜面高光：铭文只在被扫到的一段亮起来。"""
    sweep_angle = t * 0.70 + seed * 6.0
    d = np.abs(np.mod(angle - sweep_angle + np.pi, 2.0 * np.pi) - np.pi)
    return np.exp(-((d / 0.34) ** 2))


def gate_layer(age, seed, variant, clock, mode):
    coords = (np.arange(SIZE) + 0.5) / SIZE * 2.0 - 1.0
    px = np.broadcast_to(coords[None, :], (SIZE, SIZE))
    py = np.broadcast_to(-coords[:, None], (SIZE, SIZE)) * 1.12
    points = np.stack([px, py], axis=-1)

    t = clock + seed * 41.7
    warped = pg.warp_space(points, t)
    angle = np.arctan2(warped[..., 1], warped[..., 0])

    opening = pg.smoothstep(0.0, 0.20, age)
    closing = 1.0 - pg.smoothstep(0.75, 1.0, age)
    alive = max(0.0, opening * closing)
    bloom = 0.30 + 0.70 * opening
    q = np.linalg.norm(warped, axis=-1) / bloom

    color = pg.gate_body(warped, q, angle, t, seed)

    dp = warped / bloom
    energy = pg.energy_field(dp, t)
    glow = np.clip(energy - pg.GLOW_FLOOR, 0.0, 1.0)
    color = color + (np.array([1.0, 0.15, 0.025]) * 400.0)[None, None, :] * glow[..., None]

    # ---- 铭文 ----
    x = warped[..., 0]
    y = warped[..., 1]
    r2 = (x * x + y * y) * INK_K * INK_K
    s = INK_K * (x + y) - t * 0.6

    if mode == "rings":
        ink = ink_of(np.sin(r2))
    else:
        ink = ink_of(np.sin(r2) * np.cos(s) - np.cos(r2) ** 2)

    # 中心与门缘渐隐（与 gate.fsh 一致，只是把窗口收进暗腔，让线有对比度）
    ink = ink * alive * pg.smoothstep(0.08, 0.20, q) * (1.0 - pg.smoothstep(0.74, 0.86, q))

    if mode == "engrave":
        color = color * (1.0 - INK_DEPTH * ink)[..., None]

    elif mode == "gold":
        halo = pg.smoothstep(0.0, 0.55, ink) * ink
        color = color * (1.0 - 0.55 * ink)[..., None]
        color = color + GOLD[None, None, :] * (ink * 1.10)[..., None]
        color = color + GOLD[None, None, :] * (halo * 0.35)[..., None]

    elif mode == "sweep":
        lit = sweep_light(angle, t, seed)
        color = color * (1.0 - 0.45 * ink)[..., None]
        color = color + GOLD[None, None, :] * (ink * (0.10 + 1.80 * lit))[..., None]
        color = color + WHITE[None, None, :] * (ink * ink * lit * 0.55)[..., None]

    elif mode == "rings":
        halo = pg.smoothstep(0.0, 0.55, ink) * ink
        color = color * (1.0 - 0.40 * ink)[..., None]
        color = color + GOLD[None, None, :] * (ink * 1.00)[..., None]
        color = color + GOLD[None, None, :] * (halo * 0.30)[..., None]

    edge = 1.0 - pg.smoothstep(0.92, 1.0, q)
    pulse = 0.80 + 0.20 * np.sin(t * 2.6 + seed * 7.0)
    out_alpha = alive * edge * pulse

    color = color * (1.0 + variant * 0.10)
    return color * out_alpha[..., None]


def label_font(size=18):
    for path in ("C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/msyhbd.ttc", "C:/Windows/Fonts/simhei.ttf"):
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return ImageFont.load_default()


def main():
    font = label_font()
    panels = []
    for text, mode in LABELS:
        layer = gate_layer(0.6, seed=0.37, variant=0.6, clock=6.4, mode=mode)
        pic = Image.fromarray(pg.on_background(pg.composite(layer)))
        d = ImageDraw.Draw(pic)
        d.rectangle([0, 0, 200, 26], fill=(0, 0, 0))
        d.text((6, 3), text, fill=(255, 220, 140), font=font)
        panels.append(np.asarray(pic))

    Image.fromarray(np.concatenate(panels, axis=1)).save(str(OUT))
    print("saved", OUT)


if __name__ == "__main__":
    main()
