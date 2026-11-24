# -*- coding: utf-8 -*-
"""给 emu_hdr.py 接上液态金贴图（离线预览用）。"""

from pathlib import Path

EMU = Path(__file__).resolve().parents[1] / "tools/emu_hdr.py"

OLD = '''    verts = gate_vertices(distance=distance)'''
NEW = '''    # 液态金贴图（和游戏里绑的是同一张）
    from PIL import Image as _Image
    tex_dir = ROOT / "src/main/resources/assets/gilgamesh/textures/effect"
    for name, unit in (("liquid_gold.png", 0), ("liquid_gold_n.png", 1)):
        pic = _Image.open(tex_dir / name).convert("RGB")
        tex = ctx.texture(pic.size, 3, pic.tobytes())
        tex.filter = (moderngl.LINEAR, moderngl.LINEAR)
        tex.repeat_x = True
        tex.repeat_y = True
        tex.use(unit)
    gate["LiquidSampler"].value = 0
    gate["LiquidNormal"].value = 1

    verts = gate_vertices(distance=distance)'''


def main():
    text = EMU.read_text(encoding="utf-8")
    if "LiquidSampler" in text:
        print("already patched")
        return
    assert OLD in text
    EMU.write_text(text.replace(OLD, NEW, 1), encoding="utf-8")
    print("emu patched")


if __name__ == "__main__":
    main()
