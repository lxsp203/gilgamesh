# -*- coding: utf-8 -*-
"""gate.fsh 材质 v11：从"铜甜甜圈"改成"发光金环门"。

问题（截图里看得见）：
  1. 内圈是一道暗槽 + 中间一个亮点 → 读成硬币/甜甜圈；
  2. 环带上有明显的噪点（细环 + 噪声掰弯半径，在几十像素下必然走样）；
  3. 整体偏铜色，不够金。
做法：外圈最亮的宽环 + 向内衰减的两道软环 + 暖色内腔；所有宽度都参与屏幕空间抗锯齿。
"""

from pathlib import Path

FILE = Path(__file__).resolve().parents[1] / "src/main/resources/assets/gilgamesh/shaders/core/gate.fsh"

NEW = r'''// ---------------------------------------------------------------- 门体
//
// 发光金环门：外圈一道白热宽环，向里两道软环，内腔是暖琥珀而不是黑洞。
// 所有环宽都跟 fwidth(q) 挂钩 —— 门在屏幕上只有二三十像素时，
// 固定宽度的细环会变成满盘噪点。

const vec3 LIQ_DEEP  = vec3(0.030, 0.008, 0.001);
const vec3 LIQ_AMBER = vec3(0.240, 0.060, 0.004);
const vec3 LIQ_GOLD  = vec3(1.000, 0.400, 0.025);
const vec3 LIQ_HOT   = vec3(1.000, 0.900, 0.640);

vec3 gateBody(vec2 p, float q, float angle, float t, float seed) {
    // 低频掰弯：环不是死圆，但也不能抖成噪点
    float wobble = (fbm(vec2(angle * 1.1 + seed * 6.0, q * 0.6 - t * 0.06)) - 0.5) * 0.16;
    float px = max(fwidth(q), 1.0e-4);          // q 每像素变化量

    float wRim = max(0.085, px * 3.0);
    float wIn  = max(0.130, px * 4.5);

    float rim    = exp(-pow((q - 0.880 + wobble) / wRim, 2.0));
    float inner1 = exp(-pow((q - 0.560 + wobble * 0.7) / wIn, 2.0));
    float inner2 = exp(-pow((q - 0.280 + wobble * 0.5) / (wIn * 1.2), 2.0));
    float core   = exp(-q * q * 9.0);

    // 内腔：越靠外越暖，避免"黑洞 + 亮点"的硬币感
    vec3 color = LIQ_DEEP * (0.55 + 0.45 * smoothstep(0.0, 1.0, q));
    color += LIQ_AMBER * (1.0 - smoothstep(0.10, 0.95, q)) * 0.85;

    // 环：金色环身 + 白热环脊
    color += LIQ_GOLD * (rim * 1.70 + inner1 * 0.55 + inner2 * 0.32 + core * 0.70);
    color += LIQ_HOT * (pow(rim, 1.6) * 1.30 + core * 0.45);

    // 液珠边：最外侧再补一道很窄的白热弧，门才有"被拉起来的边"
    float bead = exp(-pow((q - 0.965) / max(0.030, px * 1.6), 2.0));
    color += LIQ_HOT * bead * 1.10;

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
