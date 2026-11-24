#version 150

// 门的合成：HDR 门层 + 三级泛光 → 保色相软肩 → 暗角 → gamma。
//
// 门层是 RGBA16F，亮部可以远超 1：泛光靠这些超出 1 的部分"淌"出来，
// 色调映射也才有东西可压 —— 8 位目标下这两件事都做不了。

uniform sampler2D DiffuseSampler;
uniform sampler2D Bloom0;
uniform sampler2D Bloom1;
uniform sampler2D Bloom2;
uniform float BloomStrength;

in vec2 vUv;
out vec4 fragColor;

vec3 gammaEncode(vec3 x) {
    return pow(max(x, vec3(0.0)), vec3(1.0 / 2.2));
}

// 保色相软肩：只按最大通道整体缩放，三通道比例不变 —— 金色高光不会被洗成白色。
vec3 shoulder(vec3 c) {
    float peak = max(c.r, max(c.g, c.b));
    if (peak <= 0.75) return c;
    float mapped = 0.75 + 0.25 * (1.0 - exp(-(peak - 0.75) * 1.1));
    return c * (mapped / peak);
}

void main() {
    vec2 tex = vUv;
    vec4 src = texture(DiffuseSampler, tex);
    vec3 col = src.rgb;

    // 三级泛光：宽的那几级贡献小一点，避免整片糊成雾
    vec3 bloom = texture(Bloom0, tex).rgb * 0.60
               + texture(Bloom1, tex).rgb * 0.45
               + texture(Bloom2, tex).rgb * 0.35;

    col += bloom * BloomStrength;

    // 软肩在 HDR 上做：暗部不动，高光渐进压到 1.0 以内
    col = shoulder(col);

    float vig = tex.x * tex.y * (1.0 - tex.x) * (1.0 - tex.y) * 16.0;
    vig = sqrt(max(vig, 0.0));
    vig = mix(0.72, 1.0, vig);
    col *= vec3(vig);

    // 泛光也要带一点 alpha，否则门外的辉光没有覆盖率、叠不到世界上去
    float glowAlpha = clamp(dot(bloom, vec3(0.3333)) * BloomStrength * 0.15, 0.0, 0.35);

    // 安全护栏：门层如果是黑的（没画上、纹理没绑上、采样失败），
    // 绝不能让它在 alpha=1 的情况下盖住整个画面 —— 那正是"世界黑屏、HUD 还在"的样子。
    // 只有真的采到颜色（亮度 > 0.004）才允许写覆盖率。
    float pigment = max(src.r, max(src.g, src.b));
    float cover = src.a * smoothstep(0.010, 0.080, pigment);

    fragColor = vec4(gammaEncode(col), max(cover, glowAlpha));

    if (any(isnan(fragColor)) || any(isinf(fragColor))) {
        discard;
    }
}
