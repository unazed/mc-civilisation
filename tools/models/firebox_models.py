"""
The firebox's joined model (heat.md, Grates): fireboxes side by side in a layer read as one brick box
with one outline round the outside and a fire door on every block's front.

Each face is cut into pieces sampled from the textures (tools/textures/firebox.py keeps to the
layout): a side face is a 12-px middle (the door on the block's front) and two 2-px strips, each
from firebox_side (edged) where nothing joins on that side or firebox_side_mid (plain) where a
firebox does; the top is a 12-px middle, four 2-px edges and four corners the same way from
firebox_top and firebox_top_mid. A side joined to another firebox shows no face at all. Pieces are
drawn for the north side and turned by the blockstate's y rotation.

Run from the repo root: python tools/models/firebox_models.py
"""
import json
import os

ROOT = "src/main/resources/assets/concord"
MODELS = os.path.join(ROOT, "models/block")
DIRS = ["north", "east", "south", "west"]  # y = 90 turns each into the next
CORNERS = ["ne", "se", "sw", "nw"]  # the corner between each side and the next


def turn(d, k):
    return DIRS[(DIRS.index(d) + k) % 4]


def write(path, data):
    with open(path, "w", encoding="utf-8", newline="") as f:
        f.write(json.dumps(data, indent=2) + "\n")


def model(name, texture, frm, to, face, uv, cull):
    write(os.path.join(MODELS, name + ".json"), {
        "ambientocclusion": True,
        "textures": {"particle": "concord:block/firebox_side", "t": "concord:block/" + texture},
        "elements": [{"from": frm, "to": to, "faces": {face: {"texture": "#t", "uv": uv, "cullface": cull}}}],
    })


def models():
    # The north face, seen from the north: u 0 is its east end (x 16), u 16 its west end (x 0).
    model("firebox_part_side", "firebox_side", [2, 0, 0], [14, 16, 16], "north", [2, 0, 14, 16], "north")
    model("firebox_part_door", "firebox_front", [2, 0, 0], [14, 16, 16], "north", [2, 0, 14, 16], "north")
    model("firebox_part_door_on", "firebox_front_on", [2, 0, 0], [14, 16, 16], "north", [2, 0, 14, 16], "north")
    for kind, tex in (("edge", "firebox_side"), ("joined", "firebox_side_mid")):
        model(f"firebox_part_east_{kind}", tex, [14, 0, 0], [16, 16, 16], "north", [0, 0, 2, 16], "north")
        model(f"firebox_part_west_{kind}", tex, [0, 0, 0], [2, 16, 16], "north", [14, 0, 16, 16], "north")
    # The top, u along x and v along z (north at the top of the texture).
    model("firebox_part_top", "firebox_top", [2, 0, 2], [14, 16, 14], "up", [2, 2, 14, 14], "up")
    for kind, tex in (("edge", "firebox_top"), ("joined", "firebox_top_mid")):
        model(f"firebox_part_top_north_{kind}", tex, [2, 0, 0], [14, 16, 2], "up", [2, 0, 14, 2], "up")
        model(f"firebox_part_top_corner_{kind}", tex, [14, 0, 0], [16, 16, 2], "up", [14, 0, 16, 2], "up")
    model("firebox_part_bottom", "firebox_bottom", [0, 0, 0], [16, 16, 16], "down", [0, 0, 16, 16], "down")


def part(name, when, k):
    out = {"apply": {"model": "concord:block/" + name}}
    if k:
        out["apply"]["y"] = 90 * k
    if when:
        out["when"] = when
    return out


def blockstate():
    parts = [part("firebox_part_bottom", None, 0), part("firebox_part_top", None, 0)]
    for k in range(4):
        side, east, west = turn("north", k), turn("east", k), turn("west", k)
        # The face on this side, there only where no firebox joins it.
        parts.append(part("firebox_part_side", {side: "false", "facing": "|".join(d for d in DIRS if d != side)}, k))
        parts.append(part("firebox_part_door", {side: "false", "facing": side, "lit": "false"}, k))
        parts.append(part("firebox_part_door_on", {side: "false", "facing": side, "lit": "true"}, k))
        for strip, beside in (("east", east), ("west", west)):
            parts.append(part(f"firebox_part_{strip}_edge", {side: "false", beside: "false"}, k))
            parts.append(part(f"firebox_part_{strip}_joined", {side: "false", beside: "true"}, k))
        # The top's edge on this side, and its corner between this side and the next.
        parts.append(part("firebox_part_top_north_edge", {side: "false"}, k))
        parts.append(part("firebox_part_top_north_joined", {side: "true"}, k))
        # Plain only with fireboxes on both sides and the diagonal; else the ring (an L's inside corner turns it).
        corner = CORNERS[k]
        parts.append(part("firebox_part_top_corner_edge", {"OR": [{side: "false"}, {east: "false"}, {corner: "false"}]}, k))
        parts.append(part("firebox_part_top_corner_joined", {side: "true", east: "true", corner: "true"}, k))
    write(os.path.join(ROOT, "blockstates/firebox.json"), {"multipart": parts})


def item():
    # The item, and anything that wants the whole block at once: a lone firebox, its door north.
    write(os.path.join(MODELS, "firebox.json"), {
        "parent": "minecraft:block/orientable_with_bottom",
        "textures": {"top": "concord:block/firebox_top", "bottom": "concord:block/firebox_bottom",
                     "side": "concord:block/firebox_side", "front": "concord:block/firebox_front"},
    })


if __name__ == "__main__":
    models()
    blockstate()
    item()
    old = os.path.join(MODELS, "firebox_on.json")
    if os.path.exists(old):
        os.remove(old)
