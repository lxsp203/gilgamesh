"""空间弯曲强度的四档对比：无 / 轻 / 中 / 重。"""

import importlib.util
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
SPEC = importlib.util.spec_from_file_location("preview_gate", os.path.join(HERE, "preview_gate.py"))
pv = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pv)

VARIANTS = [
    ("none", 0.0, 0.0, 0.0),
    ("light", 0.04, 0.30, 0.10),
    ("medium", 0.07, 0.45, 0.18),
    ("strong", 0.10, 0.60, 0.25),
]


def main():
    images = []
    for name, pull, twist, spin in VARIANTS:
        pv.LENS_PULL = pull
        pv.LENS_TWIST = twist
        pv.LENS_SPIN = spin
        layer = pv.gate_layer(0.6, seed=0.37, variant=0.6, clock=6.4)
        panel = Image.fromarray(pv.on_background(pv.composite(layer))).resize((384, 384), Image.LANCZOS)
        images.append(panel)

    sheet = Image.new("RGB", (768, 768))
    for index, image in enumerate(images):
        sheet.paste(image, ((index % 2) * 384, (index // 2) * 384))

    out = os.path.join(os.path.dirname(HERE), "preview", "gate_warp_test.png")
    sheet.save(out)
    print("saved", out)


if __name__ == "__main__":
    main()
