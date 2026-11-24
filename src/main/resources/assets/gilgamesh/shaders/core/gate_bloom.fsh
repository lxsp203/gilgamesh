#version 150

// 泛光降采样：一个 9 抽头盒式模糊，边降采样边模糊（Kawase dual filter 的简化版）。
//
// 步长直接取输入图的实际纹素（textureSize），所以不需要额外的 uniform，
// 也不会出现「1 级模糊半径算错」这种只在小窗口下才暴露的问题。

uniform sampler2D InputSampler;

in vec2 vUv;
out vec4 fragColor;

void main() {
    vec2 t = 1.0 / vec2(textureSize(InputSampler, 0));

    vec3 c = texture(InputSampler, vUv).rgb * 0.25;

    c += texture(InputSampler, vUv + vec2( t.x, 0.0)).rgb * 0.125;
    c += texture(InputSampler, vUv + vec2(-t.x, 0.0)).rgb * 0.125;
    c += texture(InputSampler, vUv + vec2(0.0,  t.y)).rgb * 0.125;
    c += texture(InputSampler, vUv + vec2(0.0, -t.y)).rgb * 0.125;

    c += texture(InputSampler, vUv + vec2( t.x,  t.y)).rgb * 0.0625;
    c += texture(InputSampler, vUv + vec2(-t.x,  t.y)).rgb * 0.0625;
    c += texture(InputSampler, vUv + vec2( t.x, -t.y)).rgb * 0.0625;
    c += texture(InputSampler, vUv + vec2(-t.x, -t.y)).rgb * 0.0625;

    fragColor = vec4(c, 1.0);
}
