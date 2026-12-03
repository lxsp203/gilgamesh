# -*- coding: utf-8 -*-
"""生成「你来画」的标注模板。

用法：
    1. 用任意画图工具打开 preview/sketch_template.png
    2. 按图例颜色画想要的形状（红=手臂、绿=手、金=门、白=武器）
    3. 另存为 preview/sketch.png
    4. 告诉代理「画好了」，它会读像素、换算成坐标

图的坐标系：整张图 = 游戏画面 16:9，左上是 (0%, 0%)，右下是 (100%, 100%)。
"""
import os

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
OUT = os.path.join(ROOT, "preview", "sketch_template.png")
CUR = os.path.join(ROOT, "preview", "fp_arm_layout.png")

W, H = 1600, 900
FONTS = [r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"]


def font(size):
    for p in FONTS:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                break
    return ImageFont.load_default()


def main():
    img = Image.new("RGB", (W, H), (16, 17, 21))
    d = ImageDraw.Draw(img, "RGBA")
    f_big, f_lbl, f_small = font(30), font(20), font(15)

    # 10% 网格
    for i in range(1, 10):
        x = W * i / 10
        y = H * i / 10
        d.line([(x, 0), (x, H)], fill=(46, 48, 56), width=1)
        d.line([(0, y), (W, y)], fill=(46, 48, 56), width=1)
        d.text((x + 4, 6), "%d%%" % (i * 10), font=f_small, fill=(96, 100, 110))
        d.text((6, y + 2), "%d%%" % (i * 10), font=f_small, fill=(96, 100, 110))

    # 中心十字
    d.line([(W // 2, 0), (W // 2, H)], fill=(90, 94, 104), width=2)
    d.line([(0, H // 2), (W, H // 2)], fill=(90, 94, 104), width=2)
    d.text((W // 2 + 8, H // 2 - 24), "画面中心", font=f_small, fill=(140, 144, 154))

    # 参考：当前手的位置（灰点）
    hx, hy = int(W * 0.66), int(H * 0.76)
    d.ellipse([hx - 7, hy - 7, hx + 7, hy + 7], outline=(110, 114, 124), width=2)
    d.text((hx + 14, hy - 8), "当前手 (66%, 76%)", font=f_small, fill=(140, 144, 154))

    # 图例
    d.rectangle([0, 0, W - 1, H - 1], outline=(120, 124, 134), width=2)
    d.text((20, 14), "在图上画：你想让手臂 / 门 / 武器 长什么样", font=f_big, fill=(238, 228, 208))
    legend = [
        ((232, 76, 76), "红色 = 手臂（画一条中心线，或直接画粗条）"),
        ((120, 255, 150), "绿色 = 手（画一个点或圈）"),
        ((255, 206, 96), "金色 = 门（画一个椭圆/圆）"),
        ((240, 240, 240), "白色 = 武器（画一条线表示剑身）"),
    ]
    y = 60
    for colour, text in legend:
        d.rectangle([20, y + 4, 48, y + 20], fill=colour + (255,))
        d.text((58, y), text, font=f_lbl, fill=(206, 200, 186))
        y += 30

    d.text((20, H - 34), "存成 preview/sketch.png，然后告诉代理「画好了」——它会量出坐标、按你画的做。",
           font=f_small, fill=(150, 145, 132))

    img.save(OUT)
    print("写出", OUT, img.size)


if __name__ == "__main__":
    main()
