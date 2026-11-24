#version 150

// 门的合成：门层（预乘 alpha）→ 螺旋采样辉光 → 软肩 → 暗角 → gamma。
//
// 输出预乘颜色 + 覆盖率，配合 ONE / ONE_MINUS_SRC_ALPHA，
// 门盘能盖住天空，盘外的光晕靠辉光亮度补 alpha。

uniform sampler2D DiffuseSampler;
uniform float Glow;

in vec2 vUv;
out vec4 fragColor;

const float GOLDEN_ANGLE = 2.39996323;

vec3 gammaEncode(vec3 x) {
    return pow(max(x, vec3(0.0)), vec3(1.0 / 2.2));
}

void main() {
    vec2 tex = vUv;
    vec4 src = texture(DiffuseSampler, tex);
    vec3 col = src.rgb;
    vec3 glowAdd = vec3(0.0);

    if (Glow > 0.001) {
        vec2 texel = 1.0 / vec2(textureSize(DiffuseSampler, 0));
        vec3 glow = vec3(0.0);
        float total = 0.0;
        for (int i = 0; i < 16; i++) {
            float fi = float(i);
            float a = fi * GOLDEN_ANGLE;
            float r = 1.0 + fi * 1.6;
            float w = 1.0 - fi / 20.0;
            vec3 sampleColor = texture(DiffuseSampler, tex + vec2(cos(a), sin(a)) * texel * r).rgb;
            float luminance = dot(sampleColor, vec3(0.2126, 0.7152, 0.0722));
            w *= smoothstep(0.30, 0.70, luminance);
            glow += sampleColor * w;
            total += w;
        }
        if (total > 1.0e-4) glowAdd = glow / total * Glow * 0.20;
        col += glowAdd;
    }

    // 软肩：保留色相。门层在 gate.fsh 里已经按峰值压过一次，
    // 这里只兜住泛光叠加后可能超过 1 的部分；同样只乘一个系数，不逐通道压缩，
    // 否则金色高光会被单独抬成奶油白。
    float peak = max(col.r, max(col.g, col.b));
    if (peak > 0.95) {
        float mapped = 0.95 + 0.05 * (1.0 - exp(-(peak - 0.95) * 12.0));
        col *= mapped / peak;
    }

    float vig = tex.x * tex.y * (1.0 - tex.x) * (1.0 - tex.y) * 16.0;
    vig = sqrt(max(vig, 0.0));
    vig = mix(0.72, 1.0, vig);
    col *= vec3(vig);

    float glowAlpha = clamp(dot(glowAdd, vec3(0.33)) * 2.0, 0.0, 1.0);
    fragColor = vec4(gammaEncode(col), max(src.a, glowAlpha));

    if (any(isnan(fragColor)) || any(isinf(fragColor))) {
        discard;
    }
}
