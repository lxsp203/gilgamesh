"""把门的着色器沿时间轴跑一遍，输出动图。

GIF 只跑运动本身（固定在全开状态），不跑 8 秒生命周期的淡入淡出，
这样能看清点阵怎么扫、拖影怎么长出来。

径向相位的周期是 1/fract 的 1/0.60 ≈ 1.667 秒，动图跑两轮（约 3.33 秒）再循环。
"""

import importlib.util
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
SPEC = importlib.util.spec_from_file_location("preview_gate", os.path.join(HERE, "preview_gate.py"))
pv = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pv)

CLOCK_ORIGIN = 20.0
SEED = 0.37
LIFE_SECONDS = 8.0
RADIAL_PERIOD = 1.0 / 0.60


def render(age, clock):
    layer = pv.gate_layer(age, seed=SEED, variant=0.6, clock=clock)
    rgb = pv.composite(layer)

    size = rgb.shape[0]
    yy, xx = np.mgrid[0:size, 0:size] / size - 0.5
    vignette = np.clip(1.0 - np.hypot(xx, yy) * 1.6, 0.0, 1.0)
    background = (0.015 + 0.030 * vignette)[..., None] * np.array([0.55, 0.62, 0.80])

    return (np.clip(background + rgb, 0.0, 1.0) * 255).astype(np.uint8)


def main():
    out = os.path.join(os.path.dirname(HERE), "preview")
    os.makedirs(out, exist_ok=True)

    # 1) 运动循环：两轮径向相位
    frames = []
    count = 60
    span = RADIAL_PERIOD * 2.0
    for i in range(count):
        clock = CLOCK_ORIGIN + span * i / count
        image = Image.fromarray(render(0.5, clock)).resize((288, 288), Image.LANCZOS)
        frames.append(image)
    frames[0].save(os.path.join(out, "gate_anim.gif"), save_all=True,
                   append_images=frames[1:], duration=int(span * 1000 / count), loop=0)

    # 2) 生命周期分镜
    ages = [0.04, 0.16, 0.35, 0.55, 0.78, 0.94]
    strip = np.concatenate([render(a, CLOCK_ORIGIN + a * LIFE_SECONDS) for a in ages], axis=1)
    Image.fromarray(strip).save(os.path.join(out, "gate_lifecycle.png"))

    print("saved gate_anim.gif", count, "frames,", round(span, 2), "s")
    print("saved gate_lifecycle.png", strip.shape)


if __name__ == "__main__":
    main()
