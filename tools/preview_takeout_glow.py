# -*- coding: utf-8 -*-
"""取物金光预览：用 moderngl 直接跑 assets 下的 takeout_glow.vsh / .fsh。

和 preview_portal.py 一样，喂进去的就是游戏里那两份原文件，
所以这里调出来的观感就是游戏里会看到的（只差一点色调映射）。

    python tools/preview_takeout_glow.py

产物：preview/takeout_glow.png  —— 四个阶段（冒头 / 升到一半 / 全出来 / 收光）
叠在真实的取物截图上。
"""

from __future__ import annotations

import os
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
CORE = os.path.join(ROOT, "src", "main", "resources", "assets", "gilgamesh", "shaders", "core")
SHOT = os.path.join(ROOT, "run", "screenshots", "takeout_drag.png")
OUT = os.path.join(ROOT, "preview", "takeout_glow.png")

# 截图里剑心的像素位置（takeout_drag.png, 854x480）
SWORD_PX = (582.0, 292.0)
SHOT_W, SHOT_H = 854.0, 480.0
FOV = 62.0          # 用户的实际 fov（由门在画面上的大小反推）
ASPECT = SHOT_W / SHOT_H
DIST = 1.19         # 剑到眼睛的距离（格）
HALF_BASE = 0.16    # 和 TakeOutGlow.BASE_HALF 一致
HALF_PER_SCALE = 0.48
GAIN = 0.85         # 和 TakeOutGlow.GAIN 一致
SWORD_SCALE_MIN, SWORD_SCALE = 0.16, 0.55


def quad_ndc(px, py, half_world):
    """把「世界半边长 + 屏幕像素中心」换算成 NDC 四点（左下/左上/右上/右下）。"""
    tan_half = np.tan(np.radians(FOV) * 0.5)
    ndc_x = (half_world / DIST) / (tan_half * ASPECT)
    ndc_y = (half_world / DIST) / tan_half
    cx = 2.0 * px / SHOT_W - 1.0
    cy = 1.0 - 2.0 * py / SHOT_H
    return [(cx - ndc_x, cy - ndc_y), (cx - ndc_x, cy + ndc_y),
            (cx + ndc_x, cy + ndc_y), (cx + ndc_x, cy - ndc_y)]


UVS = [(0.0, 1.0), (0.0, 0.0), (1.0, 0.0), (1.0, 1.0)]


def render_glow(ctx, mgl, cfg):
    """cfg = (reveal, intensity, half_world, centre_px)。返回 (H,W,4) float32 RGBA。"""
    reveal, intensity, half_world, centre_px = cfg

    prog = ctx.program(
        vertex_shader=open(os.path.join(CORE, "takeout_glow.vsh"), encoding="utf-8").read(),
        fragment_shader=open(os.path.join(CORE, "takeout_glow.fsh"), encoding="utf-8").read(),
    )

    corners = quad_ndc(centre_px[0], centre_px[1], half_world)
    data = np.zeros((4, 3 + 2 + 4), dtype="f4")
    for i, ((x, y), (u, v)) in enumerate(zip(corners, UVS)):
        data[i] = (x, y, 0.0, u, v, 1.0, 1.0, 1.0, 1.0)

    # 用 TRIANGLES 画，两个三角形（左下,右下,右上 / 左下,右上,左上）
    order = [0, 3, 2, 0, 2, 1]
    data = np.ascontiguousarray(data[order])

    vbo = ctx.buffer(data.tobytes())
    vao = ctx.vertex_array(prog, [(vbo, "3f 2f 4f", "Position", "UV0", "Color")])

    identity = np.eye(4, dtype="f4")
    prog["ViewProjection"].write(np.ascontiguousarray(identity.T).tobytes())
    prog["Time"].value = 3.7
    prog["Reveal"].value = float(reveal)
    prog["Intensity"].value = float(intensity) * GAIN

    tex = ctx.texture((int(SHOT_W), int(SHOT_H)), 4, dtype="f2")
    fbo = ctx.framebuffer(color_attachments=[tex])
    fbo.use()
    fbo.clear(0.0, 0.0, 0.0, 0.0)
    ctx.enable(mgl.BLEND)
    ctx.blend_func = mgl.SRC_ALPHA, mgl.ONE     # 和 Java 侧一致：SRC_ALPHA, ONE
    ctx.disable(mgl.DEPTH_TEST)
    ctx.disable(mgl.CULL_FACE)
    vao.render(mgl.TRIANGLES, vertices=6)

    raw = fbo.read(components=4, dtype="f2")
    layer = np.frombuffer(raw, dtype="float16").reshape(int(SHOT_H), int(SHOT_W), 4).astype(np.float32)
    layer = np.flipud(layer)

    vbo.release()
    vao.release()
    fbo.release()
    tex.release()
    prog.release()
    return layer


def main() -> int:
    import moderngl
    from PIL import Image, ImageDraw, ImageFont

    ctx = moderngl.create_standalone_context(require=330)

    panels = []
    # 两种底色：夜里（深）和白天（亮天空），看金光在两种环境下各自成什么样
    backdrops = {
        "夜空": np.array([0.03, 0.04, 0.09], dtype=np.float32),
        "白天天空": np.array([0.56, 0.71, 1.00], dtype=np.float32),
    }
    stages = [
        ("升到一半 (reveal .55 / I .80)", 0.55, 0.80, 0.35),
        ("全出来 (reveal 1 / I .92)", 1.00, 0.92, SWORD_SCALE),
    ]

    for name, colour in backdrops.items():
        for label, reveal, intensity, scale in stages:
            half_world = HALF_BASE + HALF_PER_SCALE * scale
            layer = render_glow(ctx, moderngl, (reveal, intensity, half_world, SWORD_PX))
            base = np.ones((int(SHOT_H), int(SHOT_W), 3), dtype=np.float32) * colour
            # 加色混合已经在 FBO 里乘过 alpha 了（SRC_ALPHA, ONE），这里只做相加
            lit = base + layer[..., :3]
            panels.append((f"{name} · {label}", np.clip(lit, 0.0, 1.0)))

    try:
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 20)
    except Exception:
        font = ImageFont.load_default()

    W, H = int(SHOT_W), int(SHOT_H)
    sheet = Image.new("RGB", (W * 2, H * 2), (8, 6, 4))
    draw = ImageDraw.Draw(sheet)
    for i, (label, img) in enumerate(panels):
        x = (i % 2) * W
        y = (i // 2) * H
        sheet.paste(Image.fromarray((img * 255).astype(np.uint8)), (x, y))
        draw.rectangle([x, y, x + 380, y + 28], fill=(0, 0, 0))
        draw.text((x + 8, y + 3), label, fill=(255, 214, 130), font=font)
    sheet.save(OUT)
    print("saved", OUT)
    ctx.release()
    return 0


if __name__ == "__main__":
    sys.exit(main())
