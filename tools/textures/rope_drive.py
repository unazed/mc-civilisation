"""The rope drive: a grooved wooden pulley on a shaft, and the hemp rope that runs between two.

python tools/textures/rope_drive.py <dir>   writes
  rope_pulley_face.png, rope_pulley_side.png, rope_pulley_groove.png   (block: the pulley's rotor)
  rope_pulley_rotor.json                                                (its model, built from the same circles)
  rope.png                                                              (entity: the drive rope, tiles along v)
  rope_pulley.png, drive_rope.png                                       (item icons)
  _rope_drive.png                                                       (8x sheet; the model ray traced, needs numpy)
Copy the block PNGs to textures/block, rope.png to textures/entity, the icons to textures/item and the
model to models/block.

The rotor is modelled along Y and turned by KineticRenderer, like the cogwheels. Every face reads its
texture in block space (vanilla's own default uv), so the face texture is the pulley seen from above
and the side texture's rows are heights: row 5 and 10 the hub's sides, 6 and 9 the flanges' rims,
7 and 8 the groove. The disc is 14 px across (radius 7) and 4 px thick (y 6 to 10); the groove is
its middle 2 px, set in 1 px; a round hub stands 1 px proud of each face. Light on the turning part
is round the middle, not from one side, so it doesn't spin with the wheel.
"""
import json
import math
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gears import WOOD, EDGE, IRON  # noqa: E402  the kinetic parts' spruce ramp

N = 16
C = 8.0  # the middle of the block, in pixels
# Hemp, dark to light: the gaps between strands, the strands' shade, body, lit side and highlight.
HEMP = [(0x4e, 0x38, 0x1e), (0x7c, 0x5e, 0x36), (0x9c, 0x7c, 0x4c), (0xb8, 0x98, 0x62), (0xd2, 0xb4, 0x7e)]


# ---- shapes: pixel circles, shared by the textures and the model ----

def circle(r):
    """Half-widths of a pixel circle by row out from the middle (pixel centres within r)."""
    rows = []
    for i in range(N // 2):
        y = i + 0.5
        if y > r:
            break
        rows.append(int(math.sqrt(max(0.0, r * r - y * y)) + 0.5))
    return [h for h in rows if h > 0]


def erode(rows):
    """The circle set in by 1 px all round: a pixel stays if its four neighbours are in."""
    out = []
    for i, h in enumerate(rows):
        nxt = rows[i + 1] if i + 1 < len(rows) else 0
        w = min(h - 1, nxt)
        if w <= 0:
            break
        out.append(w)
    return out


def inside(rows, x, z):
    """Whether pixel (x, z) is in the circle."""
    i = int(abs(z + 0.5 - C))
    return i < len(rows) and abs(x + 0.5 - C) < rows[i]


RIM = circle(7)          # the flanges: [7, 7, 7, 6, 5, 4, 3], 14 px across
GROOVE = erode(RIM)      # the bottom of the groove, 1 px in
HUB = circle(3)          # the hub: 6 px across, corners cut
FELLOE = erode(GROOVE)   # where the face's rim ends and the spokes start


def boxes(rows):
    """Overlapping boxes whose union is the circle: one per half-width, as tall as the rows that reach it."""
    out = []
    for h in sorted(set(rows), reverse=True):
        m = sum(1 for w in rows if w >= h)
        out.append((C - h, C - m, C + h, C + m))
    return out


# ---- the rotor's textures ----

def face():
    """The pulley from above: a 2 px rim, four spokes, the hub with the shaft's square through it."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = img.load()
    rnd = random.Random(31)
    for z in range(N):
        for x in range(N):
            if not inside(RIM, x, z):
                continue
            dx, dz = x + 0.5 - C, z + 0.5 - C
            if not inside(GROOVE, x, z):
                c = WOOD[4] if rnd.random() < 0.55 else WOOD[3]  # the flange's lip
            elif not inside(FELLOE, x, z):
                c = WOOD[3] if rnd.random() < 0.7 else WOOD[2]  # the rim, built of segments
            elif inside(HUB, x, z):
                edge = not all(inside(HUB, x + a, z + b) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                if 6 <= x <= 9 and 6 <= z <= 9:
                    c = WOOD[2]  # under the shaft, hidden
                else:
                    c = IRON[1] if edge else IRON[2]  # an iron band round the hub
            elif abs(dx) < 1 or abs(dz) < 1:
                c = WOOD[3] if rnd.random() < 0.6 else WOOD[2]  # a spoke
            else:
                c = WOOD[0]  # the recess between spokes
                # the rim's and spokes' shadow along the recess's outer edge
                if not inside(FELLOE, x + (1 if dx > 0 else -1), z) or not inside(FELLOE, x, z + (1 if dz > 0 else -1)):
                    c = EDGE
            px[x, z] = c + (255,)
    # joints between the rim's segments, a quarter turn apart and off the spokes
    for x, z in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px[x, z] = WOOD[1] + (255,)
    return img


def side():
    """The sides by height: rows 6 and 9 the flanges' rims, 7 and 8 the groove, 5 and 10 the hub."""
    img = Image.new('RGBA', (N, N))
    px = img.load()
    rnd = random.Random(32)
    for v in range(N):
        for u in range(N):
            if v in (6, 9):
                c = WOOD[4] if rnd.random() < 0.6 else WOOD[3]
                if rnd.random() < 0.1:
                    c = WOOD[2]  # a segment joint
            elif v == 7:
                c = EDGE if rnd.random() < 0.8 else WOOD[0]  # in the flange's shadow, deep in the V
            elif v == 8:
                c = WOOD[1] if rnd.random() < 0.75 else WOOD[0]
            elif v in (5, 10):
                c = IRON[1] if u % 4 else IRON[0]  # the hub's band, with its rivets' gaps
            else:
                c = WOOD[2] if rnd.random() < 0.7 else WOOD[rnd.choice((1, 3))]  # nothing shows here
            px[u, v] = c + (255,)
    return img


def groove():
    """The groove's walls (the flanges' inner faces): dark, worn smooth by the rope."""
    img = Image.new('RGBA', (N, N))
    px = img.load()
    rnd = random.Random(33)
    for v in range(N):
        for u in range(N):
            px[u, v] = (WOOD[1] if rnd.random() < 0.7 else WOOD[0]) + (255,)
    return img


# ---- the rotor's model ----

def uv(face_name, lo, hi):
    """Vanilla's default uv for a face: where it sits in the block."""
    (x1, y1, z1), (x2, y2, z2) = lo, hi
    return {
        'up': [x1, z1, x2, z2], 'down': [x1, 16 - z2, x2, 16 - z1],
        'north': [16 - x2, 16 - y2, 16 - x1, 16 - y1], 'south': [x1, 16 - y2, x2, 16 - y1],
        'west': [z1, 16 - y2, z2, 16 - y1], 'east': [16 - z2, 16 - y2, 16 - z1, 16 - y1],
    }[face_name]


def element(lo, hi, textures, whole=False):
    """A box; textures maps face name to texture key (faces left out aren't drawn). Whole: every face
    reads its whole texture, as the shaft's do in shaft_rotor."""
    num = lambda v: int(v) if float(v).is_integer() else v
    lo, hi = [num(v) for v in lo], [num(v) for v in hi]
    return {
        'from': lo, 'to': hi,
        'faces': {f: {'uv': [0, 0, 16, 16] if whole else [num(v) for v in uv(f, lo, hi)], 'texture': '#' + t}
                  for f, t in textures.items()},
    }


def rotor_model():
    sides = ('north', 'south', 'east', 'west')
    elements = [element((6, 0, 6), (10, 16, 10), {**{s: 'axle' for s in sides}, 'up': 'end', 'down': 'end'}, whole=True)]
    for y0, y1, outer, inner in ((6, 7, 'down', 'up'), (9, 10, 'up', 'down')):  # the two flanges
        for x1, z1, x2, z2 in boxes(RIM):
            elements.append(element((x1, y0, z1), (x2, y1, z2), {**{s: 'side' for s in sides}, outer: 'face', inner: 'groove'}))
    for x1, z1, x2, z2 in boxes(GROOVE):  # the groove's bottom: sides only, its ends are inside the flanges
        elements.append(element((x1, 7, z1), (x2, 9, z2), {s: 'side' for s in sides}))
    for x1, z1, x2, z2 in boxes(HUB):  # the hub, 1 px proud of each face
        elements.append(element((x1, 5, z1), (x2, 11, z2), {**{s: 'side' for s in sides}, 'up': 'face', 'down': 'face'}))
    return {
        'textures': {
            'axle': 'minecraft:block/stripped_oak_log',
            'end': 'minecraft:block/stripped_oak_log_top',
            'face': 'concord:block/rope_pulley_face',
            'side': 'concord:block/rope_pulley_side',
            'groove': 'concord:block/rope_pulley_groove',
            'particle': 'concord:block/rope_pulley_face',
        },
        'elements': elements,
    }


def dump(model):
    """JSON with each element on a few lines, readable in a diff."""
    lines = ['{', '  "textures": ' + json.dumps(model['textures'], indent=4).replace('\n}', '\n  }') + ',', '  "elements": [']
    for i, e in enumerate(model['elements']):
        faces = ',\n'.join(f'        "{k}": {json.dumps(v)}' for k, v in e['faces'].items())
        comma = ',' if i + 1 < len(model['elements']) else ''
        lines.append(f'    {{\n      "from": {json.dumps(e["from"])}, "to": {json.dumps(e["to"])},\n      "faces": {{\n{faces}\n      }}\n    }}{comma}')
    lines += ['  ]', '}', '']
    return '\n'.join(lines)


# ---- the rope ----

def rope():
    """Three-strand rope, laid right-handed, seen from the side: strands slant like '/'. Four 4 px columns,
    one per face of the rope's square tube; a strand goes 4 px along per face, so the lay runs on round
    the corners, and the pattern repeats every 4 rows so it tiles along v."""
    img = Image.new('RGBA', (N, N))
    px = img.load()
    rnd = random.Random(41)
    fibre = {(u, v): rnd.random() for u in range(4) for v in range(4)}
    for v in range(N):
        for u in range(N):
            phase = (u + v) % 4  # 0 the gap between strands, then the strand's lit top, body, shade
            c = [HEMP[0], HEMP[4], HEMP[3], HEMP[2]][phase]
            f = fibre[(u % 4, v % 4)]
            if phase == 2 and f < 0.3:
                c = HEMP[2]  # loose fibres dull the body
            elif phase == 1 and f < 0.25:
                c = HEMP[3]
            elif phase == 3 and f < 0.4:
                c = HEMP[1]  # the strand turning under
            px[u, v] = c + (255,)
    return img


# ---- item icons ----

def pulley_icon():
    """The pulley face on, from the same circles as the model: an outlined rim lit from the top left,
    four spokes, the hub's iron band and the shaft's square end."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = img.load()
    for y in range(N):
        for x in range(N):
            if not inside(RIM, x, y):
                continue
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            lit = -(dx + dy) / (r * math.sqrt(2))
            if not inside(GROOVE, x, y):
                col = EDGE  # the outline
            elif not inside(FELLOE, x, y):
                col = WOOD[3 + (lit > 0.3) - (lit < -0.4)]  # the rim
            elif 6 <= x <= 9 and 6 <= y <= 9:
                col = WOOD[4] if x == 6 or y == 6 else WOOD[2] if x == 9 or y == 9 else WOOD[3]  # the shaft's end
            elif inside(HUB, x, y):
                col = IRON[2] if lit > 0.3 else IRON[1]  # the hub's band
            elif abs(dx) < 1 or abs(dy) < 1:
                col = WOOD[3] if lit > -0.1 else WOOD[2]  # a spoke
            else:
                col = EDGE if lit > 0 else WOOD[0]  # the dark between spokes, in the rim's shadow at the top left
            px[x, y] = col + (255,)
    return img


def coil_icon():
    """A coil of hemp rope: two turns face on, laid like the drive rope (its strands slant across each
    turn), lit from the top left, with the end trailing out at the bottom right."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = img.load()
    c = (7.5, 7.0)
    turns = ((5.1, 7.5), (2.8, 5.1))  # each turn's inner and outer radius
    for y in range(N):
        for x in range(N):
            dx, dy = x - c[0], y - c[1]
            r = math.hypot(dx, dy)
            for r0, r1 in turns:
                if r0 <= r < r1:
                    break
            else:
                continue
            across = (r - r0) / (r1 - r0) * 3  # 0..3 across the turn
            along = (math.atan2(dy, dx) + math.pi) * (r0 + r1) / 2  # px round the turn
            phase = int(across + along) % 4
            idx = [0, 4, 3, 2][phase]
            lit = -(dx + dy) / ((r or 1) * math.sqrt(2))
            if lit < -0.3:
                idx = max(0, idx - 1)  # the side away from the light
            if r1 - r < 0.8 and lit < 0.2:
                idx = max(0, idx - 1)  # the outer edge turning away
            if r0 > 4 and r - r0 < 0.7:
                idx = min(idx, 1)  # where the outer turn lies on the inner one
            px[x, y] = HEMP[idx] + (255,)
    # the end, trailing out of the bottom right with a frayed tip
    for x, y in ((12, 12), (13, 13), (14, 14)):
        px[x, y] = HEMP[3] + (255,)
        px[x - 1, y + 1] = HEMP[1] + (255,)
    px[13, 13] = HEMP[0] + (255,)
    px[15, 15] = HEMP[4] + (255,)
    px[15, 14] = HEMP[3] + (255,)
    px[14, 15] = HEMP[2] + (255,)
    return img


# ---- the sheet ----

def main(out):
    os.makedirs(out, exist_ok=True)
    tex = {'face': face(), 'side': side(), 'groove': groove()}
    for k, img in tex.items():
        img.save(os.path.join(out, f'rope_pulley_{k}.png'))
    model = rotor_model()
    with open(os.path.join(out, 'rope_pulley_rotor.json'), 'w', newline='\n') as fh:
        fh.write(dump(model))
    rp = rope()
    rp.save(os.path.join(out, 'rope.png'))
    icons = {'rope_pulley': pulley_icon(), 'drive_rope': coil_icon()}
    for k, img in icons.items():
        img.save(os.path.join(out, k + '.png'))

    k = 8
    flat = list(tex.values()) + [rp] + list(icons.values())
    # the rope tiled three times down, to see the seams
    tall = Image.new('RGBA', (N, N * 3))
    for i in range(3):
        tall.paste(rp, (0, i * N))
    views = None
    try:
        from blocks import render_model
        tx = {'face': tex['face'], 'side': tex['side'], 'groove': tex['groove']}
        tx['axle'] = tx['end'] = Image.new('RGBA', (N, N), (0xb0, 0x90, 0x5c, 255))  # stand-in for vanilla's log
        views = [render_model(model, tx, v, 14) for v in ((1, 1.1, -1), (-1.2, 0.7, 1), (0.3, 3.0, -0.4), (1, 0.05, 0.02))]
    except ImportError:
        pass
    W = 8 + len(flat) * (N * k + 8) + N * k // 2 + 8
    H = 8 + N * k + 8 + (max(v.height for v in views) + 8 if views else 0)
    sheet = Image.new('RGBA', (max(W, sum(v.width + 8 for v in views or []) + 8), max(H, N * 3 * k // 2 + 16)), (0x8b, 0x8b, 0x8b, 255))
    x = 8
    for img in flat:
        sheet.alpha_composite(img.resize((N * k, N * k), Image.NEAREST), (x, 8))
        x += N * k + 8
    sheet.alpha_composite(tall.resize((N * k // 2, N * 3 * k // 2), Image.NEAREST), (x, 8))
    if views:
        x, y = 8, 8 + N * k + 8
        for v in views:
            sheet.alpha_composite(v, (x, y))
            x += v.width + 8
    sheet.save(os.path.join(out, '_rope_drive.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
