# -*- coding: utf-8 -*-
"""把参考图和当前游戏截图放一起，并统计"金色区域"的覆盖/明度/饱和度。"""

from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
REF = Path(r"D:\。a\屏幕截图 2026-11-23 211436.png")
SHOT = ROOT / "run" / "screenshots" / "gate_front.png"
SHOT2 = ROOT / "run" / "screenshots" / "gate_back.png"
OUT = ROOT / "preview" / "ref_vs_ingame.png"


def golden_mask(rgb):
    r = rgb[..., 0].astype(int)
    g = rgb[..., 1].astype(int)
    b = rgb[..., 2].astype(int)
    return (r - b > 45) & (r > 60)


def stats(name, path):
    img = Image.open(path).convert("RGB")
    arr = np.asarray(img)
    mask = golden_mask(arr)
    px = arr[mask]
    if len(px) == 0:
        print(name, "no golden pixels")
        return
    lum = px @ np.array([0.2126, 0.7152, 0.0722])
    sat = px.max(axis=1) - px.min(axis=1)
    hot = (lum > 235).mean() * 100
    dark = (lum < 70).mean() * 100
    print(f"{name}: {img.size[0]}x{img.size[1]}  gold={mask.mean()*100:5.1f}%  "
          f"mean={px.mean(axis=0).round(0)}  sat={sat.mean():5.1f}  "
          f"lum>235={hot:4.1f}%  lum<70={dark:4.1f}%")


def crop(img, box, scale, out):
    pic = img.crop(box)
    pic = pic.resize((pic.width * scale, pic.height * scale), Image.LANCZOS)
    pic.save(out)
    return pic


def main():
    ref = Image.open(REF).convert("RGB")
    front = Image.open(SHOT).convert("RGB")
    back = Image.open(SHOT2).convert("RGB")

    stats("reference", REF)
    stats("gate_front", SHOT)
    stats("gate_back", SHOT2)

    # 参考图里的几个门，放大看结构
    for i, box in enumerate([(560, 40, 900, 380), (1240, 250, 1580, 590), (160, 180, 500, 520)]):
        crop(ref, box, 2, ROOT / "preview" / f"ref_gate_{i + 1}.png")

    # 三栏对比：参考 / 后视 / 前视
    w = 640
    panels = []
    for image, label in ((ref, "REFERENCE"), (back, "INGAME back"), (front, "INGAME front")):
        pic = image.resize((w, int(image.height * w / image.width)), Image.LANCZOS)
        canvas = Image.new("RGB", (w, 400), (18, 18, 18))
        canvas.paste(pic, (0, 28))
        ImageDraw.Draw(canvas).text((8, 8), label, fill=(255, 220, 140))
        panels.append(canvas)
    strip = Image.new("RGB", (w * 3, 400), (18, 18, 18))
    for i, panel in enumerate(panels):
        strip.paste(panel, (i * w, 0))
    strip.save(OUT)
    print("saved", OUT)


if __name__ == "__main__":
    main()
