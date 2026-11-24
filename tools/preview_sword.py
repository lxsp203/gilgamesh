"""原版剑（item/sword）的部件分解图。

按 Minecraft 物品模型的空间约定绘制：
  +Y = 向上（剑尖方向）
  +Z = 出屏幕（贴图正面朝向观察者）
  +X = 向右

输出：preview/sword_parts.png
"""

import os

from PIL import Image, ImageDraw, ImageFont

W, H = 760, 920
BG = (18, 16, 13)
GOLD = (255, 200, 90)
SILVER = (198, 203, 212)
SILVER_DARK = (150, 156, 168)
GUARD = (176, 140, 70)
GRIP = (92, 62, 38)
TEXT = (232, 226, 214)


def font(size):
    for path in (r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"):
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return ImageFont.load_default()


def draw_sword(d):
    cx = W // 2
    # 剑身：从剑尖往下略放宽，底部接护手
    tip_y = 120
    blade_bottom = 560
    half = 26
    blade = [
        (cx, tip_y),
        (cx + half, tip_y + 70),
        (cx + half, blade_bottom),
        (cx - half, blade_bottom),
        (cx - half, tip_y + 70),
    ]
    d.polygon(blade, fill=SILVER, outline=SILVER_DARK)
    # 中脊
    d.line([(cx, tip_y + 24), (cx, blade_bottom - 6)], fill=SILVER_DARK, width=3)

    # 护手
    d.rounded_rectangle([cx - 96, blade_bottom, cx + 96, blade_bottom + 34], radius=8,
                        fill=GUARD, outline=(120, 92, 44))

    # 剑柄
    d.rounded_rectangle([cx - 20, blade_bottom + 34, cx + 20, blade_bottom + 190], radius=8,
                        fill=GRIP, outline=(62, 42, 26))
    for i in range(4):
        y = blade_bottom + 58 + i * 34
        d.line([(cx - 20, y), (cx + 20, y)], fill=(70, 46, 28), width=3)

    # 剑首
    d.ellipse([cx - 30, blade_bottom + 190, cx + 30, blade_bottom + 246], fill=GUARD,
              outline=(120, 92, 44))

    return {
        1: (cx, tip_y + 26),                    # 剑尖
        2: (cx + 18, tip_y + 250),              # 剑身
        3: (cx + 78, blade_bottom + 17),        # 护手
        4: (cx + 12, blade_bottom + 120),       # 剑柄
        5: (cx, blade_bottom + 218),            # 剑首
    }


LABELS = {
    1: ("① 剑尖", "tip —— 模型空间的 +Y 端"),
    2: ("② 剑身", "blade —— 刃面法线是 +Z"),
    3: ("③ 护手", "crossguard"),
    4: ("④ 剑柄", "grip"),
    5: ("⑤ 剑首", "pommel —— -Y 端"),
}


def main():
    image = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(image)
    anchors = draw_sword(d)

    title_font = font(26)
    label_font = font(20)
    small_font = font(16)

    d.text((28, 24), "原版剑（item/sword）部件分解", fill=GOLD, font=title_font)

    # 左右交替放置标注
    for number, (anchor_x, anchor_y) in anchors.items():
        left_side = number in (2, 4)
        text_x = 40 if left_side else 520
        text_y = anchor_y - 34
        line_end_x = text_x + 250 if left_side else text_x - 10
        d.line([(anchor_x, anchor_y), (line_end_x, anchor_y)], fill=(120, 104, 78), width=2)
        d.ellipse([anchor_x - 5, anchor_y - 5, anchor_x + 5, anchor_y + 5], fill=GOLD)

        name, note = LABELS[number]
        d.text((text_x, text_y), name, fill=TEXT, font=label_font)
        d.text((text_x, text_y + 26), note, fill=(150, 142, 128), font=small_font)

    # 坐标轴说明
    axis_x = 60
    axis_y = H - 96
    d.line([(axis_x, axis_y), (axis_x, axis_y - 70)], fill=(110, 200, 140), width=3)
    d.text((axis_x + 8, axis_y - 74), "+Y（剑尖方向）", fill=(110, 200, 140), font=small_font)
    d.line([(axis_x, axis_y), (axis_x + 70, axis_y)], fill=(110, 160, 240), width=3)
    d.text((axis_x + 74, axis_y - 10), "+X", fill=(110, 160, 240), font=small_font)
    d.ellipse([axis_x - 6, axis_y - 6, axis_x + 6, axis_y + 6], fill=(230, 230, 230))
    d.text((axis_x + 74, axis_y + 12), "+Z 指向观察者（贴图正面）", fill=(150, 142, 128), font=small_font)

    os.makedirs("preview", exist_ok=True)
    image.save("preview/sword_parts.png")
    print("saved preview/sword_parts.png", image.size)


if __name__ == "__main__":
    main()
