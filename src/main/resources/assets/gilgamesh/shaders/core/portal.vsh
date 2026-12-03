#version 150

// 门（portal）的顶点着色器。
//
// 几何是 GateRenderer 里现生成的"舷窗"车削体，顶点属性只有老三样：
//   Position —— 相对相机的世界坐标；
//   UV0      —— 表面参数（内盘：-1..1 的盘面坐标；唇部：x=绕圈 0..1，y=剖面 0..1）；
//   Color    —— r=seed, g=part(+variant*0.1), b=age, a=alpha。
//
// 这里只做投影和距离衰减，不做任何光照 —— 门的亮部全部来自片元的自发光。

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ViewProjection;

out vec2 vSurface;
out vec4 vData;
out vec3 vViewPos;
/** 距离衰减：远景的门不该比地形还亮。 */
out float vFog;

const float FOG_START = 28.0;
const float FOG_DENSITY = 0.008;

void main() {
    vSurface = UV0;
    vData = Color;
    vViewPos = Position;
    gl_Position = ViewProjection * vec4(Position, 1.0);

    float depth = max(gl_Position.w, 0.001);
    vFog = exp(-max(0.0, depth - FOG_START) * FOG_DENSITY);
}
