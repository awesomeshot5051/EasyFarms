#!/usr/bin/env python3
"""Writes the structure files (.nbt) that Ponder scenes use, into common/src/main/resources/assets/easy_farms/ponder/.

Ponder shows a scene on a base plate: layer y=0 is the plate, the farm stands on y=1. No NBT library needed (a tiny writer is below).
Usage: python3 tools/make_ponder_schematics.py
"""
import gzip
import struct
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "common/src/main/resources/assets/easy_farms/ponder"
DATA_VERSION = 3955  # Minecraft 1.21.1

END, BYTE, INT, STRING, LIST, COMPOUND = 0, 1, 3, 8, 9, 10


def name(s):
    b = s.encode()
    return struct.pack(">H", len(b)) + b


def tag_int(n, v): return bytes([INT]) + name(n) + struct.pack(">i", v)


def tag_string(n, v): return bytes([STRING]) + name(n) + name(v)


def payload_compound(fields):
    return b"".join(fields) + bytes([END])


def tag_compound(n, fields): return bytes([COMPOUND]) + name(n) + payload_compound(fields)


def tag_list_ints(n, vals): return bytes([LIST]) + name(n) + bytes([INT]) + struct.pack(">i", len(vals)) + b"".join(struct.pack(">i", v) for v in vals)


def tag_list_compounds(n, items):
    return bytes([LIST]) + name(n) + bytes([COMPOUND if items else END]) + struct.pack(">i", len(items)) + b"".join(payload_compound(i) for i in items)


def structure(size, palette, blocks):
    """palette: [(block id, {property: value})]; blocks: [(x, y, z, palette index)]."""
    pal = []
    for block, props in palette:
        fields = [tag_string("Name", block)]
        if props:
            fields.append(tag_compound("Properties", [tag_string(k, v) for k, v in props.items()]))
        pal.append(fields)
    blk = [[tag_int("state", s), tag_list_ints("pos", [x, y, z])] for x, y, z, s in blocks]
    root = [tag_int("DataVersion", DATA_VERSION), tag_list_ints("size", list(size)),
            tag_list_compounds("palette", pal), tag_list_compounds("blocks", blk), tag_list_compounds("entities", [])]
    return gzip.compress(bytes([COMPOUND]) + name("") + payload_compound(root))


def farm_basic(farm="easy_farms:resource_farm", floor="stone"):
    palette = [("minecraft:stone", {}), (farm, {"facing": "south", "floor": floor}), ("minecraft:chest", {"facing": "west"})]
    blocks = [(x, 0, z, 0) for x in range(5) for z in range(5)]
    blocks += [(2, 1, 2, 1), (3, 1, 2, 2)]
    return structure((5, 3, 5), palette, blocks)


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "farm_basic.nbt").write_bytes(farm_basic())
    (OUT / "plant_farm_basic.nbt").write_bytes(farm_basic("easy_farms:plant_farm", "grass"))
    (OUT / "mob_farm_basic.nbt").write_bytes(farm_basic("easy_farms:mob_farm", "lava"))
    print("wrote", sorted(p.name for p in OUT.glob("*.nbt")))
