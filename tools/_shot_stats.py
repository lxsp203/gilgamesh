# -*- coding: utf-8 -*-
"""量一下游戏截图里门体像素的实际颜色，判断是"压过了"还是"根本没压"。"""

import numpy as np
from PIL import Image
from pathlib import Path

RUN = Path(__file__).resolve().parents[1] / "run" / "screenshots"


def report(name, box=None):
    img = Image.open(RUN / name).convert("RGB")
    if box:
        img = img.crop(box)
    px = np.asarray(img, dtype=int).reshape(-1, 3)
    # 只统计"暖色"像素：R 明显大于 B
    warm = px[(px[:, 0] - px[:, 2]) > 25]
    if len(warm) == 0:
        print(name, "no warm pixels")
        return
    lum = warm @ np.array([0.2126, 0.7152, 0.0722])
    bright = warm[lum > 140]
    print(f"{name}: warm={len(warm)} bright={len(bright)}")
    for label, sample in (("all warm", warm), ("bright", bright)):
        if len(sample) == 0:
            continue
        mean = sample.mean(axis=0)
        p99 = np.percentile(sample, 99, axis=0)
        sat = sample.max(axis=1) - sample.min(axis=1)
        whiteish = ((sample.min(axis=1) > 200)).mean() * 100
        print(f"  {label:9s} mean={mean.round(0)} p99={p99.round(0)} "
              f"mean_sat={sat.mean():.0f} near_white={whiteish:.1f}%")


report("gate_front.png")
report("gate_back.png")
