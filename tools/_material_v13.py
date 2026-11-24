# -*- coding: utf-8 -*-
"""gate.fsh 材质 v13（贴图化）：用自己生成的「液态金」颜色图 + 法线图。

程序化的环再调也就是几个 exp()，永远做不出参考图那种"美术资源"的湿亮与细节。
这里换成：两张不同缩放/流向的采样叠成液体，法线图给湿高光，外圈再补白热环。
"""

from pathlib import Path

FILE = Path(__file__).resolve().parents[1] / "src/main/resources/assets/gilgamesh/shaders/core/gate.fsh"

NEW = r'''// ---------------------------------------------------------------- 门体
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
}'''.splitlines()


def main():
    text = FILE.read_text(encoding="utf-8")
    lines = text.split("\n")
    start = next(i for i, line in enumerate(lines)
                 if line.startswith("// ----") and "门体" in line)
    body_start = next(i for i in range(start, len(lines)) if lines[i].startswith("vec3 gateBody("))
    body_end = next(i for i in range(body_start, len(lines)) if lines[i] == "}")
    lines[start:body_end + 1] = NEW
    FILE.write_text("\n".join(lines), encoding="utf-8")
    print("replaced", start + 1, "..", body_end + 1)


if __name__ == "__main__":
    main()
