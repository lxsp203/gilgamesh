# -*- coding: utf-8 -*-
"""用真实的 OpenGL 驱动编译一遍 Forge 版的 GLSL，早于进游戏发现语法错误。

moderngl 会建一个隐藏的 GL 3.3 上下文（不需要窗口），把 shaders/core 下的
.vsh/.fsh 按 gate.json 里的配对编译 + 链接。找不到 moderngl 就跳过。

    python tools/check_glsl.py
"""

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "src/main/resources/assets/gilgamesh/shaders/core"

# (名字, 顶点, 片元)
PROGRAMS = [
    ("gate", "gate.vsh", "gate.fsh"),
    ("gate_composite", "gate_composite.vsh", "gate_composite.fsh"),
    ("gate_bloom", "gate_composite.vsh", "gate_bloom.fsh"),
    ("chain", "chain.vsh", "chain.fsh"),
    ("tube", "tube.vsh", "tube.fsh"),
    ("vortex", "vortex.vsh", "vortex.fsh"),
]


def main():
    try:
        import moderngl
    except ImportError:
        print("moderngl 未安装，跳过 GLSL 检查")
        return 0

    try:
        ctx = moderngl.create_standalone_context(require=330)
    except Exception as failure:  # noqa: BLE001 - 没有 GL 就不要假装检查过
        print("无法创建 OpenGL 上下文，跳过：%s" % failure)
        return 0

    print("GL: %s" % ctx.info["GL_VERSION"])
    failed = 0
    for name, vertex, fragment in PROGRAMS:
        try:
            ctx.program(
                vertex_shader=(CORE / vertex).read_text(encoding="utf-8"),
                fragment_shader=(CORE / fragment).read_text(encoding="utf-8"),
            )
            print("  ok    %s" % name)
        except Exception as failure:  # noqa: BLE001
            failed += 1
            print("  FAIL  %s\n%s" % (name, failure))

    print("%d/%d 通过" % (len(PROGRAMS) - failed, len(PROGRAMS)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
