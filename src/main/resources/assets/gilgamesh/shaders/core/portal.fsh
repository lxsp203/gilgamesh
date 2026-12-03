#version 150

// 王之财宝的门 —— 一个向内凹的"光之舷窗"。
//
// 几何（GateRenderer 车削生成，半径归一化到 1）：
//   * 外唇：v=0 外沿 → v=1 内口的一条环面，门能"立住"全靠它；
//   * 喉部：同一条剖面的后半段，压暗加饱和，给出门的深度；
//   * 内盘：盘面涡流 + 白热核。
//
// 关键设计：**唇和内盘用同一个 swirl()**，只差输入的半径。
// 如果两段各写一套图案，接缝处必然出现一个"塑料垫圈"似的干净环 —— 参考图里没有那种东西，
// 它是一整片连续卷进去的光，外圈只是恰好卷到边缘。
//
// 参考图里的门全是"光"，不是金属：没有镜面高光、没有法线高光斑。
// 亮部靠自发光（HDR，>1 交给泛光淌出去），暗部只用来分隔层次。
// 调色板直接从参考截图采样：
//   核心 #FFFDA2、亮环 #FDE858、主体 #E9B43B、阴影 #542809

in vec2 vSurface;
in vec4 vData;
in vec3 vViewPos;
in float vFog;

uniform float Time;
uniform float Intensity;
uniform float Ambient;

out vec4 fragColor;

const float PI = 3.14159265359;
const float TAU = 6.28318530718;

// 线性空间的锚点（参考截图的 sRGB 值反推）
const vec3 DEEP  = vec3(0.085, 0.018, 0.001);
const vec3 AMBER = vec3(0.480, 0.210, 0.015);
const vec3 GOLD  = vec3(0.850, 0.460, 0.045);
const vec3 LIGHT = vec3(0.980, 0.800, 0.100);
const vec3 HOT   = vec3(1.000, 0.980, 0.400);

// ---------------------------------------------------------------- 噪声

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    // 五次插值（C2）：三次的 smoothstep 在格子边界上二阶不连续，
    // 一旦把这个噪声喂给 fwidth / 亮度梯度，就能看见一条条笔直的格线折痕。
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 3; i++) {
        v += amp * valueNoise(p);
        p *= 2.03;
        amp *= 0.5;
    }
    return v;
}

// ------------------------------------------------------------ 旋涡本体
//
// rr 是归一化半径（1 = 门外沿），th 是极角。
// 内盘和唇都调这一个函数，所以图案在两者之间是连续的。
//
// 三个尺度叠在一起：
//   1. 空间扭曲：门缘一圈向内吸 + 扭转 + 缓慢自转（沿着旧版 gate.fsh 的 warpSpace）；
//   2. 两条对数螺旋的亮脊（主结构，读起来才是"旋"不是"环"）；
//   3. 外沿一圈亮脊 + 白热核（形体与焦点）。
//
// 扭曲的强度是一个以 LENS_CENTER 为中心的钟形：**只有边缘被拉**，门心是干净的。
// 这正是"门是空间裂缝"和"门是一块圆盘"的区别，也是不能丢的那部分。

const float LENS_CENTER = 0.86;
const float LENS_WIDTH  = 0.26;
/** 径向向内吸的强度。**必须很小**：它直接改的是螺旋的径向频率，
 *  给到 0.2 就会在门缘压出一整圈密到发糊的同心线（看起来像黑胶唱片）。 */
const float LENS_PULL   = 0.035;
const float LENS_TWIST  = 1.15;
const float LENS_SPIN   = 0.22;

/** 把半径/角度按边缘钟形扭一下，返回 (扭曲后半径, 扭曲后角度)。 */
vec2 lens(vec2 polar, float t) {
    float d = (polar.x - LENS_CENTER) / LENS_WIDTH;
    float w = exp(-d * d);
    float warpedR = polar.x * (1.0 - LENS_PULL * w);
    // 扭转才是"边缘空间被拖曳"的主效果：越靠外旋得越急
    float warpedT = polar.y + (LENS_TWIST + LENS_SPIN * t) * w;
    return vec2(warpedR, warpedT);
}

vec3 swirl(float rr, float th, float t, float seed) {
    // log 在 r→0 会发散（中心会转成摩尔纹），先夹住
    float safeR = max(rr, 0.16);

    // 空间扭曲只作用于**图案**，外形（核心/亮环/边）仍然按原半径算，
    // 否则门会被自己吸得缩一圈。
    vec2 warped = lens(vec2(safeR, th), t);
    float wR = max(warped.x, 0.16);
    float wT = warped.y;

    // 屏幕空间足迹：门一远，这些高频脊线就采样不足、糊成一圈"弹簧"。
    // 处理方式不是把对比压平（那会变成一块死板的橙色圆盘），而是**少转几圈**：
    // 远处的门仍然有旋涡结构，只是圈数降下来，既不过采样也不糊。
    float footprint = fwidth(rr) + fwidth(th) * clamp(rr, 0.06, 1.0);
    float detail = 1.0 - smoothstep(0.010, 0.055, footprint);
    float turns = mix(0.42, 1.0, detail);

    // 圈数别太多：参考图的旋涡是两三圈宽臂，加密了就会读成"弹簧/线圈"。
    float phase  = wT * 2.0 + 3.20 * turns * log(wR) - t * 2.20 + seed * TAU;
    float phase2 = -wT * 4.0 + 5.60 * turns * log(wR) + t * 1.55 + seed * 3.7;

    // 脊线要"细"：pow 的次数越高，亮带越窄、暗区越宽，
    // 读起来才是很多圈旋臂，而不是几团模糊的亮斑。
    float ridge1 = pow(0.5 + 0.5 * sin(phase), 7.0);
    float ridge2 = pow(0.5 + 0.5 * sin(phase2), 10.0);

    float seg = 0.5 + 0.5 * sin(wT * 7.0 + rr * 2.0 - t * 1.05 + seed * 5.0);
    seg = mix(0.5, seg, detail);

    float core     = exp(-rr * rr * 48.0);
    float ringZone = smoothstep(0.30, 0.72, rr);

    // 底色压得比较低：软肩从 0.75 开始压，底子一亮结构就全糊了
    vec3 col = mix(AMBER, GOLD, smoothstep(0.08, 0.62, rr))
             * (0.46 + 0.30 * smoothstep(0.16, 0.86, rr));

    // 旋涡亮脊。主脊用金色 + 一点点亮金：全用 LIGHT 会把整体推成奶油黄，
    // 参考图的主体是 #E9B43B 那种饱和琥珀，只有最细的脊线才是 #FDE858。
    col += mix(GOLD, LIGHT, 0.35) * ridge1 * (0.38 + 1.35 * ringZone) * (0.62 + 0.38 * seg);
    col += LIGHT * ridge2 * (0.06 + 0.35 * ringZone);

    // 白热核
    col += HOT * core * 5.00;

    // **门上唯一的一条亮环**，半径 0.955：介于盘缘(0.925)与轮廓(1.0)之间，
    // 所以它正好落在"门口"上，读起来是环的内壁而不是描边。
    // 盘和唇都调 swirl()，两边在同一半径上各画一次，拼起来仍然是连续的一圈。
    col += LIGHT * exp(-pow((rr - 0.955) / 0.028, 2.0)) * 1.15;

    return col;
}

// ---------------------------------------------------------------- 门外晕
//
// **门周围的空间是朝门那个圆扭过去的**，不是门心里面的旋涡。
// 画在门外面一张更大的方片上（半径 2.2 倍门半径），只取环外那一段：
//   * 对数螺旋的弧在外侧被拉长，越靠近环越密 —— 读起来就是"被吸进圆里"；
//   * 径向细丝同样朝环收拢，给一个"力场"的方向感；
//   * 贴着环的一圈亮边，把扭曲和门本体接上，不然会断成两截。
// 亮度必须比门本身低一档，否则 150 扇门一起画会把整屏糊白。

vec3 halo(vec2 p, float t, float seed, out float outA) {
    float rr = length(p);
    // 从门环**外面**才开始画。原来是 0.96，而唇的剖面覆盖 0.90~1.00，
    // 于是 0.96~1.00 被唇和外晕各画一遍，那段亮度是双份的 —— 看起来就是"重了一圈"。
    if (rr < 1.005) {
        outA = 0.0;
        return vec3(0.0);
    }
    float th = atan(p.y, p.x);

    // 越往外越弱：指数衰减，2.2 倍半径处基本归零
    float k = max(rr - 1.0, 0.0);
    float fall = exp(-k * 2.60);

    // 对数螺旋：外侧弧被拉长，靠近环时变密
    float phase = th * 2.0 - log(max(rr, 0.40)) * 5.20 - t * 1.35 + seed * TAU;
    float arcs = pow(0.5 + 0.5 * sin(phase), 5.0);

    // 径向细丝：朝圆心收拢
    float filaments = pow(0.5 + 0.5 * sin(th * 17.0 + t * 0.45 + seed * 6.0), 9.0);

    // 起始处快速淡入，避免在 1.005 上切出一条硬边；不再额外画一圈亮环，
    // 门上的亮环只保留 lip() 那一条。
    float start = smoothstep(1.005, 1.06, rr);
    float energy = (fall * (0.08 + 0.92 * arcs) + filaments * fall * 0.16) * start;

    vec3 colour = mix(GOLD, LIGHT, clamp(arcs * 1.2, 0.0, 1.0)) * energy;
    outA = clamp(energy * 1.25, 0.0, 0.80);
    return colour;
}

// ------------------------------------------------------------ 唇 / 喉部
//
// vSurface = (绕圈 0..1, 剖面 0..1)；vData.z 里塞了这一点的归一化半径，
// 这样才能和盘面共用 swirl()。

vec3 lip(float around, float v, float radial, float t, float seed, out float outA) {
    float th = around * TAU;

    // 环面上和盘面同一套旋涡，只是振幅收一点：唇毕竟是侧面，不该比盘心更抢
    vec3 col = swirl(radial, th, t, seed);

    // 剖面越往里（v→1）越是喉部：压暗，门才有厚度。
    // 注意不能压到纯黑 —— 参考图里门的边缘从来没有黑圈，压太狠会变成"硬币的边"。
    float throat = smoothstep(0.55, 1.0, v);
    col = mix(col, AMBER * 0.30, throat * 0.80);
    // 喉里侧留一点余温，避免内口变成一条黑缝
    col += GOLD * throat * 0.14;

    // 唇上不再单独画高光：亮环统一由 swirl() 在 rr=0.955 处画一条，
    // 这里再加就变成第二条了（之前就是三条叠在一起，远看成了重影）。

    outA = clamp(0.98 - 0.35 * throat, 0.0, 1.0);
    return col;
}

// ---------------------------------------------------------------- main

void main() {
    float part = floor(vData.y + 0.001);
    float seed = vData.x;
    float alpha = vData.w;
    float t = Time + seed * 41.7;

    // 白天收一点、夜里放开；门是自发光，但整屏纯亮会像贴纸
    float ambientGain = mix(1.18, 1.00, clamp(Ambient, 0.0, 1.0));

    vec3 colour;
    float coverage;

    if (part > 2.5) {
        // 门外晕：vSurface 是 -2.2..2.2 的局部坐标（1 = 门半径）
        colour = halo(vSurface, t, seed, coverage);
    } else if (part > 1.5) {
        colour = lip(vSurface.x, vSurface.y, vData.z, t, seed, coverage);
    } else {
        vec2 p = vSurface;
        if (dot(p, p) > 1.0) discard;

        float r = length(p);
        float th = atan(p.y, p.x);

        // 低频扰动：让涡流的边界不是正圆，也避免同心圆式的"靶心"感
        float warp = fbm(p * 1.9 + vec2(seed * 13.0, -t * 0.06));
        float rr = r * (1.0 + 0.13 * (warp - 0.5));

        colour = swirl(rr, th, t, seed);

        // 内口压暗，和唇的高光形成对比
        colour *= 1.0 - 0.20 * smoothstep(0.90, 0.995, rr);

        // 边缘溶解：别让它有一个硬圆边
        float edge = 1.0 - smoothstep(0.94, 1.00, rr);
        colour *= edge;

        coverage = clamp(0.96 * edge, 0.0, 1.0);
    }

    coverage = clamp(coverage * alpha * vFog, 0.0, 1.0);
    if (coverage < 0.004) discard;

    // 自发光按"1.0 = 授权亮度"写；走 HDR 还是直绘由 Java 侧的 Intensity 补偿，
    // 不要在这里乘一个路径相关的系数，否则两条路径会互相对不上。
    colour *= ambientGain * Intensity;

    // 直接写 HDR：离屏目标是 RGBA16F，>1 的部分留给泛光
    fragColor = vec4(colour * coverage, coverage);

    if (any(isnan(fragColor)) || any(isinf(fragColor))) {
        discard;
    }
}
