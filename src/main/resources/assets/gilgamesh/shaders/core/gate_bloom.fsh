#version 150

// 泛光降采样：亮部阈值 + 9 抽头盒式模糊（边降采样边模糊）。
//
// 阈值是必须的：门层的暗底也在 0.3~0.6，不做亮部截取直接模糊，
// 泛光会把整扇门糊成一片橙色 —— 门越小越明显（泛光半径和门一样大）。
// 只让超过 1 的浪脊/液珠参与溢出，暗底才会保持深琥珀。

uniform sampler2D InputSampler;

in vec2 vUv;
out vec4 fragColor;

const float BLOOM_THRESHOLD = 0.90;

vec3 bright(vec2 uv) {
    vec3 c = texture(InputSampler, uv).rgb;
    // 只留下阈值以上的部分；再把超出量按比例放大一点，溢出才有能量
    return max(c - vec3(BLOOM_THRESHOLD), vec3(0.0)) * 1.6;
}

void main() {
    vec2 t = 1.0 / vec2(textureSize(InputSampler, 0));

    vec3 c = bright(vUv) * 0.25;

    c += bright(vUv + vec2( t.x, 0.0)) * 0.125;
    c += bright(vUv + vec2(-t.x, 0.0)) * 0.125;
    c += bright(vUv + vec2(0.0,  t.y)) * 0.125;
    c += bright(vUv + vec2(0.0, -t.y)) * 0.125;

    c += bright(vUv + vec2( t.x,  t.y)) * 0.0625;
    c += bright(vUv + vec2(-t.x,  t.y)) * 0.0625;
    c += bright(vUv + vec2( t.x, -t.y)) * 0.0625;
    c += bright(vUv + vec2(-t.x, -t.y)) * 0.0625;

    fragColor = vec4(c, 1.0);
}
