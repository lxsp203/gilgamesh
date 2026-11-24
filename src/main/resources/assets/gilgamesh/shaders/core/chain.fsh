#version 150

// 天之锁：金色方环锁链 + 楔形箭头。
//
// 链节形态（方案 B4）：
//   每节占沿程一小段；正对镜头的节画成「圆角方框」，侧过来的节压成细竖条。
//   两者交替，方框的上下边与竖条平行穿过，形成环环相扣的咬合感。
//   方框距离场用「切比雪夫距离（方）」和「欧氏距离（圆）」按 0.45 混合，
//   得到带圆角的方环。
//
// uv.y = 0 在门那一端，1 是链头；uv.x 绕管一圈。

uniform float Time;
uniform float Intensity;

in vec2 vUv;
in vec4 vTint;
out vec4 fragColor;

const float LINKS = 14.0;      // 沿程多少节
const float ROUNDNESS = 0.45;  // 0 = 纯直角方环，1 = 完全椭圆

void main() {
    float along = clamp(vUv.y, 0.0, 1.0);
    float u = vUv.x * 2.0 - 1.0;

    // ---- 链头：楔形箭头，实心金
    if (along > 0.94) {
        float edge = smoothstep(1.0, 0.94, along);
        vec3 tip = vec3(1.00, 0.92, 0.62);
        fragColor = vec4(tip, 0.92 * edge * Intensity);
        return;
    }

    // ---- 链节
    float n = along * LINKS + Time * 0.25;   // 缓慢流动，像被拖动
    float cell = fract(n);
    float idx = floor(n);
    bool face = mod(idx, 2.0) < 0.5;

    float py = cell * 2.0 - 1.0;
    // ry 的除数放大到 1.18：环在纵向上一直顶到格子边界，
    // 相邻两节因此紧贴在一起，不会出现空隙。
    float rx = face ? u / 0.92 : u / 0.22;
    float ry = face ? py / 1.18 : py / 1.18;

    float box = max(abs(rx), abs(ry));                 // 方框距离场
    float circle = length(vec2(rx, ry));               // 圆形距离场
    float d = mix(box, circle, ROUNDNESS);             // 圆角方框

    float outer = 1.0 - smoothstep(0.74, 0.90, d);
    float inner = 1.0 - smoothstep(0.42, 0.60, d);
    float ring = outer * (1.0 - inner);

    // ---- 金色金属着色：越靠环的外缘越亮
    float sheen = 0.42 + 0.58 * clamp(1.0 - abs(u), 0.0, 1.0);
    vec3 deep = vec3(0.72, 0.42, 0.08);
    vec3 gold = vec3(1.00, 0.80, 0.32);
    vec3 highlight = vec3(1.00, 0.95, 0.72);
    vec3 colour = mix(deep, gold, clamp(sheen * 1.5, 0.0, 1.0));
    colour = mix(colour, highlight, pow(clamp(sheen - 0.55, 0.0, 1.0) / 0.45, 2.0));

    // ---- 沿链身流动的镜面反光：一道亮光从门那头扫到箭头
    float glintPhase = sin(along * 22.0 - Time * 5.0) * 0.5 + 0.5;
    float glint = smoothstep(0.72, 1.0, glintPhase) * ring;
    colour = mix(colour, highlight, glint * 0.85);

    float alpha = ring * sheen * smoothstep(0.0, 0.05, along) * smoothstep(0.94, 0.86, along);
    alpha *= Intensity;
    if (alpha < 0.02) {
        discard;
    }

    fragColor = vec4(colour, alpha);
}
