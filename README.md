# Gilgamesh

**下载**：[GitHub Releases](https://github.com/lxsp203/gilgamesh/releases/latest) ｜ **源码**：[GitHub](https://github.com/lxsp203/gilgamesh) · [Gitee](https://gitee.com/lxxxxxxxp/gilgamesh)

## ⚠️⚠️ 安装前必读！！！

| 需要 | 版本 |
|---|---|
| **Minecraft** | **1.20.1** |
| **Forge** | **47.4.20 或更高** |
| **Curios API** | **5.14.1 或更高 —— 必须装！不装游戏直接报错** |

> **不装 Curios 会弹「缺少前置模组」，游戏进不去。**
> `mods.toml` 里 Curios 是 `mandatory=true`，不是可选项。
> 下载地址：https://www.curseforge.com/minecraft/mc-mods/curios

Forge 1.20.1 / Java 17。当前阶段：**王之财宝之门的 GLSL 渲染管线**。

> **许可**：代码 MIT（见 `LICENSE`）；项目名与角色名出自《Fate》，版权归 Type-Moon，
> 本项目为非商业同人作品（见 `NOTICE`）。

## 构建

需要 **JDK 17**。首次构建会下载 Forge、Minecraft 与 Curios 依赖，之后可离线。

```bash
./gradlew build        # 产物：build/libs/gilgamesh-0.1.0-forge-1.20.1.jar
./gradlew runClient    # 开发环境直接启动客户端
```

运行时需要 **Curios 5.14.1+**（编译期从官方 Maven 拉取，仓库不分发第三方 jar）。

## 效果

![](preview/gate-hero.png)

| 门墙 · 150 扇三层锥形 | 齐射 · 每 tick 随机 10 扇 |
|---|---|
| ![](preview/gate-wall.png) | ![](preview/gate-volley.png) |

![](preview/enkidu.png)

## 现在能做什么

游戏内输入：

```
/gg gate        在身后摆 9 扇门
/gg gate 16     指定数量（1~32）
/gg clear       清空
```

门朝向玩家、有开合节奏，8 秒后收束消失。

## 三段式管线

```
AFTER_LEVEL
   │
   ├─ Pass 1  gate.fsh  ──►  离屏 RenderTarget（RGBA，深度从主画面 blit 过来）
   │     所有门一个 QUADS 批次，顶点色打包 seed / variant / age / alpha
   │
   ├─ Pass 2  gate_bloom.fsh ×3  ──►  1/2、1/4、1/8 三级目标
   │     边降采样边做 9 抽头模糊，步长取 textureSize，不靠 uniform
   │
   └─ Pass 3  gate_composite.fsh  ──►  主画面（加法混合）
         门层 + 三级泛光 → 软肩 → 暗角 → gamma(1/2.2)
```

一次 `AFTER_LEVEL` 固定 5 次 draw call（门层 1 + 泛光 3 + 合成 1），与门的数量无关。

合成着色器没加载成功时自动退回「直接画进主画面」；泛光链没起来时合成会把 `BloomStrength` 设 0，
只剩门层——两条降级路径都不会让门消失。

### 为什么要有离屏那一步

1. 暗角是屏幕空间的，必须对整层门统一处理，不能一张门算一次；
2. gamma 编码只应作用在门层上，不能把整个世界一起提亮；
3. 泛光只该从门溢出来，不能把整个画面一起 bloom —— 离屏正好提供了这个边界。

深度 blit 失败（驱动/格式不匹配）时只会失去遮挡，不会崩——`GateFramebuffer` 内部吞掉异常并记一个标记。

## 游戏光照

门是自发光物体，不参与原版光照贴图；但它也不能像一张贴纸糊在世界上，所以做了两件事：

| 手段 | 位置 | 做法 |
|---|---|---|
| 距离雾 | `gate.vsh` | `gl_Position.w` 就是视空间深度，按 `exp(-(w-32)/100)` 衰减，远景门不会比地形还亮 |
| 环境响应 | `gate` uniform `Ambient` | 玩家所在位置的 `getMaxLocalRawBrightness()/15`：洞穴里 +25%，白天 −18% |

**局限（重要）**：加法混合只能加光、不能减光；泛光是屏幕空间的，不会真的照亮周围的方块和实体。
要让门"照亮世界"，只有三条路：

1. 在门附近放动态光源（`LightBlock`，按门数限制、用完即撤）；
2. 走 OptiFine/Iris 的光照管线（会跟本 mod 的离屏 pass 打架，需要单独适配）；
3. 接受"只在屏幕上发光"，靠泛光制造氛围——当前就是这条。


## 文件

| 文件 | 职责 |
|---|---|
| `render/PipelineShader` | 私有着色器实例。apply() 时自己重设 program 与 sampler，避免被别的渲染器弄脏纹理单元 |
| `render/GlState` | 一次 pass 的 GL 状态保存/恢复（混合、剔除、深度、深度写、blendFunc、program） |
| `render/EffectSamplers` | sampler object 的保存/恢复，带嵌套计数 |
| `render/RenderBuffers` | 1.20.1 的 BufferBuilder 是复用单例，统一在这里 begin |
| `render/FullscreenQuad` | 全屏四边形（裁剪空间坐标），泛光与合成共用 |
| `render/Billboard` | 每帧算一次面向摄像机的 right/up（Camera 存的是 Vector3f，不是 Vec3） |
| `render/EffectClock` | 单调毫秒/秒，不受游戏内时间与暂停影响 |
| `gate/Gate` | 纯数据：中心、半径、seed、variant、出生时间、寿命 |
| `gate/GateFramebuffer` | 离屏目标、尺寸跟随窗口、深度 blit、失败降级 |
| `gate/GateRenderer` | Pass 1：组批、设 uniform（含 Ambient）、提交 |
| `gate/GateBloom` | Pass 2：1/2、1/4、1/8 三级降采样 + 模糊，失败降级 |
| `gate/GateComposite` | Pass 3：门层 + 泛光 + 软肩 + 暗角 + gamma |

## 数据打包

| 通道 | 含义 |
|---|---|
| `Color.r` | seed（涟漪相位、流光抖动） |
| `Color.g` | variant（轻微色偏） |
| `Color.b` | age 0→1 |
| `Color.a` | 透明度包络 |
| `UV0` | 局部坐标 -1..1，`length()` 即圆半径 |

参数走顶点色而不是 uniform，是为了让门多门少都只有一次提交。

## 着色器约定

- `#version 150`，属性 `Position / UV0 / Color`，`gate` 无贴图（`samplers: []`）。
- `gate` 的 uniform：`ViewProjection`(mat4)、`Time`(float)、`Intensity`(float)、`Ambient`(float)。
- `gate_bloom` 的 sampler：`InputSampler`；步长用 `textureSize()` 自己算，不吃 uniform。
- `gate_composite` 的 sampler：`DiffuseSampler` + `Bloom0/1/2`，uniform `BloomStrength`。
- 输出**预乘 alpha**，JSON 与 `RenderSystem` 都用 `one/one` 纯加法，避免二次乘 alpha 把亮度压暗。
- 动画全部基于 `Time`（秒），与帧率无关。
- `pow` 对负数未定义：流光、旋涡的幂次都用连乘。
- `exp(-max(q-a,0))` 这类写法在 a 以内恒为 `exp(0)=1`，会把整块垫亮——衰减必须对称或者显式加 step。
- 结尾统一 `isnan/isinf` 丢弃。

## gate.fsh 的两版

第一版是 Shadertoy「王之财宝之门」的直译：金属圆盘、暗金内腔、细亮环、三道细涟漪。
第二版（当前）朝参考帧的「光门」改，动了四处：

| | 第一版 | 第二版 |
|---|---|---|
| 内腔 | 近黑（`mix(deep, amber*0.35, …)` 再乘 `0.22..1` 的深井） | 整块自发光，中心白热核 + 边缘宽唇边 |
| 纹理 | `sin` 条纹的高频漩涡 + 三圈细涟漪 | 两级 domain-warp 的 fbm（低频笔触）+ 两道宽涟漪 |
| 边缘 | 0.905 细白环 + 0.955 金环 | 宽度随角度变化的 `exp` 唇边 |
| 泛光 | 无 | 单独三级链，只从门层溢出 |

Shadertoy 移植时那两处「帧率无关」「线性段代替光点」的改动仍然有效：
`Frame*0.003 / *0.01` 换算成 `t*0.18 / *0.60`，离散光点连成 `plotSegment`；
径向相位 `fract` 回卷时跳过线段，避免横穿圆盘的弦。

色彩上有个容易翻车的点：**B 通道必须压得很低**。高饱和的金在 gamma(1/2.2) 之后会被抬成奶油白，
实测 `vec3(1.0, 0.72, 0.26)` 的核色出来才是参考里那种琥珀金。

## 预览工具

```powershell
python tools/preview_gate.py      # CPU 复算 → preview/gate_preview.png（三帧）
python tools/render_glsl_gate.py  # 真 GLSL 三段跑一遍 → preview/gate_glsl.png
python tools/check_glsl.py        # 六组程序全部编译 + 链接
```

`preview_gate.py` 按同一套数学在 CPU 上复算，快、可以逐项对照；
`render_glsl_gate.py` 用 moderngl 建一个隐藏的 GL 3.3 上下文，把 gate → bloom → composite
真的跑一遍，用来抓「Python 和 GLSL 写歪了」。两者构图应该基本一致，不一致就是有一边写错了。

## 空间弯曲

`gate.fsh` 的 `warpSpace()` 在门缘做一圈形变：向内吸（`LENS_PULL`）、扭转（`LENS_TWIST`）、
并随时间缓慢自转（`LENS_SPIN`），中心在 `LENS_CENTER`、影响范围 `LENS_WIDTH`。

门体、涟漪、点阵、拖尾全部用同一套扭曲后的坐标，所以整扇门像被引力拖住；
门缘的圆也被一起拉弯，不是画了个圆再贴效果。

当前档位：`0.10 / 0.60 / 0.25`（对比图的右下角）。轻档 `0.04 / 0.30 / 0.10`，中档 `0.07 / 0.45 / 0.18`。

## 玩法（王之财宝饰品）

前置：**Curios 5.14.1+**（`libs/` 里只有编译期 jar，运行时需要装 Curios）。

| 操作 | 效果 |
|---|---|
| 装备 `gilgamesh:golden_treasury`（charm 槽） | 身后常驻 150 扇门；视角转动超过 2° 时先隐藏 120ms、按新朝向重算位置再显示 |
| `V` | 打开宝库：6×9 = 54 格，只收 `attack_damage > 1` 的物品（含其他模组武器） |
| `F` | 进入/退出发射模式 |
| 发射模式下按住右键 | 每 4 tick 从身后 150 扇门里随机 30 扇齐射 |
| 发射模式下轻点右键 | 在准星生物周围上半球生成 32 扇门，同时向它齐射 |

- 存进宝库的武器记在饰品 NBT，**发射不消耗**；池子空时打不出去。
- 弹道从**门的中心**出发，穿过生物（每个目标只结算一次）后插进地面，3 秒消失。
- 伤害 = （该武器 `attack_damage` + 附魔附加，暴击 ×1.5）/ 5。
- 飞行中的武器带金色拖尾（`RenderType.lightning()`，不额外占一个着色器）。

## 结构

```
dev.gilgamesh
├── GilgameshMod        入口：注册物品、创造栏、实体、菜单、网络
├── core/               纯逻辑：GateLayout（门阵排布）、WeaponDamage（伤害换算）
├── item/               饰品、NBT 存储、TreasuryApi（找装备的饰品）
├── entity/             投射物实体 + 注册
├── menu/               容器菜单 / 容器包装 / 菜单类型
├── network/            SimpleChannel 与 4 个包
├── server/             开火逻辑、开界面、服务器 tick
└── client/             着色器、门渲染、按键、GUI、实体渲染
```

## 玩法验证清单（进游戏后）

1. 创造栏「吉尔伽美什」页签取饰品，放进 charm 槽。
2. 转头看身后：应有一面门墙；快速转头时门会闪一下再出现。
3. `G` 放几把剑进去；换一把稿子应放不进去。
4. `F` 后按住右键，应持续 30 发/4tick 齐射；轻点右键，目标周围出现 32 扇门。
5. 命中的生物掉血约为正常攻击的 1/5；武器插地 3 秒后消失。

## 下一步

1. 门里射出宝具：同一条管线里加一层「弹道层」，与门层共用泛光。
2. Ea 的空间断层：用等值线的梯度做屏幕空间 UV 位移，单独一个后处理 pass。
3. 真·动态光：门附近放短寿命 `LightBlock`（按距离和数量限额），让地面也被照亮。

## 许可

| 内容 | 协议 |
|---|---|
| Java / GLSL / Python 代码、构建脚本、程序化生成的贴图 | MIT，见 [LICENSE](LICENSE) |
| 名称与角色设定（Gilgamesh / 王之财宝 / 天之锁） | 归 Type-Moon，非商业同人使用，见 [NOTICE](NOTICE) |
| Curios API | LGPL-3.0，不随仓库分发 |

网易版（基岩版附加包）实现不公开。

