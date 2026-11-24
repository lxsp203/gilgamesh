# -*- coding: utf-8 -*-
"""把 GateLayout + 第三人称相机复算到屏幕坐标，看 150 扇门到底有几扇在镜头前。

    python tools/analyze_wall.py
"""

import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

LAYERS = (2.50, 4.00, 5.50)
LATERAL = (8.00, 10.40, 12.80)
LAYER_JITTER = 0.22
HEIGHT = 1.55
HALF_SIZE = 0.48
MIN_ABOVE_FEET = 0.20
MIN_SEPARATION = 0.80
CANDIDATES = 12
SEED = 0x9E3779B97F4A7C15
COUNT = 150

MASK48 = (1 << 48) - 1


class LegacyRandom:
    """MC 1.20.1 RandomSource.create(long) -> LegacyRandomSource（48 位 LCG）。"""

    def __init__(self, seed):
        self.seed = (seed ^ 0x5DEECE66D) & MASK48

    def next(self, bits):
        self.seed = (self.seed * 0x5DEECE66D + 0xB) & MASK48
        value = self.seed >> (48 - bits)
        if value >= (1 << 31):
            value -= 1 << 32
        return value

    def next_double(self):
        return ((self.next(26) << 27) + self.next(27)) * 1.1102230246251565e-16


def sample_in_disc(random, radius):
    angle = random.next_double() * math.pi * 2.0
    r = radius * math.sqrt(random.next_double())
    return math.cos(angle) * r, math.sin(angle) * r


def nearest_sq(points, depth, side, up):
    best = float("inf")
    for back, s, u in points:
        d = (back - depth) ** 2 + (s - side) ** 2 + (u - up) ** 2
        best = min(best, d)
    return best


def counts_by_layer(count):
    area = [l * l for l in LATERAL]
    total = sum(area)
    result = [max(1, round(count * a / total)) for a in area[:-1]]
    result.append(max(1, count - sum(result)))
    return result


def relax(points, random, depth, radius):
    best, best_score = None, -1.0
    for _ in range(CANDIDATES * 2):
        x, y = sample_in_disc(random, radius)
        up = max(y, MIN_ABOVE_FEET - HEIGHT)
        score = nearest_sq(points, depth, x, up)
        if score > best_score:
            best_score, best = score, (depth, x, up)
    return best


def generate():
    random = LegacyRandom(SEED)
    points = []
    wanted = counts_by_layer(COUNT)
    for layer, layer_depth in enumerate(LAYERS):
        radius = LATERAL[layer]
        for _ in range(wanted[layer]):
            best, best_score = None, -1.0
            for _ in range(CANDIDATES):
                x, y = sample_in_disc(random, radius)
                depth = layer_depth + (random.next_double() * 2.0 - 1.0) * LAYER_JITTER
                if HEIGHT + y < MIN_ABOVE_FEET:
                    continue
                score = nearest_sq(points, depth, x, y)
                if score > best_score:
                    best_score, best = score, (depth, x, y)
            if best is None:
                x, y = sample_in_disc(random, radius)
                best = (layer_depth, x, max(y, MIN_ABOVE_FEET - HEIGHT))
                best_score = MIN_SEPARATION ** 2
            if best_score < MIN_SEPARATION ** 2:
                best = relax(points, random, layer_depth, radius)
            points.append(best)
    return points, wanted


def back(yaw_deg):
    rad = math.radians(yaw_deg) + math.pi
    return (-math.sin(rad), 0.0, math.cos(rad))


def right(yaw_deg):
    rad = math.radians(yaw_deg) + math.pi
    return (-math.cos(rad), 0.0, -math.sin(rad))


def positions(yaw=0.0, feet=(0.0, 0.0, 0.0)):
    points, _ = generate()
    b, r = back(yaw), right(yaw)
    out = []
    for depth, side, up in points:
        out.append((feet[0] + b[0] * depth + r[0] * side,
                    feet[1] + HEIGHT + up,
                    feet[2] + b[2] * depth + r[2] * side))
    return out


def camera_view(cam_pos, yaw_deg, pitch_deg):
    """返回把世界坐标变到相机空间的函数（相机朝 -Z）。"""
    yaw = math.radians(yaw_deg)
    pitch = math.radians(pitch_deg)
    # MC 前向：yaw 0 -> +Z
    fx = -math.sin(yaw) * math.cos(pitch)
    fy = -math.sin(pitch)
    fz = math.cos(yaw) * math.cos(pitch)
    forward = np.array([fx, fy, fz], dtype=float)
    world_up = np.array([0.0, 1.0, 0.0])
    right_v = np.cross(forward, world_up)
    right_v /= np.linalg.norm(right_v)
    up_v = np.cross(right_v, forward)
    cam = np.array(cam_pos, dtype=float)

    def to_view(p):
        d = np.array(p, dtype=float) - cam
        # 相机空间：x 右，y 上，z 向后（GL 相机看 -Z）
        return np.array([d @ right_v, d @ up_v, -(d @ forward)])

    return to_view


def project(points, cam, yaw, pitch, fov=70.0, aspect=16 / 9, w=854, h=480):
    to_view = camera_view(cam, yaw, pitch)
    f = 1.0 / math.tan(math.radians(fov) / 2.0)
    out = []
    for p in points:
        x, y, z = to_view(p)
        depth = -z
        if depth <= 0.05:
            out.append(None)
            continue
        ndc_x = (x / depth) * f / aspect
        ndc_y = (y / depth) * f
        px = (ndc_x * 0.5 + 0.5) * w
        py = (1.0 - (ndc_y * 0.5 + 0.5)) * h
        radius_px = (HALF_SIZE / depth) * f * (h / 2.0)
        out.append((px, py, radius_px, depth))
    return out


def main():
    points = positions()
    stats = {}
    for layer_name, cam_z in (("3rd-person back (4.0)", -4.0), ("3rd-person front (-4.0)", 4.0),
                              ("first person (0)", 0.0)):
        cam = (0.0, 1.62, cam_z)
        yaw = 0.0 if "front" not in layer_name else 180.0
        proj = project(points, cam, yaw, 0.0)
        in_front = [p for p in proj if p is not None]
        on_screen = [p for p in in_front if 0 <= p[0] < 854 and 0 <= p[1] < 480 and p[2] > 4]
        big = [p for p in on_screen if p[2] > 120]
        stats[layer_name] = (len(in_front), len(on_screen), len(big),
                             min((p[3] for p in in_front), default=-1),
                             max((p[3] for p in in_front), default=-1),
                             max((p[2] for p in on_screen), default=0))

    print(f"{'camera':28s} {'in front':>8s} {'on screen':>9s} {'>120px':>7s} "
          f"{'nearest':>7s} {'farthest':>8s} {'max size':>8s}")
    for name, (a, b, c, dmin, dmax, smax) in stats.items():
        print(f"{name:28s} {a:8d} {b:9d} {c:7d} {dmin:7.2f} {dmax:8.2f} {smax:8.0f}")

    # 画一张"第三人称后视"的示意：每个门一个圆
    for name, cam_z, yaw in (("back", -4.0, 0.0), ("front", 4.0, 180.0)):
        img = Image.new("RGB", (854, 480), (95, 135, 190))
        draw = ImageDraw.Draw(img, "RGBA")
        draw.line([(427, 440), (427, 470)], fill=(20, 20, 20, 255), width=6)
        proj = project(points, (0.0, 1.62, cam_z), yaw, 0.0)
        for item in proj:
            if item is None:
                continue
            px, py, radius, depth = item
            if radius < 1 or not (-50 <= px <= 904 and -50 <= py <= 530):
                continue
            draw.ellipse([px - radius, py - radius, px + radius, py + radius],
                         outline=(255, 200, 90, 255), width=2)
        img.save(str(Path(__file__).resolve().parents[1] / "preview" / f"wall_{name}.png"))
    print("saved preview/wall_back.png, preview/wall_front.png")


if __name__ == "__main__":
    main()
