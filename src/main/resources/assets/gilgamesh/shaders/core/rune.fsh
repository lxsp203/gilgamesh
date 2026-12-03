#version 150

// 地面法阵：锁链扎进地面时的那一圈金色符文。
//
// 画在一片水平方片上，uv 映射到 [-1,1] 的圆盘。参考图里这个图案很干净：
// 两道同心亮环 + 中间一圈放射状刻痕 + 极淡的底光，没有复杂的花纹。
//
// 亮度刻意压在 1 以下：它是地面上的"投影"，不该和门抢注意力。

uniform float Time;
uniform float Intensity;

in vec2 vUv;
in vec4 vTint;
out vec4 fragColor;

void main() {
    vec2 p = vUv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) {
        discard;
    }
    float ang = atan(p.y, p.x);

    // 两道环：外圈细而亮，内圈宽一点、暗一点
    float rim   = exp(-pow((r - 0.930) / 0.020, 2.0));
    float inner = exp(-pow((r - 0.560) / 0.028, 2.0));

    // 放射刻痕：被夹在两道环之间的一圈短辐条
    float spokes = pow(max(0.0, cos(ang * 8.0 + Time * 0.20)), 26.0)
                 * smoothstep(0.52, 0.66, r) * (1.0 - smoothstep(0.84, 0.92, r));

    // 极淡的底光，让法阵"有块面"而不是只有几根线
    float fill = smoothstep(0.98, 0.16, r) * 0.10;

    // 慢呼吸
    float pulse = 0.86 + 0.14 * sin(Time * 2.10);

    float energy = (rim + inner * 0.65 + spokes * 0.80 + fill) * pulse;
    energy *= smoothstep(1.0, 0.96, r);

    const vec3 DEEP = vec3(0.55, 0.22, 0.020);
    const vec3 GOLD = vec3(1.00, 0.60, 0.110);
    const vec3 HOT  = vec3(1.00, 0.88, 0.480);

    vec3 colour = mix(DEEP, GOLD, clamp(energy * 1.6, 0.0, 1.0));
    colour = mix(colour, HOT, clamp(rim * 1.20, 0.0, 1.0));

    float alpha = clamp(energy, 0.0, 1.0) * Intensity * clamp(vTint.a, 0.0, 1.0);
    if (alpha < 0.004) {
        discard;
    }
    fragColor = vec4(colour, alpha);
}
