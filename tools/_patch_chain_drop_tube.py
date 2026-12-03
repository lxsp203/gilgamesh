# -*- coding: utf-8 -*-
"""删掉旧的「圆管链身」循环（新的链环几何已经插进去了）。"""

from pathlib import Path

P = Path(__file__).resolve().parents[1] / "src/main/java/dev/gilgamesh/client/render/ChainClient.java"


def main():
    lines = P.read_text(encoding="utf-8").split("\n")
    start = next(i for i, l in enumerate(lines) if "for (int s = 0; s < bodySegments; s++)" in l)
    end = next(i for i, l in enumerate(lines) if l.strip().startswith("// 楔形箭头"))
    print("removing lines", start + 1, "..", end)
    del lines[start:end]
    P.write_text("\n".join(lines), encoding="utf-8")
    print("done")


if __name__ == "__main__":
    main()
