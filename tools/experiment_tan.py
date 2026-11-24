"""试验：tan(x^2+y^2)*cos(x+y) = cos(x^2+y^2) 放大坐标后的等值线。

k 越大，tan 的极点越多地落进盘内，纹样越密。
线宽用 |∇f| 折算到像素，等于着色器里的 fwidth，避免出现虚线。
"""

import importlib.util
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("pg", ROOT / "tools/preview_gate.py")
pg = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pg)

SIZE = 512
OUT = ROOT / "preview" / "tan_gate.png"


def implicit(x, y, k):
    """无极点写法：两边乘 cos(k^2 r^2)，等价于原式（cos != 0 处）。"""
    r2 = (x * x + y * y) * k * k
    return np.sin(r2) * np.cos(k * (x + y)) - np.cos(r2) ** 2


def draw(f, disc, tint=(1.0, 0.86, 0.52)):
    # 屏幕空间线宽：一个像素内 f 的变化量（等于着色器里的 fwidth(f)）
    gy, gx = np.gradient(f)
    width = np.sqrt(gx * gx + gy * gy) * 1.6

    ink = 1.0 - np.clip(np.abs(f) / np.maximum(width, 1.0e-9), 0.0, 1.0)
    ink = ink * disc
    rgb = ink[..., None] * np.array(tint)[None, None, :]
    return np.clip(rgb, 0.0, 1.0)


def main():
    coords = (np.arange(SIZE) + 0.5) / SIZE * 2.0 - 1.0
    x = np.broadcast_to(coords[None, :], (SIZE, SIZE))
    y = np.broadcast_to(-coords[:, None], (SIZE, SIZE)) * 1.12
    disc = (x * x + y * y) <= 1.0

    panels = []
    for k in (3.0, 4.0, 5.0, 7.0):
        rgb = draw(implicit(x, y, k), disc)
        pic = Image.fromarray((rgb * 255).astype(np.uint8))
        d = ImageDraw.Draw(pic)
        d.rectangle([0, 0, 90, 14], fill=(0, 0, 0))
        d.text((4, 2), "k = %.1f" % k, fill=(255, 220, 140))
        panels.append(np.asarray(pic))

    Image.fromarray(np.concatenate(panels, axis=1)).save(str(OUT))
    print("saved", OUT)


if __name__ == "__main__":
    main()
