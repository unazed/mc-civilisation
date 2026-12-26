"""The Roads More Travelled's worn grass and dirt, out of whatever textures the game has on.

Its own are pictures of vanilla's grass with holes in them, which no resource pack's grass goes with.
These models have no picture: the top is pieces of the pack's own grass and its own dirt side by side
(or coarse dirt and dirt), never one over the other, which flickers. Its connected textures carry
through too (client/WornGround). Writes
src/main/resources/assets/trmt/models/block; run from the repository: python tools/textures/worn.py
"""
import json
import os
import random

OUT = "src/main/resources/assets/trmt/models/block"
# How much of the top is worn through at each stage.
GRASS = [0.08, 0.22, 0.40, 0.60, 0.80]
DIRT = [0.25, 0.50, 0.78]


def field(seed):
    """Smooth noise over 16 x 16 that meets itself at the edges, ranked 0 to 1: patches, not specks."""
    r = random.Random(seed)
    n = [[r.random() for _ in range(16)] for _ in range(16)]
    fine = n
    for _ in range(2):
        n = [[(2 * n[y][x] + n[y - 1][x] + n[(y + 1) % 16][x] + n[y][x - 1] + n[y][(x + 1) % 16]) / 6 for x in range(16)] for y in range(16)]
    order = sorted(((n[y][x] + 0.06 * fine[y][x], x, y) for y in range(16) for x in range(16)))
    rank = [[0.0] * 16 for _ in range(16)]
    for i, (_, x, y) in enumerate(order):
        rank[y][x] = (i + 0.5) / 256
    return rank


def pieces(on):
    """The cells that are on, as few rectangles as go in one pass: (x0, z0, x1, z1)."""
    left, out = {(x, y) for y in range(16) for x in range(16) if on(x, y)}, []
    while left:
        x0, y0 = min(left, key=lambda c: (c[1], c[0]))
        x1 = x0
        while (x1, y0) in left:
            x1 += 1
        y1 = y0 + 1
        while all((x, y1) in left for x in range(x0, x1)):
            y1 += 1
        left -= {(x, y) for x in range(x0, x1) for y in range(y0, y1)}
        out.append((x0, y0, x1, y1))
    return out


def bed():
    """Dirt just under the top, whole: seen only in the hairlines between pieces, which would show through the world."""
    return {"from": [0, 0, 0], "to": [16, 15.9, 16], "faces": {"up": {"texture": "#dirt"}}}


def cube(faces):
    return {"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces}


def top(rects, face):
    return [{"from": [x0, 0, z0], "to": [x1, 16, z1], "faces": {"up": dict(face, cullface="up")}} for x0, z0, x1, z1 in rects]


def write(name, textures, elements):
    with open(f"{OUT}/{name}.json", "w", encoding="utf-8", newline="\n") as f:
        json.dump({"parent": "minecraft:block/block", "render_type": "minecraft:cutout_mipped", "textures": textures, "elements": elements}, f, separators=(",", ":"))
        f.write("\n")
    print(name, len(elements))


def main():
    os.makedirs(OUT, exist_ok=True)
    sides = ("north", "south", "west", "east")
    rank = field(7)
    for i, worn in enumerate(GRASS):
        base = {"down": {"texture": "#dirt", "cullface": "down"}}
        base.update({s: {"texture": "#side", "cullface": s} for s in sides})
        write(f"eroded_grass_block_s{i}",
              {"dirt": "minecraft:block/dirt", "particle": "minecraft:block/dirt", "side": "minecraft:block/grass_block_side",
               "overlay": "minecraft:block/grass_block_side_overlay", "top": "minecraft:block/grass_block_top"},
              [cube(base), cube({s: {"texture": "#overlay", "tintindex": 0, "cullface": s} for s in sides}), bed()]
              + top(pieces(lambda x, y: rank[y][x] >= worn), {"texture": "#top", "tintindex": 0})
              + top(pieces(lambda x, y: rank[y][x] < worn), {"texture": "#dirt"}))
    rank = field(11)
    for i, worn in enumerate(DIRT, 1):
        write(f"eroded_dirt_s{i}",
              {"dirt": "minecraft:block/dirt", "particle": "minecraft:block/dirt", "coarse": "minecraft:block/coarse_dirt"},
              [cube({s: {"texture": "#dirt", "cullface": s} for s in sides + ("down",)}), bed()]
              + top(pieces(lambda x, y: rank[y][x] < worn), {"texture": "#coarse"})
              + top(pieces(lambda x, y: rank[y][x] >= worn), {"texture": "#dirt"}))


if __name__ == "__main__":
    main()
