"""对照：参考帧（Fate 王财）里的单扇门 vs 我们的 gate.fsh 单扇门 vs 一个"示意改进"。

只做亮度结构、辉光、色彩三件事的近似，不重构门体；用来定位差距，不是最终方案。
"""

import importlib.util
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
REF = ROOT.parent / "屏幕截图 2026-10-24 193717.png"
SPEC = importlib.util.spec_from_file_location("pg", ROOT / "tools/preview_gate.py")
pg = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pg)

SIZE = 512
OUT = ROOT / "preview" / "reference_gap.png"


def box_blur(a, r):
    """可分离盒式模糊，numpy 版；r 为半径（像素）。"""
    if r < 1:
        return a
    k = 2 * r + 1

    p = np.pad(a, ((r, r), (0, 0), (0, 0)), mode="edge")
    c = np.concatenate([np.zeros((1,) + p.shape[1:], p.dtype), np.cumsum(p, axis=0)], axis=0)
    a = (c[k:] - c[:-k]) / k

    p = np.pad(a, ((0, 0), (r, r), (0, 0)), mode="edge")
    c = np.concatenate([np.zeros((p.shape[0], 1, p.shape[2]), p.dtype), np.cumsum(p, axis=1)], axis=1)
    return (c[:, k:] - c[:, :-k]) / k


def improved(now):
    """已经合成的画面上做近似：只让亮部泛光、抬暗部、加门外光晕；不重构门体。"""
    img = np.asarray(now).astype(np.float32) / 255.0
    lum = (img * np.array([0.2126, 0.7152, 0.0722])).sum(-1, keepdims=True)

    core = img * np.clip((lum - 0.25) * 2.5, 0.0, 1.0)
    bloom = box_blur(core, 6) * 0.55 + box_blur(core, 20) * 0.85

    col = img + bloom
    col = col + pg.GOLD[None, None, :] * (np.clip(1.0 - lum, 0.0, 1.0) ** 2 * 0.10)

    coords = (np.arange(SIZE) + 0.5) / SIZE * 2.0 - 1.0
    yy, xx = np.meshgrid(coords, -coords)
    r = np.hypot(xx, yy)
    halo = np.exp(-np.maximum(r - 0.95, 0.0) * 5.0) * 0.30
    col = col + pg.GOLD[None, None, :] * halo[..., None]

    col = 1.0 - np.exp(-np.maximum(col, 0.0) * 1.15)

    lum = (col * np.array([0.2126, 0.7152, 0.0722])).sum(-1, keepdims=True)
    col = lum + (col - lum) * 1.25

    # 6 回补金色：参考亮部的 RGB 大约 (0.93, 0.72, 0.25)，不加这一层会变成奶黄
    col = col * np.array([1.00, 0.93, 0.72])
    return Image.fromarray((np.clip(col, 0.0, 1.0) * 255).astype(np.uint8))


def label(pic, text, font):
    d = ImageDraw.Draw(pic)
    d.rectangle([0, 0, 190, 26], fill=(0, 0, 0))
    d.text((6, 3), text, fill=(255, 220, 140), font=font)
    return pic


def main():
    try:
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 18)
    except OSError:
        font = ImageFont.load_default()

    ref = Image.open(REF).convert("RGB").crop((620, 380, 1060, 820)).resize((SIZE, SIZE), Image.LANCZOS)

    now = Image.open(ROOT / "preview" / "gate_preview.png").convert("RGB").crop((0, 0, SIZE, SIZE))

    panels = [
        label(ref, "参考（特写）", font),
        label(now, "现状 gate.fsh", font),
        label(improved(now), "示意：抬高内腔 + 泛光 + 光晕", font),
    ]
    Image.fromarray(np.concatenate([np.asarray(p) for p in panels], axis=1)).save(str(OUT))
    print("saved", OUT)


if __name__ == "__main__":
    main()
