#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ViewProjection;

out vec2 vLocal;
out vec4 vData;
// 视空间的顶点位置（Position 本来就是相对相机的）：片元里用它算视方向，
// 高光就会随镜头移动而在表面上滑动，平面也会有"活"的感觉。
out vec3 vViewPos;
// 距离雾：gl_Position.w 就是视空间的深度（透视投影下 w = -viewZ），
// 不用再传摄像机位置。
out float vFog;

const float FOG_START = 32.0;
const float FOG_DENSITY = 0.010;

void main() {
    // UV0 是 -1..1 的局部坐标：片元里取 length 就是圆半径。
    vLocal = UV0;
    // Color 承载每扇门的参数：r=seed, g=variant, b=生命周期 0..1, a=透明度。
    vData = Color;
    vViewPos = Position;
    gl_Position = ViewProjection * vec4(Position, 1.0);

    // 门是加法混合，远景不该比地形还亮：按距离指数衰减。
    float depth = max(gl_Position.w, 0.001);
    vFog = exp(-max(0.0, depth - FOG_START) * FOG_DENSITY);
}
