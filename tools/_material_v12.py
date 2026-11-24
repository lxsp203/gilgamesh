# -*- coding: utf-8 -*-
"""v12：压噪点 + 改回金色（离线预览用，不动玩法）。

针对上一版截图里的三个具体问题：
  1. 环带上的颗粒 —— wobble 频率太高，环被掰成锯齿；降到很低频，并让环宽随 fwidth 走；
  2. 铜色 —— G 通道给得太低，B 又不够；
  3. 甜甜圈 —— 中心被填成暗琥珀，改成从中心向外衰减的暖光，外圈一道白热环。
"""

from pathlib import Path

FILE = Path(__file__).resolve().parents[1] / "src/main/resources/assets/gilgamesh/shaders/core/gate.fsh"

NEW = r'''// ---------------------------------------------------------------- 门体
//
// 发光金环门（v12）：外圈一道白热环 + 中心向外衰减的暖光，没有暗槽、没有黑洞。
// 环的扰动只用很低频的一层噪声，环宽跟 fwidth(q) 走 —— 保证缩小后不闪、不出颗粒。

const vec3 LIQ_DEEP  = vec3(0.060, 0.016, 0.001);
const vec3 LIQ_AMBER = vec3(0.380, 0.120, 0.006);
const vec3 LIQ_GOLD  = vec3(1.000, 0.560, 0.080);
const vec3 LIQ_HOT   = vec3(1.000, 0.940, 0.720);

vec3 gateBody(vec2 p, float q, float angle, float t, float seed) {
    // 只留一层很慢的角向扰动：环是"略不圆"，不是"毛边"
    float wobble = (fbm(vec2(angle * 0.8 + seed * 6.0, q * 0.35 - t * 0.05)) - 0.5) * 0.10;
    float px = max(fwidth(q), 1.0e-4);

    float wRim = max(0.10, px * 4.0);
    float rim  = exp(-pow((q - 0.86 + wobble) / wRim, 2.0));
    float glow = exp(-q * q * 4.5);          // 中心向外的暖光
    float core = exp(-q * q * 16.0);         // 中心一小块更亮

    vec3 color = LIQ_DEEP;
    color += LIQ_AMBER * glow * 0.85;
    color += LIQ_GOLD * (glow * 0.55 + rim * 1.35);
    color += LIQ_HOT * (pow(rim, 1.8) * 1.60 + core * 0.55);

    // 外缘柔边：让门"化"进背景，而不是一刀切
    color += LIQ_GOLD * exp(-max(q - 0.92, 0.0) * 10.0) * 0.45;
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
