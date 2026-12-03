#version 150

// 地面法阵的顶点着色器：只做投影，图案全在片元里。

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ViewProjection;

out vec2 vUv;
out vec4 vTint;

void main() {
    gl_Position = ViewProjection * vec4(Position, 1.0);
    vUv = UV0;
    vTint = Color;
}
