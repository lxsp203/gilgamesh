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

vec3 gateBody(vec2 p, float q, float angle, float t, float seed) {
    // 金色系。B 通道必须压得很低，否则 gamma 之后会变成奶油白。
    vec3 deep  = vec3(0.055, 0.016, 0.001);
    vec3 amber = vec3(0.950, 0.280, 0.012);
    vec3 gold  = vec3(1.000, 0.460, 0.050);
    vec3 hot   = vec3(1.000, 0.720, 0.260);

    // ---- 径向流动：让纹理沿半径"往外推"，而不只是原地转。
    //      相位里加一个随时间移动的正弦位移，环形纹路就会持续向外流。
    float qs = q + 0.022 * sin(q * 12.0 - t * 2.1);

    // ---- 视差：先用一遍粗噪声估出表面朝向，再把细纹的采样坐标往反方向挪。
    float swirl0 = angle + qs * 1.6 - t * 0.90;
    float fx0 = cos(swirl0) * q * 2.4 + seed * 7.0;
    float fy0 = sin(swirl0) * q * 2.4 + seed * 7.0 + q * 1.6 - t * 0.18;
    float coarse = fbm(vec2(fx0, fy0));
    vec2 gCoarse = vec2(dFdx(coarse), dFdy(coarse)) / max(fwidth(coarse), 1.0e-4);
    vec2 parallax = -gCoarse * 0.38;

    float swirl = angle + qs * 1.6 - t * 0.90;
    float flowX = cos(swirl) * q * 2.4 + seed * 7.0 + parallax.x;
    float flowY = sin(swirl) * q * 2.4 + seed * 7.0 + q * 1.6 - t * 0.18 + parallax.y;
    float liquid = fbm(vec2(flowX, flowY));
    float veins = fbm(vec2(flowX * 2.9 + 3.1, flowY * 2.9 - 1.7));

    // 大尺度的"浪"：波长约 1/3 个盘，沿螺旋方向拉长。转速要够快才看得出在流。
    float warp = 3.5 * fbm(p * 1.6 + seed * 3.0) + 0.8 * fbm(p * 6.0 - t * 0.12);
    float phaseA = angle * 3.0 - qs * 5.0 - t * 1.30 + warp;
    float phaseB = angle * 2.0 + qs * 8.0 + t * 0.90 + 2.2 * fbm(p * 3.1 + 7.0 - t * 0.10);
    float height = sin(phaseA) * 0.75 + sin(phaseB) * 0.30 + liquid * 0.30 + veins * 0.10;

    // 屏幕空间斜率。用 fwidth 归一化，换分辨率不会改变起伏手感。
    vec2 g = vec2(dFdx(height), dFdy(height));
    vec2 slope = g / max(fwidth(height), 1.0e-4);
    slope *= smoothstep(0.06, 0.24, q);
    slope = clamp(slope, -2.5, 2.5);

    // 各向异性：只保留沿螺旋切向的斜率，高光被拉成线而不是点。
    vec2 radialDir = p / max(length(p), 1.0e-4);
    vec2 tangentDir = vec2(-radialDir.y, radialDir.x);
    vec2 flowDir = normalize(tangentDir + radialDir * 0.55);
    float along = dot(slope, flowDir);
    float across = dot(slope, vec2(-flowDir.y, flowDir.x));
    vec2 aniso = flowDir * (along * 2.60) + vec2(-flowDir.y, flowDir.x) * (across * 0.45);

    vec3 dish = normalize(vec3(p * 0.90, 0.90));
    vec3 bump = normalize(vec3(-aniso, 1.0));
    vec3 N = normalize(dish * 0.55 + bump);

    vec3 L = normalize(vec3(-0.45, 0.60, 0.68));
    // 视方向随镜头变化：高光会跟着移动，而不是钉死在纹理上
    vec3 V = normalize(-vViewPos + vec3(1.0e-5));
    vec3 Hv = normalize(L + V);

    float diff = clamp(dot(N, L), 0.0, 1.0);
    float nh = clamp(dot(N, Hv), 0.0, 1.0);
    float crest = smoothstep(-0.35, 0.55, height);
    float spec = pow(nh, 42.0) * (0.35 + 0.95 * crest);
    float wet  = pow(nh, 9.0) * (0.30 + 0.85 * crest);
    float fres = pow(clamp(1.0 - N.z, 0.0, 1.0), 2.0);

    vec3 base = mix(deep, amber, smoothstep(0.05, 1.0, q));
    base *= 0.03 + 1.75 * crest;

    vec3 color = base * (0.06 + 1.55 * diff);
    color += hot * (1.60 * spec + 0.12 * wet);
    color += gold * fres * 0.45;

    // 唇边内侧不再压一道暗槽：那是"刻出来的金属"的读法，
    // 液态金在这一圈应该是被拉起来的亮边（见下方 wallBand 的亮线）。
    float groove = exp(-pow((q - 0.80) / 0.07, 2.0));
    color *= 1.0 - 0.16 * groove;

    // 内圈压低
    color *= mix(0.55, 1.0, smoothstep(0.05, 0.62, q));

    // 沿螺旋的细亮丝
    float filament = 0.5 + 0.5 * sin(phaseA * 2.0 + 1.3);
    filament = pow(filament, 14.0);
    color += hot * filament * 0.85 * smoothstep(0.10, 0.40, q) * (1.0 - smoothstep(0.90, 1.0, q));

    // 两道宽的扩散涟漪：要能看出"往外推"，周期压到 1.6 秒左右
    float phase = fract(t * 0.62 + seed);
    for (int i = 0; i < 2; i++) {
        float k = fract(phase + float(i) * 0.5);
        float radius = mix(0.24, 1.04, k);
        float width = 0.05 + 0.05 * k;
        float band = 1.0 - smoothstep(0.0, width, abs(q - radius));
        color += amber * band * (1.0 - k) * 0.45;
    }

    // ---- 管壁：只留一道内唇亮线（液体被拉起来的亮边），不再压暗
    float wallBand = smoothstep(0.70, 0.78, q) * (1.0 - smoothstep(0.88, 0.94, q));
    color += gold * wallBand * 0.12;
    color += gold * exp(-pow((q - 0.735) / 0.022, 2.0)) * 1.15;

    // 唇边
    float lipNoise = fbm(vec2(angle * 2.2 + t * 0.25, seed * 5.0));
    float lipWidth = 0.016 + 0.014 * lipNoise;
    float lipD = (q - 0.925) / lipWidth;
    color += hot * exp(-lipD * lipD) * (1.15 + 0.70 * lipNoise);
    color += gold * exp(-max(q - 0.92, 0.0) * 12.0) * 0.35;
    color += hot * exp(-q * q * 45.0) * 0.40;
    color += amber * exp(-q * 1.6) * 0.22;

    // 扫光：转快点，游戏里才看得出来在扫
    float sweepAngle = t * 1.60 + seed * 6.0;
    float dAng = abs(mod(angle - sweepAngle + PI, 2.0 * PI) - PI);
    float sAng = dAng / 0.55;
    float sweep = exp(-sAng * sAng)
                * smoothstep(0.15, 0.95, q)
                * (1.0 - smoothstep(0.82, 0.99, q));
    color += gold * sweep * 0.35;

    return color;
}

// ------------------------------------------------------------ 色调映射

// 保留色相的软肩。
//
// 门层先画进 RGBA8 的离屏图：着色器里的亮度轻松超过 1（点阵那层还有 18×），
// 而 8 位目标会**逐通道**硬截断 —— R 先顶到 255、G 再顶到 255，三个通道都变 255，
// 金色就在写进贴图那一刻变成了白团，后面的合成再怎么做都没救。
//
// 这里按"最大通道"整体缩放：三个通道乘同一个系数，比例（色相）不变，
// 峰值 0.75 以下原样通过，之上渐进逼近 1.0，所以写进 8 位永远不会截断。
vec3 shoulder(vec3 c) {
    float peak = max(c.r, max(c.g, c.b));
    if (peak <= 0.75) return c;
    float mapped = 0.75 + 0.25 * (1.0 - exp(-(peak - 0.75) * 4.0));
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
    // 必须在写 8 位离屏图之前压回 0..1，否则逐通道截断会把金色洗成白色
    color = shoulder(color);
    fragColor = vec4(color * coverage, coverage);   // 预乘，配合 one/one_minus_srcalpha

    if (any(isnan(fragColor)) || any(isinf(fragColor))) {
        discard;
    }
}
