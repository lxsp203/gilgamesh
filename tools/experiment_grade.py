"""参考调色的门体增益对比：0.35 / 0.45 / 0.60。"""

import importlib.util
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
SPEC = importlib.util.spec_from_file_location("preview_gate", os.path.join(HERE, "preview_gate.py"))
pv = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pv)


def main():
    images = []
    for gain in (0.35, 0.45, 0.60):
        pv.BODY_GAIN = gain
        layer = pv.gate_layer(0.6, seed=0.37, variant=0.6, clock=6.4)
        images.append(Image.fromarray(pv.on_background(pv.composite(layer))).resize((384, 384), Image.LANCZOS))

    sheet = Image.new("RGB", (384 * len(images), 384))
    for index, image in enumerate(images):
        sheet.paste(image, (index * 384, 0))

    out = os.path.join(os.path.dirname(HERE), "preview", "gate_grade_test.png")
    sheet.save(out)
    print("saved", out)


if __name__ == "__main__":
    main()
