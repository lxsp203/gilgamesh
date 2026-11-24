"""天之锁的物品图标（32x32 像素画）。

16x16 的斜向链条在这么小的分辨率下只能读成一条带子，所以提到 32x32 ——
Minecraft 允许任意分辨率的物品贴图，物品栏里会自动缩放。

造型：三节空心方环沿对角线咬合 + 末端楔形箭头，和实机里的锁链一致。

输出：src/main/resources/assets/gilgamesh/textures/item/enkidu.png
"""

import os

from PIL import Image

S = 32

DEEP = (150, 88, 18, 255)
GOLD = (255, 204, 82, 255)
HI = (255, 244, 196, 255)
EDGE = (96, 54, 8, 255)


def blank():
    return [[(0, 0, 0, 0) for _ in range(S)] for _ in range(S)]


def put(px, x, y, color):
    if 0 <= x < S and 0 <= y < S:
        px[y][x] = color


def ring(px, x, y, w, h, thick=2):
    """空心方环，边缘 2 像素：上/左亮、下/右暗，中间镂空。"""
    for i in range(w):
        for t in range(thick):
            put(px, x + i, y + t, HI if t == 0 else GOLD)                 # 上边
            put(px, x + i, y + h - 1 - t, DEEP if t == 0 else GOLD)       # 下边
    for j in range(h):
        for t in range(thick):
            put(px, x + t, y + j, HI if t == 0 else GOLD)                 # 左边
            put(px, x + w - 1 - t, y + j, DEEP if t == 0 else GOLD)       # 右边


def tri(px, a, b, c, top_color, bottom_color, edge_color):
    """实心三角形：用重心坐标填充，按 y 分上下两色做出立体感。"""
    xs = [a[0], b[0], c[0]]
    ys = [a[1], b[1], c[1]]
    min_x, max_x = min(xs), max(xs)
    min_y, max_y = min(ys), max(ys)

    def sign(p1, p2, p3):
        return (p1[0] - p3[0]) * (p2[1] - p3[1]) - (p2[0] - p3[0]) * (p1[1] - p3[1])

    mid_y = (min_y + max_y) * 0.5
    for y in range(min_y, max_y + 1):
        for x in range(min_x, max_x + 1):
            p = (x + 0.5, y + 0.5)
            d1 = sign(p, a, b)
            d2 = sign(p, b, c)
            d3 = sign(p, c, a)
            has_neg = (d1 < 0) or (d2 < 0) or (d3 < 0)
            has_pos = (d1 > 0) or (d2 > 0) or (d3 > 0)
            if has_neg and has_pos:
                continue
            put(px, x, y, top_color if y < mid_y else bottom_color)
    # 沿底边压一条暗线
    for t in range(0, 101):
        f = t / 100.0
        x = int(round(a[0] + (b[0] - a[0]) * f))
        y = int(round(a[1] + (b[1] - a[1]) * f))
        put(px, x, y, edge_color)


def bar(px, p0, p1, width, color):
    """粗线：沿 p0→p1 画一条 width 像素宽的斜杆。"""
    steps = max(abs(p1[0] - p0[0]), abs(p1[1] - p0[1]))
    for s in range(steps + 1):
        f = s / max(1, steps)
        cx = p0[0] + (p1[0] - p0[0]) * f
        cy = p0[1] + (p1[1] - p0[1]) * f
        for dx in range(width):
            for dy in range(width):
                put(px, int(round(cx)) + dx, int(round(cy)) + dy, color)


def arrow(px):
    """楔形箭头：粗杆 + 实心三角，和链条同向（右上）。"""
    # 杆：从第二节环的右上角接出去
    bar(px, (17, 15), (23, 9), 3, GOLD)
    bar(px, (16, 16), (22, 10), 2, DEEP)

    tri(px, (31, 1), (20, 6), (26, 13), HI, GOLD, DEEP)


def main():
    px = blank()

    # 两节环，交替横/竖，沿对角线互相咬合
    ring(px, 2, 22, 12, 9)     # 横
    ring(px, 11, 13, 9, 12)    # 竖

    arrow(px)

    img = Image.new("RGBA", (S, S))
    for y in range(S):
        for x in range(S):
            img.putpixel((x, y), px[y][x])

    out = "src/main/resources/assets/gilgamesh/textures/item/enkidu.png"
    img.save(out)

    os.makedirs("preview", exist_ok=True)
    scale = 8
    big = img.resize((S * scale, S * scale), Image.NEAREST)
    canvas = Image.new("RGB", (S * scale + 40, S * scale + 40), (26, 24, 22))
    canvas.paste(big, (20, 20), big)
    canvas.save("preview/enkidu_icon.png")
    print("saved", out, "size", S)


if __name__ == "__main__":
    main()
