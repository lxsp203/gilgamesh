"""gate.fsh 的 CPU 复算：金色光门（内腔发光 + 宽唇边 + 泛光）。

不是游戏截图，是着色器逻辑的可视化检查；两边必须逐项对应。
"""

import numpy as np
from PIL import Image

SIZE = 512
AA = 0.004
# 画面里给门留出边距，才看得到泛光溢出去的部分（着色器里 r>1 直接 discard，没有这层缩放）
FRAME = 1.30

PI = np.pi
GOLDEN_ANGLE = 2.39996323

DOTS = 16.0
DOT_RADIUS = 0.026
DISK_RADIUS = 0.80
TRAIL_STEP = 0.10
TRAIL_DECAY = 0.90
TRAIL_SEGMENTS = 4
GLOW_FLOOR = 0.0015


# 空间弯曲：门缘一圈向内吸 + 扭转 + 缓慢自转
LENS_PULL = 0.10
LENS_TWIST = 0.60
LENS_SPIN = 0.25
LENS_CENTER = 0.84
LENS_WIDTH = 0.22


def warp_space(points, t):
    """把门缘的坐标向内拽并扭转，制造空间被拉扯的感觉。"""
    r = np.linalg.norm(points, axis=-1)
    theta = np.arctan2(points[..., 1], points[..., 0])

    weight = np.exp(-((r - LENS_CENTER) / LENS_WIDTH) ** 2)
    warped_r = r * (1.0 - LENS_PULL * weight)
    warped_theta = theta + (LENS_TWIST + LENS_SPIN * t) * weight

    x = np.cos(warped_theta) * warped_r
    y = np.sin(warped_theta) * warped_r
    return np.stack([x, y], axis=-1)


# 门面铭文：tan(r^2)cos(s) = cos(r^2)，两边乘 cos(r^2) 去掉极点。
# 参考图里的门没有铭文，所以只留很浅的一层刻痕，不要抢主体。
INK_K = 5.0
INK_DEPTH = 0.22


def inscription(points, t):
    x = points[..., 0]
    y = points[..., 1]
    r2 = (x * x + y * y) * INK_K * INK_K
    s = INK_K * (x + y) - t * 0.6
    f = np.sin(r2) * np.cos(s) - np.cos(r2) ** 2

    gy, gx = np.gradient(f)
    width = np.maximum(np.sqrt(gx * gx + gy * gy) * 2.0, 1.0e-9)
    return 1.0 - np.clip(np.abs(f) / width, 0.0, 1.0)


# ------------------------------------------------------------------ 噪声

def fract(a):
    return a - np.floor(a)


def hash21(px, py):
    px = fract(px * 123.34)
    py = fract(py * 456.21)
    d = px * (px + 45.32) + py * (py + 45.32)
    return fract((px + d) * (py + d))


def value_noise(px, py):
    ix, iy = np.floor(px), np.floor(py)
    fx, fy = px - ix, py - iy
    fx = fx * fx * (3.0 - 2.0 * fx)
    fy = fy * fy * (3.0 - 2.0 * fy)
    a = hash21(ix, iy)
    b = hash21(ix + 1.0, iy)
    c = hash21(ix, iy + 1.0)
    d = hash21(ix + 1.0, iy + 1.0)
    top = a + (b - a) * fx
    bottom = c + (d - c) * fx
    return top + (bottom - top) * fy


def fbm(px, py):
    px, py = np.broadcast_arrays(np.asarray(px, float), np.asarray(py, float))
    value = np.zeros_like(px)
    amp = 0.5
    for _ in range(3):
        value += amp * value_noise(px, py)
        px = px * 2.03
        py = py * 2.03
        amp *= 0.5
    return value


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def thin_ring(r, radius, width):
    return 1.0 - smoothstep(width, width + AA * 1.5, np.abs(r - radius))


# -------------------------------------------------------------- 点阵与拖尾

def dot_position(i, t):
    phase = 1.0 - np.mod(t * 0.60, 1.0)
    big_i = i + phase
    radius = np.sqrt(big_i / DOTS) * DISK_RADIUS
    theta = GOLDEN_ANGLE * big_i + (t * 0.18) * PI
    return np.array([np.cos(theta), np.sin(theta)]) * radius


def plot_dot(points, center, radius):
    d = np.linalg.norm(points - center, axis=-1)
    g = 1.0 / (np.maximum(0.0, d / radius - 1.0) * 8.0 + 1.0)
    return g * g


def plot_segment(points, a, b, radius):
    ab = b - a
    denominator = max(float(np.dot(ab, ab)), 1.0e-9)
    h = np.clip(((points - a) @ ab) / denominator, 0.0, 1.0)
    closest = a + h[..., None] * ab
    d = np.linalg.norm(points - closest, axis=-1)
    g = 1.0 / (np.maximum(0.0, d / radius - 1.0) * 8.0 + 1.0)
    return g * g


def energy_field(points, t):
    radial_phase = 1.0 - np.mod(t * 0.60, 1.0)
    energy = np.zeros(points.shape[:-1])

    for i in range(16):
        l = np.clip((i + radial_phase) / DOTS, 0.0, 1.0)
        l0 = l
        l = np.clip((1.0 - l) * 8.0, 0.0, 1.0)
        l = l * l * (3.0 - 2.0 * l)
        near_center = max(0.0, 0.4 - l0) / 0.4
        l = l * (1.0 + near_center * near_center * 4.0)

        head = dot_position(i, t)
        energy += plot_dot(points, head, DOT_RADIUS) * l * 0.02

        previous = head
        for k in range(1, TRAIL_SEGMENTS + 1):
            earlier = dot_position(i, t - k * TRAIL_STEP)
            # 0.45 挡回卷瞬移；0.25 挡掉靠近中心、角速度过大扫出来的长弧；
            # 0.15 让最内圈的拖尾不画，避免中心糊成一团。
            if float(np.linalg.norm(earlier - previous)) < 0.25 and float(np.linalg.norm(earlier)) > 0.15:
                energy += plot_segment(points, earlier, previous, DOT_RADIUS) * l * 0.02 * (TRAIL_DECAY ** k)
            previous = earlier

    energy += plot_dot(points, np.array([0.0, 0.0]), DOT_RADIUS * 2.5) * 0.008
    return energy


# -------------------------------------------------------------------- 门体

# 门体：金色系，中心不再挖黑井。B 通道压到很低，否则 gamma 之后会变成奶油白
DEEP = np.array([0.055, 0.016, 0.001])
AMBER = np.array([0.950, 0.280, 0.012])
GOLD = np.array([1.000, 0.460, 0.050])
HOT = np.array([1.000, 0.720, 0.260])


def gate_body(points, q, angle, t, seed):
    # 底盘：从暖金到亮金，整块都是发光的
    color = DEEP[None, None, :] + (AMBER - DEEP)[None, None, :] * smoothstep(0.05, 1.0, q)[..., None]

    # 液金：低频 domain warp，几笔粗流，不要细碎条纹
    swirl = angle + q * 1.6 - t * 0.30
    flow_x = np.cos(swirl) * q * 2.4 + seed * 7.0
    flow_y = np.sin(swirl) * q * 2.4 + seed * 7.0 + q * 1.6 - t * 0.18
    liquid = fbm(flow_x, flow_y)

    color = color * (0.38 + 1.25 * liquid)[..., None]
    color = color + GOLD[None, None, :] * (smoothstep(0.45, 0.90, liquid) * 0.45)[..., None]

    # 第二层更细的流纹：给"笔触"感，避免整块像磨砂灯罩
    veins = fbm(flow_x * 2.9 + 3.1, flow_y * 2.9 - 1.7)
    color = color + GOLD[None, None, :] * (smoothstep(0.52, 0.92, veins) * 0.55)[..., None]
    color = color * (0.85 + 0.30 * veins)[..., None]

    # 两道宽的扩散涟漪（原来三道细的，缩小后全是锯齿）
    phase = fract(t * 0.42 + seed)
    for i in range(2):
        k = fract(phase + i * 0.5)
        radius = 0.24 + (1.04 - 0.24) * k
        width = 0.05 + 0.05 * k
        band = 1.0 - smoothstep(0.0, width, np.abs(q - radius))
        color = color + AMBER[None, None, :] * (band * (1.0 - k) * 0.45)[..., None]

    # 边缘唇边：宽、软、亮度不均匀，像被光烧出来的口
    lip_width = 0.030 + 0.018 * (0.5 + 0.5 * np.sin(angle * 2.0 + t * 0.5 + seed * 9.0))
    lip = np.exp(-(((q - 0.925) / lip_width) ** 2))
    color = color + HOT[None, None, :] * (lip * 1.05)[..., None]

    # 唇边外侧的柔光：让门"溢"出去一点，剩下的交给 bloom
    color = color + GOLD[None, None, :] * (np.exp(-np.maximum(q - 0.92, 0.0) * 12.0) * 0.35)[..., None]

    # 中心白热核
    color = color + HOT[None, None, :] * (np.exp(-(q * q) * 70.0) * 0.90)[..., None]

    # 扫光：一道沿盘面滑动的镜面高光（保留，但更宽更软）
    sweep_angle = t * 0.70 + seed * 6.0
    d_ang = np.abs(np.mod(angle - sweep_angle + PI, 2.0 * PI) - PI)
    sweep = np.exp(-((d_ang / 0.55) ** 2)) * smoothstep(0.15, 0.95, q) * (1.0 - smoothstep(0.82, 0.99, q))
    color = color + GOLD[None, None, :] * (sweep * 0.35)[..., None]

    return color


# -------------------------------------------------------------------- 泛光

def box_blur(a, r):
    """可分离盒式模糊（numpy）。r 为半径像素。"""
    if r < 1:
        return a
    k = 2 * r + 1

    p = np.pad(a, ((r, r), (0, 0), (0, 0)), mode="edge")
    c = np.concatenate([np.zeros((1,) + p.shape[1:], p.dtype), np.cumsum(p, axis=0)], axis=0)
    a = (c[k:] - c[:-k]) / k

    p = np.pad(a, ((0, 0), (r, r), (0, 0)), mode="edge")
    c = np.concatenate([np.zeros((p.shape[0], 1, p.shape[2]), p.dtype), np.cumsum(p, axis=1)], axis=1)
    return (c[:, k:] - c[:, :-k]) / k


def bloom_of(layer):
    """三级模糊，等价于着色器里 1/2、1/4、1/8 降采样的链。"""
    return (box_blur(layer, 4) * 0.40 + box_blur(layer, 12) * 0.30 + box_blur(layer, 36) * 0.35) * 0.75


# -------------------------------------------------------------------- 合成

def gate_layer(age, seed, variant, clock):
    coords = (np.arange(SIZE) + 0.5) / SIZE * 2.0 - 1.0
    px = np.broadcast_to(coords[None, :], (SIZE, SIZE)) * FRAME
    py = np.broadcast_to(-coords[:, None], (SIZE, SIZE)) * 1.12 * FRAME
    points = np.stack([px, py], axis=-1)

    t = clock + seed * 41.7
    warped = warp_space(points, t)
    angle = np.arctan2(warped[..., 1], warped[..., 0])

    opening = smoothstep(0.0, 0.20, age)
    closing = 1.0 - smoothstep(0.75, 1.0, age)
    alive = max(0.0, opening * closing)
    bloom = 0.30 + 0.70 * opening
    q = np.linalg.norm(warped, axis=-1) / bloom

    color = gate_body(warped, q, angle, t, seed)

    dp = warped / bloom
    energy = energy_field(dp, t)
    glow = np.clip(energy - GLOW_FLOOR, 0.0, 1.0)
    color = color + np.array([1.0, 0.72, 0.34])[None, None, :] * 18.0 * glow[..., None]

    # 铭文：很浅的刻痕，只在暗部能看出来
    ink = inscription(warped, t) * smoothstep(0.10, 0.28, q) * (1.0 - smoothstep(0.86, 0.96, q))
    color = color * (1.0 - INK_DEPTH * ink)[..., None]

    edge = 1.0 - smoothstep(0.94, 1.0, q)
    pulse = 0.88 + 0.12 * np.sin(t * 2.6 + seed * 7.0)
    out_alpha = alive * edge * pulse

    color = color * (1.0 + variant * 0.10)
    return color * out_alpha[..., None]


def composite(layer):
    """门层 + 泛光 + 软肩 + 暗角 + gamma。"""
    col = layer + bloom_of(layer) * 0.85

    # 软肩：把 >1 的部分压回来，但保留过曝的白核
    col = 1.0 - np.exp(-np.maximum(col, 0.0) * 1.15)

    uv = (np.arange(SIZE) + 0.5) / SIZE
    tex_x = np.broadcast_to(uv[None, :], (SIZE, SIZE))
    tex_y = np.broadcast_to(uv[:, None], (SIZE, SIZE))

    vig = tex_x * tex_y * (1.0 - tex_x) * (1.0 - tex_y) * 16.0
    vig = np.sqrt(np.maximum(vig, 0.0))
    vig = 0.6 + 0.4 * vig

    col = np.maximum(col * vig[..., None], 0.0)
    return np.power(col, 1.0 / 2.2)


def on_background(rgb):
    yy, xx = np.mgrid[0:SIZE, 0:SIZE] / SIZE - 0.5
    vignette = np.clip(1.0 - np.hypot(xx, yy) * 1.6, 0.0, 1.0)
    background = (0.015 + 0.030 * vignette)[..., None] * np.array([0.55, 0.62, 0.80])
    return (np.clip(background + rgb, 0.0, 1.0) * 255).astype(np.uint8)


def main():
    panels = [on_background(composite(gate_layer(0.6, seed=0.37, variant=0.6, clock=c)))
              for c in (6.0, 6.4, 6.8)]
    strip = np.concatenate(panels, axis=1)
    Image.fromarray(strip).save("preview/gate_preview.png")
    print("saved preview/gate_preview.png", strip.shape)


if __name__ == "__main__":
    main()
