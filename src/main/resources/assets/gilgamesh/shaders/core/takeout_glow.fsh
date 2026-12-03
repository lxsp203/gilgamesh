#version 150

// 「取出宝具」这一瞬，剑身上带的一层金光。
//
// 画在一块正对镜头、朝向和剑轴一致的方片上，uv 映射到 [-1,1]：
//   - 核心光晕 halo：以剑心为中心的高斯团，负责"亮起来"；
//   - 光柱 column：沿剑轴拉长的窄高斯，长度跟着 Reveal 一起长 —— 剑拔出来多少，光就跟到哪；
//   - 金粉 motes：网格哈希出来的小光点，缓慢上浮并闪烁，给光加一点颗粒感；
//   - 边缘强制收敛到 0，所以方片的四边永远不会露出来。
//
// 加色混合（SRC_ALPHA, ONE），所以 alpha 就是"这点光往画面上加多少"。

uniform float Time;
uniform float Intensity;
/** 0..1：剑已经升出来多少。0 = 刚冒头（光柱很短），1 = 完全出来。 */
uniform float Reveal;

in vec2 vUv;
in vec4 vTint;
out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec2 p = vUv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) {
        discard;
    }

    // ---- 呼吸：整体亮度轻微起伏，光才不像一张贴图
    float pulse = 0.88 + 0.12 * sin(Time * 5.2);

    // ---- 核心光晕：紧凑的一团暖光，贴着剑身，不能糊成一个大白斑
    float halo = exp(-r * r * 5.5);

    // ---- 光柱：x 很窄的一条亮线，长度随 Reveal 从短变长
    float halfH = mix(0.30, 0.95, clamp(Reveal, 0.0, 1.0));
    float column = exp(-p.x * p.x * 70.0) * smoothstep(halfH, halfH * 0.20, abs(p.y));
    // 剑刃正中那道更细的芯：只在剑身范围内亮
    float core = exp(-p.x * p.x * 260.0) * smoothstep(halfH * 0.90, halfH * 0.05, abs(p.y));

    // ---- 金粉：每格一个点，随时间往上飘、各自闪烁
    vec2 g = vec2(p.x * 8.0, p.y * 6.0 - Time * 1.15);
    vec2 id = floor(g);
    vec2 f = fract(g) - 0.5;
    float h = hash21(id);
    vec2 off = (vec2(fract(h * 13.7), fract(h * 7.3)) - 0.5) * 0.62;
    float spot = smoothstep(0.14, 0.0, length(f - off));
    float twinkle = 0.5 + 0.5 * sin(Time * 7.0 + h * 40.0);
    float motes = spot * twinkle * step(0.62, h) * smoothstep(0.92, 0.20, r);

    // ---- 合成能量，边缘收敛
    float energy = halo * 0.34 + column * 0.36 + core * 0.50 + motes * 0.26;
    energy *= smoothstep(1.0, 0.60, r);
    energy *= pulse;

    // ---- 配色：暗金 → 金 → 亮金（白只留一点点，别把"金光"洗成白光）
    vec3 deep = vec3(0.82, 0.40, 0.06);
    vec3 gold = vec3(1.00, 0.78, 0.28);
    vec3 hot = vec3(1.00, 0.90, 0.62);
    vec3 colour = mix(deep, gold, clamp(energy * 2.4, 0.0, 1.0));
    colour = mix(colour, hot, clamp(halo * 0.25 + core * 0.35, 0.0, 1.0));

    // vTint.a 留作外部的额外衰减（现在恒为 1）；同时保证 Color 属性不被驱动优化掉，
    // 顶点格式 POSITION_TEX_COLOR 里的 Color 才总能绑上。
    float alpha = clamp(energy, 0.0, 1.0) * Intensity * vTint.a;
    if (alpha < 0.004) {
        discard;
    }

    fragColor = vec4(colour, alpha);
}
