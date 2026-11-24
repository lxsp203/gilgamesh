#version 150

// 王之财宝的门 —— 金色光门。
//
// 和第一版（金属圆盘 + 细环）的区别：
//   1. 内腔不再是黑井：整块门体是自发光的，中心白热、边缘宽唇边；
//   2. 纹理是低频的"液金"（两级 domain-warp fbm），不是细密条纹，缩小后不闪；
//   3. 泛光不在这一层做，交给 gate_bloom 的降采样链；
//   4. 距离雾：门越远越淡，避免远景门比地形还亮。

in vec2 vLocal;
in vec4 vData;
in float vFog;
in vec3 vViewPos;

uniform float Time;
uniform float Intensity;
// 世界亮度 0..1（客户端按玩家所在位置的光照算）：暗处让门更亮，白天收一点。
uniform float Ambient;

out vec4 fragColor;

const float PI = 3.14159265359;

// ---------------------------------------------------------------- 噪声

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * valueNoise(p);
        p *= 2.03;
        a *= 0.5;
    }
    return v;
}

// ---------------------------------------------------------- 点阵与拖尾

const float GOLDEN_ANGLE = 2.39996323;

const float DOTS = 16.0;
const float DOT_RADIUS = 0.026;
const float DISK_RADIUS = 0.80;
const float TRAIL_STEP = 0.10;
const float TRAIL_DECAY = 0.90;
const int TRAIL_SEGMENTS = 4;
const float GLOW_FLOOR = 0.0015;

// 空间弯曲：门缘一圈向内吸 + 扭转 + 缓慢自转
const float LENS_PULL = 0.24;
const float LENS_TWIST = 1.15;
const float LENS_SPIN = 0.25;
const float LENS_CENTER = 0.84;
const float LENS_WIDTH = 0.30;

vec2 warpSpace(vec2 p, float t) {
    float r = length(p);
    float theta = atan(p.y, p.x);
    float d = (r - LENS_CENTER) / LENS_WIDTH;
    float w = exp(-d * d);
    float warpedR = r * (1.0 - LENS_PULL * w);
    float warpedT = theta + (LENS_TWIST + LENS_SPIN * t) * w;
    return vec2(cos(warpedT), sin(warpedT)) * warpedR;
}

// 门面铭文：tan(r²)cos(s) = cos(r²) 的等值线。
// 两边乘 cos(r²) 去掉 tan 的极点，与原来的解集等价但不会出 inf。
// 参考图里的门没有铭文，所以这里只留很浅的一层刻痕。
const float INK_K = 5.0;
const float INK_DEPTH = 0.22;

float inscription(vec2 p, float t) {
    float r2 = dot(p, p) * INK_K * INK_K;
    float s = INK_K * (p.x + p.y) - t * 0.6;
    float f = sin(r2) * cos(s) - cos(r2) * cos(r2);

    float w = max(fwidth(f) * 2.0, 1.0E-4);
    return 1.0 - smoothstep(0.0, w, abs(f));
}

vec2 angleToVec(float a) {
    return vec2(cos(a), sin(a));
}

vec2 sampleDisk(float i, float h0, float h1) {
    float I = i + h1;
    float radius = sqrt(I / DOTS);
    float theta = GOLDEN_ANGLE * I + h0 * PI;
    return angleToVec(theta) * radius * DISK_RADIUS;
}

vec2 dotPosition(float i, float t) {
    return sampleDisk(i, t * 0.18, 1.0 - fract(t * 0.60));
}

float plotDot(vec2 p, vec2 center, float radius) {
    float v = length(p - center);
    float g = 1.0 / (max(0.0, v / radius - 1.0) * 8.0 + 1.0);
    return g * g;
}

float plotSegment(vec2 p, vec2 a, vec2 b, float radius) {
    vec2 ab = b - a;
    float h = clamp(dot(p - a, ab) / max(dot(ab, ab), 1.0E-9), 0.0, 1.0);
    float v = length(p - (a + ab * h));
    float g = 1.0 / (max(0.0, v / radius - 1.0) * 8.0 + 1.0);
    return g * g;
}

// ---------------------------------------------------------------- 门体
//
// 贴图化的液态金：
//   * 颜色来自自己生成的 liquid_gold.png（可平铺），两张不同缩放/流向的采样叠起来；
//   * 法线来自 liquid_gold_n.png，湿高光才有"沿着起伏走"的形状；
//   * 外圈的白热环和中心暖光是手写的，保证"门"的形体还在。
//
// 贴图是自己用 tools/make_liquid_texture.py 生成的（频域噪声做可平铺），无版权问题。

const vec3 LIQ_GOLD = vec3(1.000, 0.560, 0.080);
const vec3 LIQ_HOT  = vec3(1.000, 0.940, 0.720);

uniform sampler2D LiquidSampler;
uniform sampler2D LiquidNormal;

vec3 gateBody(vec2 p, float q, float angle, float t, float seed) {
    vec2 uv1 = p * 0.62 + vec2(t * 0.012, -t * 0.007) + seed * 1.7;
    vec2 uv2 = p * 0.38 - vec2(t * 0.008, -t * 0.005) + seed * 3.1;

    vec3 c1 = texture(LiquidSampler, uv1).rgb;
    vec3 c2 = texture(LiquidSampler, uv2).rgb;
    vec3 liquid = c1 * 0.62 + c2 * 0.38;

    // 两张法线叠起来当表面朝向
    vec3 n1 = texture(LiquidNormal, uv1).rgb * 2.0 - 1.0;
    vec3 n2 = texture(LiquidNormal, uv2).rgb * 2.0 - 1.0;
    vec3 n = normalize(vec3((n1.xy + n2.xy) * 1.15, 1.0));

    vec3 V = normalize(-vViewPos + vec3(1.0e-5));
    vec3 L = normalize(vec3(-0.45, 0.65, 0.62));
    float nh = clamp(dot(n, normalize(L + V)), 0.0, 1.0);
    float fres = pow(1.0 - clamp(dot(n, V), 0.0, 1.0), 3.0);

    vec3 color = liquid;
    color += LIQ_HOT * pow(nh, 70.0) * 2.20;     // 湿高光
    color += LIQ_GOLD * pow(nh, 12.0) * 0.42;    // 金色柔光
    color += LIQ_GOLD * fres * 0.50;             // 边缘反射

    // 门形：外圈白热环 + 中心暖光
    float px = max(fwidth(q), 1.0e-4);
    float rim = exp(-pow((q - 0.885) / max(0.085, px * 3.5), 2.0));
    color += LIQ_HOT * pow(rim, 1.7) * 1.55;
    color += LIQ_GOLD * exp(-q * q * 3.2) * 0.32;

    return color;
}

// 保色相软肩：直绘模式下目标是 8 位主画面，超过 1 的通道会被逐通道截断成白色。
vec3 shoulder(vec3 c) {
    float peak = max(c.r, max(c.g, c.b));
    if (peak <= 0.78) return c;
    float mapped = 0.78 + 0.22 * (1.0 - exp(-(peak - 0.78) * 3.0));
    return c * (mapped / peak);
}

// ---------------------------------------------------------------- main

void main() {
    // 顶点色 g 通道低位存部件 id：0=前盘、1=后盘、2=侧壁；小数部分是原来的 variant。
    float part = floor(vData.y + 0.001);
    float variant = clamp(fract(vData.y + 0.001) * 10.0, 0.0, 1.0);
    float seed = vData.x;
    float age = vData.z;
    float alpha = vData.w;

    // 游戏光照：白天大幅收暗（否则叠加后整片纯白），夜里再放开
    float ambientGain = mix(1.25, 1.00, clamp(Ambient, 0.0, 1.0));

    // 侧壁：不参与盘面图案，按圆柱法线打光，给出门的厚度
    if (part > 1.5) {
        vec2 n2 = normalize(vLocal + vec2(1.0e-5));
        float diff = clamp(dot(n2, normalize(vec2(-0.55, 0.72))), 0.0, 1.0);
        vec3 side = vec3(0.85, 0.42, 0.08) * (0.45 + 0.75 * diff);
        side += vec3(1.00, 0.78, 0.34) * pow(diff, 5.0) * 0.45;

        float a = clamp(alpha * vFog, 0.0, 1.0);
        side *= ambientGain * Intensity * 0.62;
        fragColor = vec4(side * a, a);
        return;
    }

    // 轻微压扁成椭圆
    vec2 p = vec2(vLocal.x, vLocal.y * 1.12);
    float r = length(p);
    if (r > 1.0) discard;

    float t = Time + seed * 41.7;

    vec2 pw = warpSpace(p, t);
    float angle = atan(pw.y, pw.x);

    // 开合：门体与点阵共用的展开系数
    float opening = smoothstep(0.0, 0.20, age);
    float closing = 1.0 - smoothstep(0.75, 1.0, age);
    float alive = max(0.0, opening * closing);
    float bloom = mix(0.30, 1.0, opening);
    float q = length(pw) / bloom;

    vec3 color = gateBody(pw, q, angle, t, seed);

    // 远处 LOD：门变小后细节只会糊成噪点，换成干净的发光环
    float camDistance = length(vViewPos);
    float lod = smoothstep(5.0, 14.0, camDistance);
    if (lod > 0.001) {
        float farD = (q - 0.88) / 0.16;
        float farRing = exp(-farD * farD);
        vec3 farColor = vec3(1.0, 0.66, 0.20) * (0.12 + 0.95 * farRing);
        color = mix(color, farColor, lod * 0.85);
    }

    // 点阵层：跟着 bloom 一起长
    vec2 dp = pw / bloom;
    float radialPhase = 1.0 - fract(t * 0.60);
    float energy = 0.0;

    for (int i = 0; i < 16; i++) {
        float fi = float(i);

        float l = clamp((fi + radialPhase) / DOTS, 0.0, 1.0);
        float l0 = l;
        l = clamp((1.0 - l) * 8.0, 0.0, 1.0);
        l = l * l * (3.0 - 2.0 * l);
        float nearCenter = max(0.0, 0.4 - l0) / 0.4;
        l *= 1.0 + nearCenter * nearCenter * 4.0;

        vec2 head = dotPosition(fi, t);
        energy += plotDot(dp, head, DOT_RADIUS) * l * 0.02;

        vec2 previous = head;
        for (int k = 1; k <= TRAIL_SEGMENTS; k++) {
            vec2 earlier = dotPosition(fi, t - float(k) * TRAIL_STEP);
            if (length(earlier - previous) < 0.25 && length(earlier) > 0.15) {
                energy += plotSegment(dp, earlier, previous, DOT_RADIUS) * l * 0.02 * pow(TRAIL_DECAY, float(k));
            }
            previous = earlier;
        }
    }

    energy += plotDot(dp, vec2(0.0), DOT_RADIUS * 2.5) * 0.008;

    float glow = clamp(energy - GLOW_FLOOR, 0.0, 1.0);
    color += vec3(1.0, 0.72, 0.34) * 18.0 * glow;

    // 铭文：浅刻痕
    float ink = inscription(pw, t) * alive
              * smoothstep(0.10, 0.28, q) * (1.0 - smoothstep(0.86, 0.96, q));
    color *= 1.0 - INK_DEPTH * ink;

    // 边缘柔化与整体能量
    float edge = 1.0 - smoothstep(0.94, 1.0, q);
    float pulse = 0.88 + 0.12 * sin(t * 2.6 + seed * 7.0);

    // 游戏光照：暗处更亮、白天收一点（ambientGain 在 main 开头已经算过）
    // alpha 混合：coverage 决定遮挡，亮度单独算，门才能实心挡在天空前
    float coverage = clamp(alpha * alive * edge * pulse * vFog, 0.0, 1.0);
    color *= ambientGain * Intensity * 0.62;

    // 后盘：压暗，避免和前盘叠出重影
    if (part > 0.5) color *= 0.45;

    color *= 1.0 + variant * 0.10;
    color = shoulder(color);
    // 直接输出 HDR：离屏目标是 RGBA16F，>1 的高光要留给泛光和合成里的软肩
    fragColor = vec4(color * coverage, coverage);   // 预乘，配合 one/one_minus_srcalpha

    if (any(isnan(fragColor)) || any(isinf(fragColor))) {
        discard;
    }
}
