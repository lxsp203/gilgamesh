#version 150

// 天之锁：一节一节的立体链环（几何在 ChainClient 里生成）。
//
// 着色只做三件事：
//   1. 圆柱高光 —— vUv.x 是截面角，正对镜头的部分最亮；
//   2. 琥珀金渐变 —— 暗琥珀 → 金 → 暖金高光；
//   3. 沿链身的扫光，让锁链看起来在流动。
//
// **配色必须和门同一套。** 门那边（portal.fsh，直绘路径下直接当显示值用）是：
//   主体 #D9760B ≈ (0.85, 0.46, 0.045)，亮部 #FACC1A ≈ (0.98, 0.80, 0.10)。
// 原来这里的高光是 (1.00, 0.985, 0.86) —— 几乎纯白，一进画面就和金色的门脱节，
// 像一根发白的铁链。现在高光压成暖金，不再出现白色。

uniform float Time;
uniform float Intensity;

in vec2 vUv;
in vec4 vTint;
out vec4 fragColor;

const vec3 DEEP = vec3(0.620, 0.260, 0.018);
const vec3 GOLD = vec3(0.930, 0.640, 0.085);
const vec3 HOT  = vec3(1.000, 0.830, 0.290);

void main() {
    float across = vUv.x * 2.0 - 1.0;
    float sheen = sqrt(max(0.0, 1.0 - across * across));

    vec3 colour = mix(DEEP, GOLD, sheen);
    colour = mix(colour, HOT, pow(sheen, 6.0) * 0.70);

    // 沿链身流动的扫光
    float sweep = sin(vUv.y * 26.0 - Time * 6.0) * 0.5 + 0.5;
    colour = mix(colour, HOT, smoothstep(0.80, 1.0, sweep) * 0.40);

    // 原来这里还有一段"尖刺提亮"（smoothstep(0.93,1.0,vUv.y)），是给链头那枚尖刺用的。
    // 尖刺已经去掉；而链环的 uv.y 是"绕环一周"的参数，留着会在每一环的收口处
    // 点亮一小段，看起来像每节链子上有个亮点 —— 所以整段删掉。

    float alpha = (0.32 + 0.68 * sheen) * clamp(vTint.a, 0.0, 1.0) * Intensity;
    if (alpha < 0.02) {
        discard;
    }
    fragColor = vec4(colour, alpha);
}
