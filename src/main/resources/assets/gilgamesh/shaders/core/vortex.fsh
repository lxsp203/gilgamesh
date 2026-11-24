#version 150

// 锁链交汇点：发光的金色圆 + 空间扭曲。
//
// 画在一条面向镜头的方片上，uv 映射到 [-1,1] 的圆盘：
//   - 空间扭曲：把极坐标的角度按 1/r 扭转、半径做正弦挤压，再叠 fbm 噪声，
//     得到「被拉扯/吸入」的观感（没有采样场景，所以用程序化扭曲代替折射）；
//   - 金色圆：环形亮带 + 中心辉光；
//   - 边缘严格收敛到 0，不会出现方框。

uniform float Time;
uniform float Intensity;

in vec2 vUv;
in vec4 vTint;
out vec4 fragColor;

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

void main() {
    vec2 p = vUv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) {
        discard;
    }

    float ang = atan(p.y, p.x);

    // ---- 空间扭曲：半径做正弦挤压，角度按 1/r 扭转
    float squeeze = sin(ang * 6.0 + Time * 1.8) * 0.06 * (1.0 - r);
    float twisted = ang + (0.55 / max(r, 0.18)) + Time * 0.8;
    float warp = fbm(vec2(cos(twisted), sin(twisted)) * 2.6 + Time * 0.25);

    // 被扭曲后的半径：向外拉伸的细丝
    float rr = r + squeeze + (warp - 0.5) * 0.18 * (1.0 - r);

    // ---- 金色圆：主环 + 内核
    float ring = exp(-pow((rr - 0.62) / 0.11, 2.0));
    float halo = exp(-pow((rr - 0.62) / 0.30, 2.0)) * 0.35;
    float core = exp(-pow(rr / 0.18, 2.0)) * 0.55;

    // ---- 透镜环：一圈很细很亮的边界，强化“空间被打穿”的边缘
    float lens = exp(-pow((r - 0.88) / 0.028, 2.0)) * 0.9;

    // ---- 呼吸：整体亮度做一次慢脉冲，看起来像还在持续运作
    float pulse = 0.85 + 0.15 * sin(Time * 3.4);

    // ---- 径向拉丝：空间被吸进去的感觉
    float streak = pow(max(0.0, cos(twisted * 3.0 + warp * 4.0)), 12.0);
    streak *= smoothstep(0.95, 0.30, rr) * 0.5;

    float energy = (ring + halo + core + streak + lens) * pulse;
    energy *= smoothstep(1.0, 0.92, r);   // 边缘收敛到 0

    vec3 deep = vec3(0.85, 0.42, 0.06);
    vec3 gold = vec3(1.00, 0.80, 0.32);
    vec3 hot = vec3(1.00, 0.97, 0.86);
    vec3 colour = mix(deep, gold, clamp(energy * 1.4, 0.0, 1.0));
    colour = mix(colour, hot, clamp(core * 1.6 + ring * 0.4, 0.0, 1.0));

    float alpha = clamp(energy, 0.0, 1.0) * Intensity;
    if (alpha < 0.004) {
        discard;
    }

    fragColor = vec4(colour, alpha);
}
