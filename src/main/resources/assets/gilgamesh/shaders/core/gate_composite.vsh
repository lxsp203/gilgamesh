#version 150

in vec3 Position;
in vec2 UV0;

out vec2 vUv;

void main() {
    // 顶点已经是裁剪空间坐标，不做任何矩阵变换。
    vUv = UV0;
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
