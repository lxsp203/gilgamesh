# -*- coding: utf-8 -*-
"""把存档时间调到正午，方便截图（先备份 level.dat）。"""

import gzip
import struct
import shutil
from pathlib import Path

SAVE = Path(__file__).resolve().parents[1] / "run" / "saves" / "New World" / "level.dat"
BACKUP = SAVE.with_suffix(".dat.bak")
NOON = 6000


def patch(data, key, value):
    pattern = b"\x00" + bytes([len(key)]) + key.encode("ascii")
    index = data.find(pattern)
    if index < 0:
        print("找不到", key)
        return data
    offset = index + len(pattern)
    old = struct.unpack_from(">q", data, offset)[0]
    data = bytearray(data)
    struct.pack_into(">q", data, offset, value)
    print(f"{key}: {old} -> {value}")
    return bytes(data)


def main():
    raw = gzip.decompress(SAVE.read_bytes())
    if not BACKUP.exists():
        shutil.copy2(SAVE, BACKUP)
        print("已备份", BACKUP.name)

    data = patch(raw, "Time", NOON)
    data = patch(data, "DayTime", NOON)
    SAVE.write_bytes(gzip.compress(data))

    # 复核
    check = gzip.decompress(SAVE.read_bytes())
    for key in ("Time", "DayTime"):
        pattern = b"\x00" + bytes([len(key)]) + key.encode("ascii")
        index = check.find(pattern)
        print(key, "=", struct.unpack_from(">q", check, index + len(pattern))[0])


if __name__ == "__main__":
    main()
