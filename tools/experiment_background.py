"""对比「去掉红色背景」的几种做法，输出 2x2 对比图。

红底其实来自中心光点：半径是普通点的 6 倍，又乘 800，PlotDot 的长拖尾
再被 gamma 一抬，就把整个圆盘铺成红色。

顺序（左上 → 右下）：
  1. 原版
  2. 只把底色归零
  3. 底色归零 + 中心光点收紧（三次方）
  4. 底色归零 + 中心收紧 + 点阵辉光加阈值
"""

import importlib.util
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
SPEC = importlib.util.spec_from_file_location("preview_gate", os.path.join(HERE, "preview_gate.py"))
pv = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pv)

BLACK = np.array([0.0, 0.0, 0.0])


def panel(background, lo, hi, center_power):
    layer = pv.gate_layer(0.6, seed=0.37, variant=0.6, clock=6.4,
                          background=background, lo=lo, hi=hi, center_power=center_power)
    return pv.on_background(pv.composite(layer))


def main():
    variants = [
        ("original", pv.DEFAULT_BACKGROUND, None, None, 1.0),
        ("black", BLACK, None, None, 1.0),
        ("tight center", BLACK, None, None, 3.0),
        ("tight + threshold", BLACK, 0.004, 0.06, 3.0),
    ]
    images = [Image.fromarray(panel(bg, lo, hi, cp)).resize((384, 384), Image.LANCZOS)
              for _, bg, lo, hi, cp in variants]

    sheet = Image.new("RGB", (768, 768))
    for index, image in enumerate(images):
        sheet.paste(image, ((index % 2) * 384, (index // 2) * 384))

    out = os.path.join(os.path.dirname(HERE), "preview", "gate_background_test.png")
    sheet.save(out)
    print("saved", out)


if __name__ == "__main__":
    main()
