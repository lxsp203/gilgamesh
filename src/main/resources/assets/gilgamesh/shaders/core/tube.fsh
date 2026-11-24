#version 150

// 宝具光管的表面。
//
// 几何是真的三维圆管（沿弹道一圈圈截面拼起来），这里只做两件事：
//   1. 用 uv.y（沿弹道）叠一条缓慢流动的明暗，让表面不平；
//   2. 把顶点色原样输出 —— 每圈的 alpha 由 CPU 按「菲涅耳边缘」算好，
//      所以管子边缘亮、正对镜头的地方透，看起来是发光的体积而不是实心圆柱。

uniform float Intensity;
uniform float Time;

in vec2 vUv;
in vec4 vTint;
out vec4 fragColor;

void main() {
    float along = clamp(vUv.y, 0.0, 1.0);

    // 沿管子流动的高光
    float flow = 0.82 + 0.18 * sin(along * 26.0 - Time * 22.0);

    // 细密噪声，让表面有“液态金”的质感
    float grain = 0.90 + 0.10 * sin(vUv.x * 18.0 + along * 40.0 - Time * 14.0);

    vec3 colour = vTint.rgb;
    float alpha = vTint.a * flow * grain * Intensity;
    if (alpha < 0.002) {
        discard;
    }

    fragColor = vec4(colour, alpha);
}
