"""The joinery tier of the kinetic parts: an iron-bound dark oak shaft, clasp-arm cogwheels with cherry
teeth, a clasp-arm rope pulley and a framed dark oak gearbox.

python tools/textures/joinery.py <dir>   writes
  joinery_cog_face.png, joinery_large_cog_face.png, joinery_cog_side.png,
  joinery_cog_teeth.png, joinery_hoop.png                                    (block: the rotors)
  joinery_gearbox_side.png, joinery_gearbox_end.png                          (block: the gearbox)
  joinery_rope_pulley_face.png, joinery_rope_pulley_side.png,
  joinery_rope_pulley_groove.png                                             (block: the rope pulley)
  joinery_shaft_rotor.json, joinery_cogwheel_rotor.json,
  joinery_large_cogwheel_rotor.json, joinery_rope_pulley_rotor.json          (the rotors' models)
  joinery_shaft.json, joinery_cogwheel.json, joinery_large_cogwheel.json,
  joinery_rope_pulley.json, joinery_gearbox.json                             (block models)
  item/joinery_*.json                                                        (item models)
  joinery_shaft_item.png, joinery_cogwheel_item.png,
  joinery_large_cogwheel_item.png, joinery_rope_pulley_item.png              (icons: copy without _item)
  _joinery.png, _joinery_rope_pulley.png                                     (8x sheets, need numpy)
Copy the block PNGs to textures/block, the icons to textures/item, the models to models/block and
models/item.

The rotors are built along Y like the plain ones and turned by KineticRenderer. The teeth are the
plain rotors' tooth bars, copied from their models, so they mesh with plain cogs and the half-tooth
offset holds. The body stays inside the plain disc (y 6 to 10) but is round, built of stepped boxes,
so all its teeth show. Four clasp arms stand 0.5 px proud of each face, crossing in a square round
the shaft. The shaft is vanilla's stripped dark oak with two iron hoops 0.5 px proud, 8 px apart so
they stay evenly spaced down a line of shafts.

The body's faces read their texture by where they sit, seen from above (the small cog's texture is
the block, the large one's 32 x 32 covers x and z from -8 to 24). The side texture's rows are heights:
6 to 9 the body's edge, 5 and 10 the arms' sides. Teeth read a small atlas: their top along the top
two rows, their sides the next three, the tip's end grain below. No light from one side on anything
that turns.

The rope pulley is the plain pulley's disc, groove and hub (rope_drive.py's circles, so the rope sits
the same) in dark oak, the hub banded in iron, with 1 px clasp arms 0.5 px proud of each face making a
# round the hub, and the joinery shaft through it. Its textures are laid out as the plain pulley's.

The sheets ray trace the models (with vanilla's textures when the Minecraft resources jar is in
build/moddev/artifacts, flat stand-ins otherwise), the plain parts beside the joinery ones; the
pulley's sheet also turns both pulleys along x with a stand-in rope at its radius.
"""
import glob
import io
import json
import math
import os
import random
import sys
import zipfile

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gears import EDGE  # noqa: E402  the kinetic icons' outline
from blocks import DARKWOOD, IRON, SHADE, hexc  # noqa: E402  the shared dark oak and iron
import rope_drive as rd  # noqa: E402  the plain pulley's circles

N = 16
C = 8.0
CHERRY = [hexc(c) for c in ('#8a4c48', '#b46e68', '#d08c85', '#e2aca5', '#efcbc5')]  # vanilla cherry's pink
BORE = hexc('#140d08')
HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord')


def px_set(img, x, y, c):
    if 0 <= x < img.width and 0 <= y < img.height:
        img.putpixel((x, y), c + (255,) if len(c) == 3 else c)


# ---- shapes ----

def circle(r):
    """Half-widths of a pixel circle by row out from the middle (pixel centres within r)."""
    rows, i = [], 0
    while i + 0.5 < r:
        h = int(math.sqrt(r * r - (i + 0.5) ** 2) + 0.5)
        if h <= 0:
            break
        rows.append(h)
        i += 1
    return rows


def inside(rows, x, z):
    i = int(abs(z + 0.5 - C))
    return i < len(rows) and abs(x + 0.5 - C) < rows[i]


def boxes(rows):
    """Overlapping boxes whose union is the circle."""
    out = []
    for h in sorted(set(rows), reverse=True):
        m = sum(1 for w in rows if w >= h)
        out.append((C - h, C - m, C + h, C + m))
    return out


# Each cog: its body's circle, where the rim's inside starts, and the texture's frame (origin, span).
SMALL = {'body': circle(6), 'rim': circle(4.6), 'o': 0, 'S': 16, 'felloes': 4}
LARGE = {'body': circle(12), 'rim': circle(9.6), 'o': -8, 'S': 32, 'felloes': 6}
ARM = (2, 4)  # the clasp arms lie 2 to 4 px either side of the middle, a 4 px square for the shaft


# ---- textures ----

def cog_face(g, seed):
    """The cog from above: the rim of felloes, the clasp arms crossing round the shaft, dark between."""
    S, o = g['S'], g['o']
    img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    rnd = random.Random(seed)
    a0, a1 = ARM

    def what(x, z):
        if not inside(g['body'], x, z):
            return None
        dx, dz = x + 0.5 - C, z + 0.5 - C
        ax, az = abs(dx), abs(dz)
        if not inside(g['rim'], x, z):
            return 'rim'
        if ax < a0 and az < a0:
            return 'shaft'
        if a0 <= az < a1:
            return 'armx'  # an arm along x: these lie on top where the arms cross
        if a0 <= ax < a1:
            return 'armz'
        if ax < a0 or az < a0:
            return 'gap'  # between a pair of arms: packed with a filler, set back
        return 'window'

    grid = {(x, z): what(x + o, z + o) for z in range(S) for x in range(S)}
    for (x, z), w in grid.items():
        if w is None:
            continue
        X, Z = x + o, z + o
        dx, dz = X + 0.5 - C, Z + 0.5 - C
        n = [grid.get((x + a, z + b)) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))]
        if w == 'rim':
            ang = math.atan2(dz, dx) / (2 * math.pi) * g['felloes'] + 0.25
            joint = abs(ang - round(ang)) * 2 * math.pi * math.hypot(dx, dz) / g['felloes'] < 0.55
            if joint:
                c = DARKWOOD[1]  # where two felloes meet
            elif None in n:
                c = DARKWOOD[1]  # the rim's outer arris
            elif 'window' in n or 'gap' in n:
                c = DARKWOOD[3]  # the rim's inner lip
            else:
                c = DARKWOOD[2] if rnd.random() < 0.75 else DARKWOOD[3]
        elif w == 'shaft':
            c = DARKWOOD[2]
        elif w in ('armx', 'armz'):
            # grain along the arm: the column nearer the shaft lighter
            across = abs(dz) if w == 'armx' else abs(dx)
            c = DARKWOOD[4] if across < a0 + 1 else DARKWOOD[3]
            if rnd.random() < 0.12:
                c = DARKWOOD[3]
        elif w == 'gap':
            c = DARKWOOD[1]
        else:
            c = EDGE if any(m in ('armx', 'armz', 'rim') for m in n) else DARKWOOD[0]  # in the shadow of what's round it
        px_set(img, x, z, c)
    return img


def cog_side():
    """The body's edge by height: rows 6 and 9 its arrises, 7 and 8 the felloes' face; 5 and 10 the arms."""
    img = Image.new('RGBA', (N, N))
    rnd = random.Random(52)
    for v in range(N):
        for u in range(N):
            if v in (6, 9):
                c = DARKWOOD[4] if rnd.random() < 0.6 else DARKWOOD[3]
            elif v in (7, 8):
                c = DARKWOOD[2] if rnd.random() < 0.85 else DARKWOOD[1]
                if u % 8 == 5:
                    c = DARKWOOD[0]  # a joint between felloes
            elif v in (5, 10):
                c = DARKWOOD[3]
            else:
                c = DARKWOOD[2]
            px_set(img, u, v, c)
    return img


def cog_teeth():
    """Cherry teeth, an atlas: rows 0-1 a tooth's top (u along the bar, the tips at either end),
    rows 2-4 its sides, and its end grain at (0..2, 5..8)."""
    img = Image.new('RGBA', (N, N))
    rnd = random.Random(53)
    for v in range(N):
        for u in range(N):
            tip = u in (0, 15)
            if v < 2:
                c = CHERRY[4] if tip else (CHERRY[3] if rnd.random() < 0.7 else CHERRY[4])
            elif v < 5:
                c = [CHERRY[3], CHERRY[2], CHERRY[2]][v - 2]
                if tip:
                    c = CHERRY[3]
                elif rnd.random() < 0.2:
                    c = CHERRY[1] if v == 4 else CHERRY[3]
            else:
                c = CHERRY[2]
            px_set(img, u, v, c)
    for u, v, c in ((0, 5, CHERRY[2]), (1, 5, CHERRY[3]), (0, 6, CHERRY[1]), (1, 6, CHERRY[2]),
                    (0, 7, CHERRY[1]), (1, 7, CHERRY[1])):
        px_set(img, u, v, c)  # end grain: rings round a heart, darker than the faces
    return img


def hoop():
    """Wrought iron for the shaft's hoops: row 0 the hoop's outside (rivet heads now and then),
    the rest its flat faces."""
    img = Image.new('RGBA', (N, N))
    for v in range(N):
        for u in range(N):
            if v == 0:
                c = IRON[3] if u % 5 == 2 else IRON[2]
            else:
                c = IRON[1] if (u + v) % 3 else IRON[0]
            px_set(img, u, v, c)
    return img


def gearbox(end, bearing=True):
    """A dark oak frame round a sunk panel of boards (upright on the sides, across on the ends), a
    cherry bearing round the bore in the middle (unless bearing is false: the step-up gearbox's long
    sides), and iron straps over the corners. Lit from the top left."""
    img = Image.new('RGBA', (N, N))
    rnd = random.Random(61 + end)
    for y in range(N):
        for x in range(N):
            frame = x < 2 or x > 13 or y < 2 or y > 13
            if frame:
                post = x < 2 or x > 13  # the posts run through, the rails butt into them
                c = DARKWOOD[3] if rnd.random() < 0.75 else DARKWOOD[rnd.choice((2, 4))]
                if x == 0 or y == 0:
                    c = DARKWOOD[4]  # the lit outer arris
                elif x == 15 or y == 15:
                    c = DARKWOOD[1]
                if not post and x in (2, 13):
                    c = DARKWOOD[1]  # the rail's end against the post
                if x in (1, 14) and 2 <= y <= 13 or y in (1, 14) and 2 <= x <= 13:
                    # the inner arris: lit on the bottom and right (it faces the light across the panel)
                    c = DARKWOOD[4] if x == 14 or y == 14 else DARKWOOD[2]
            else:
                # boards 3 px wide, a dark seam on each one's far side
                k = (y if end else x) - 2
                c = DARKWOOD[2] if rnd.random() < 0.75 else DARKWOOD[rnd.choice((1, 3))]
                if k % 3 == 2:
                    c = DARKWOOD[1]
                if x == 2 or y == 2:
                    c = DARKWOOD[0]  # in the frame's shadow
            px_set(img, x, y, c)
    # The bearing: a round dark oak block, a cherry bush 1 px round the bore, the bore the shaft's square.
    for y in range(3, 13) if bearing else ():
        for x in range(3, 13):
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            if r > 4.6:
                continue
            lit = -(dx + dy) / (r * math.sqrt(2))
            if 6 <= x <= 9 and 6 <= y <= 9:
                c = DARKWOOD[0] if x == 9 or y == 9 else BORE  # the bore's far wall catches a little light
            elif 5 <= x <= 10 and 5 <= y <= 10:
                c = CHERRY[3] if x == 5 or y == 5 else CHERRY[1] if x == 10 or y == 10 else CHERRY[2]
            elif r > 3.7:
                c = DARKWOOD[4] if lit > 0.3 else DARKWOOD[1] if lit < -0.3 else DARKWOOD[2]  # its edge
            else:
                c = DARKWOOD[3]
            px_set(img, x, y, c)
    # Iron straps over the corners: an L 5 px each way on the frame, a rivet at each end and the corner.
    for cx, cy, sx, sy in ((0, 0, 1, 1), (15, 0, -1, 1), (0, 15, 1, -1), (15, 15, -1, -1)):
        for i in range(5):
            px_set(img, cx + sx * i, cy, IRON[2] if cy == 0 else IRON[1])
            px_set(img, cx, cy + sy * i, IRON[2] if cx == 0 else IRON[1])
            # its shadow on the frame, below and right of a lit strap
            if cy == 0 and i:
                px_set(img, cx + sx * i, cy + 1, DARKWOOD[1])
            if cx == 0 and i:
                px_set(img, cx + 1, cy + sy * i, DARKWOOD[1])
        px_set(img, cx, cy, IRON[1])
        for x, y in ((cx + sx * 4, cy), (cx, cy + sy * 4), (cx + sx, cy + sy)):
            px_set(img, x, y, IRON[3])
        px_set(img, cx + sx, cy + sy, IRON[2])
    return img


# ---- models ----

def num(v):
    v = round(v, 4)
    return int(v) if float(v).is_integer() else v


def box_uv(face, lo, hi, o=0, S=16, rows=False):
    """A face's uv as it sits in the texture's frame (origin o, span S, seen from above). With rows,
    v is the height in the block, as the side texture is laid out."""
    k = 16 / S
    U = lambda c: (c - o) * k
    F = lambda c: (o + S - c) * k
    (x1, y1, z1), (x2, y2, z2) = lo, hi
    vy = [16 - y2, 16 - y1]
    return [num(t) for t in {
        'up': [U(x1), U(z1), U(x2), U(z2)], 'down': [U(x1), F(z2), U(x2), F(z1)],
        'north': [F(x2), vy[0], F(x1), vy[1]], 'south': [U(x1), vy[0], U(x2), vy[1]],
        'west': [U(z1), vy[0], U(z2), vy[1]], 'east': [F(z2), vy[0], F(z1), vy[1]],
    }[face]]


def el(lo, hi, faces, rotation=None):
    e = {'from': [num(v) for v in lo], 'to': [num(v) for v in hi], 'faces': faces}
    if rotation:
        e['rotation'] = rotation
    return e


SIDES = ('north', 'south', 'east', 'west')


def shaft_elements():
    """The plain shaft's box in dark oak, and two iron hoops 0.5 px proud, 1 px wide, 8 px apart."""
    whole = [0, 0, 16, 16]
    out = [el((6, 0, 6), (10, 16, 10), {**{s: {'uv': whole, 'texture': '#axle'} for s in SIDES},
                                         'up': {'uv': whole, 'texture': '#end'}, 'down': {'uv': whole, 'texture': '#end'}})]
    for i, y in enumerate((3.5, 11.5)):
        faces = {s: {'uv': [num(j * 5 % 15), 0, num(j * 5 % 15 + 5), 1], 'texture': '#hoop'} for j, s in enumerate(SIDES, i)}
        faces['up'] = faces['down'] = {'uv': [0, 2, 5, 7], 'texture': '#hoop'}
        out.append(el((5.5, y, 5.5), (10.5, y + 1, 10.5), dict(faces)))
    return out


def teeth_from(plain):
    """The plain rotor's tooth bars, the same boxes and turns, textured as cherry."""
    out = []
    for e in plain['elements']:
        if not any(f['texture'] == '#teeth' for f in e['faces'].values()):
            continue
        (x1, y1, z1), (x2, y2, z2) = e['from'], e['to']
        along_x = (x2 - x1) > (z2 - z1)
        top = {'uv': [0, 0, 16, 2], 'texture': '#teeth'}
        if not along_x:
            top = {**top, 'rotation': 90}
        side = {'uv': [0, 2, 16, 5], 'texture': '#teeth'}
        tip = {'uv': [0, 5, 2, 8], 'texture': '#teeth'}
        faces = {'up': top, 'down': top}
        for s in SIDES:
            long_side = (s in ('north', 'south')) == along_x
            faces[s] = side if long_side else tip
        out.append(el(e['from'], e['to'], faces, e.get('rotation')))
    return out


def cog_model(g, plain, face_tex):
    o, S = g['o'], g['S']
    elements = shaft_elements()
    for x1, z1, x2, z2 in boxes(g['body']):
        lo, hi = (x1, 6, z1), (x2, 10, z2)
        faces = {f: {'uv': box_uv(f, lo, hi, o, S), 'texture': '#face'} for f in ('up', 'down')}
        faces.update({s: {'uv': box_uv(s, lo, hi, o, S), 'texture': '#side'} for s in SIDES})
        elements.append(el(lo, hi, faces))
    # The clasp arms, 0.5 px proud, as far as the rim's inside.
    reach = g['rim'][ARM[1] - 1]  # the rim's half-width at the arms' outer row
    a0, a1 = ARM
    for lo, hi in (((C - reach, 5.5, C - a1), (C + reach, 10.5, C - a0)), ((C - reach, 5.5, C + a0), (C + reach, 10.5, C + a1)),
                   ((C - a1, 5.5, C - reach), (C - a0, 10.5, C + reach)), ((C + a0, 5.5, C - reach), (C + a1, 10.5, C + reach))):
        faces = {f: {'uv': box_uv(f, lo, hi, o, S), 'texture': '#face'} for f in ('up', 'down')}
        faces.update({s: {'uv': box_uv(s, lo, hi, o, S), 'texture': '#side'} for s in SIDES})
        elements.append(el(lo, hi, faces))
    elements += teeth_from(plain)
    return {
        'textures': {
            'axle': 'minecraft:block/stripped_dark_oak_log', 'end': 'minecraft:block/stripped_dark_oak_log_top',
            'hoop': 'concord:block/joinery_hoop', 'face': 'concord:block/' + face_tex,
            'side': 'concord:block/joinery_cog_side', 'teeth': 'concord:block/joinery_cog_teeth',
            'particle': 'minecraft:block/dark_oak_planks',
        },
        'elements': elements,
    }


def shaft_model():
    return {
        'textures': {'axle': 'minecraft:block/stripped_dark_oak_log', 'end': 'minecraft:block/stripped_dark_oak_log_top',
                     'hoop': 'concord:block/joinery_hoop', 'particle': 'minecraft:block/stripped_dark_oak_log'},
        'elements': shaft_elements(),
    }


def dump(model):
    """JSON with each element on a few lines, readable in a diff."""
    lines = ['{', '  "textures": ' + json.dumps(model['textures'], indent=4).replace('\n}', '\n  }') + ',', '  "elements": [']
    for i, e in enumerate(model['elements']):
        faces = ',\n'.join(f'        "{k}": {json.dumps(v)}' for k, v in e['faces'].items())
        rot = f',\n      "rotation": {json.dumps(e["rotation"])}' if 'rotation' in e else ''
        comma = ',' if i + 1 < len(model['elements']) else ''
        lines.append(f'    {{\n      "from": {json.dumps(e["from"])}, "to": {json.dumps(e["to"])},\n'
                     f'      "faces": {{\n{faces}\n      }}{rot}\n    }}{comma}')
    lines += ['  ]', '}', '']
    return '\n'.join(lines)


def plain_rotor(name):
    with open(os.path.join(ASSETS, 'models', 'block', name + '.json')) as fh:
        return json.load(fh)


# ---- item icons ----

def cog_icon(teeth, body, tip, width, arm, rim):
    """Face on, lit from the top left: cherry teeth with an outline, a dark oak rim, the clasp arms
    crossing round the shaft's square end, dark between."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    c, n = 7.5, 4

    def part(x, y):
        dx, dy = x - c, y - c
        r = math.hypot(dx, dy)
        if r <= body:
            return 1
        if r <= tip:
            a = math.atan2(dy, dx)
            k = round(a / (math.pi * 2 / teeth))
            off = abs(math.remainder(a - k * math.pi * 2 / teeth, math.pi * 2))
            if math.sin(off) * r < width:
                return 2
        return 0

    grid = {}
    for y in range(N):
        for x in range(N):
            hits = [part(x + (i + 0.5) / n - 0.5, y + (j + 0.5) / n - 0.5) for i in range(n) for j in range(n)]
            if sum(h > 0 for h in hits) < n * n / 2:
                grid[(x, y)] = 0
            else:
                grid[(x, y)] = 1 if sum(h == 1 for h in hits) >= sum(h == 2 for h in hits) else 2
    for (x, y), v in grid.items():
        if not v:
            continue
        dx, dy = x - c, y - c
        r = math.hypot(dx, dy) or 1
        lit = -(dx + dy) / (r * math.sqrt(2))
        out = any(grid.get((x + a, y + b), 0) == 0 for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        ax, ay = abs(dx), abs(dy)
        if v == 2:
            col = CHERRY[1] if out and lit < -0.3 else CHERRY[3 + (lit > 0.3) - (lit < -0.3)]
        elif out:
            col = EDGE
        elif r > rim:
            col = DARKWOOD[2 + (lit > 0.3) - (lit < -0.3)]  # the rim
        elif ax < arm[0] and ay < arm[0]:
            col = IRON[2] if dx < 0 and dy < 0 else IRON[1]  # the shaft's end, hooped
        elif arm[0] <= ay < arm[1] or arm[0] <= ax < arm[1]:
            col = DARKWOOD[4]  # a clasp arm
        else:
            col = DARKWOOD[0]  # between the arms
        img.putpixel((x, y), col + (255,))
    return img


def shaft_icon():
    """The shaft on a slant like the plain one's, in dark oak with two iron hoops standing proud."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for i in range(1, 15):
        x, y = i, 15 - i
        for o, col in ((-1, EDGE), (0, DARKWOOD[4]), (1, DARKWOOD[3]), (2, EDGE)):
            yy = y + o - 1
            if 0 <= yy < 16:
                img.putpixel((x, yy), col + (255,))
        if i % 4 == 2:
            img.putpixel((x, y - 1), hexc('#7e6044') + (255,))
    img.putpixel((1, 14), EDGE + (255,)); img.putpixel((2, 14), EDGE + (255,))
    img.putpixel((14, 0), EDGE + (255,)); img.putpixel((13, 0), EDGE + (255,))
    for i in (4, 11):
        x, y = i, 15 - i
        for o, col in ((-2, EDGE), (-1, IRON[3]), (0, IRON[2]), (1, IRON[1]), (2, IRON[0]), (3, EDGE)):
            yy = y + o - 1
            if 0 <= yy < 16:
                img.putpixel((x, yy), col + (255,))
    return img


# ---- the rope pulley ----
# Its disc, groove and hub are the plain pulley's circles (rope_drive.py), so the rope sits the same.

PULLEY_ARM = (2, 3)  # the clasp arms, 1 px wide, either side of the shaft


def pulley_part(x, z, arm=PULLEY_ARM):
    """What the pulley's face shows at pixel (x, z), seen from above."""
    if not rd.inside(rd.RIM, x, z):
        return None
    if not rd.inside(rd.GROOVE, x, z):
        return 'lip'  # the flange's lip
    if not rd.inside(rd.FELLOE, x, z):
        return 'rim'
    dx, dz = x + 0.5 - C, z + 0.5 - C
    ax, az = abs(dx), abs(dz)
    if ax < 2 and az < 2:
        return 'shaft'
    if rd.inside(rd.HUB, x, z):
        return 'hub'
    a0, a1 = arm
    if a0 <= az < a1 or a0 <= ax < a1:
        return 'arm'
    return 'open'  # between the arms, or between them and the rim


def pulley_face(seed=71):
    """The pulley from above: a lip and a rim of four felloes, the clasp arms in a # round an iron-banded
    hub, dark between."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    rnd = random.Random(seed)
    grid = {(x, z): pulley_part(x, z) for z in range(N) for x in range(N)}
    for (x, z), w in grid.items():
        if w is None:
            continue
        dx, dz = x + 0.5 - C, z + 0.5 - C
        if w == 'lip':
            c = DARKWOOD[4] if rnd.random() < 0.55 else DARKWOOD[3]
        elif w == 'rim':
            ang = math.atan2(dz, dx) / (2 * math.pi) * 4 + 0.5  # joints on the diagonals, off the arms
            joint = abs(ang - round(ang)) * 2 * math.pi * math.hypot(dx, dz) / 4 < 0.55
            c = DARKWOOD[1] if joint else DARKWOOD[2] if rnd.random() < 0.7 else DARKWOOD[3]  # darker than the arms
        elif w == 'shaft':
            c = DARKWOOD[2]  # hidden under the shaft
        elif w == 'hub':
            c = IRON[3] if (dx == 0.5 or dz == 0.5) and abs(dx) + abs(dz) > 2.5 else IRON[2]  # rivets on the axes
        elif w == 'arm':
            c = DARKWOOD[4]
        else:
            c = DARKWOOD[0]  # open between the arms and the rim
        px_set(img, x, z, c)
    return img


def pulley_side():
    """The sides by height: rows 6 and 9 the flanges' rims, 7 and 8 the groove, 5 and 10 the hub's band."""
    img = Image.new('RGBA', (N, N))
    rnd = random.Random(72)
    for v in range(N):
        for u in range(N):
            if v in (6, 9):
                c = DARKWOOD[4] if rnd.random() < 0.6 else DARKWOOD[3]
                if u % 8 == 5:
                    c = DARKWOOD[2]  # a joint between felloes
            elif v == 7:
                c = DARKWOOD[0] if rnd.random() < 0.8 else DARKWOOD[1]  # in the flange's shadow, deep in the V
            elif v == 8:
                c = DARKWOOD[1] if rnd.random() < 0.75 else DARKWOOD[2]
            elif v in (5, 10):
                c = IRON[3] if u % 5 == 2 else IRON[2]  # the band, its rivets as the hoops'
            else:
                c = DARKWOOD[2]  # nothing shows here
            px_set(img, u, v, c)
    return img


def pulley_groove():
    """The groove's walls (the flanges' inner faces), worn smooth by the rope."""
    img = Image.new('RGBA', (N, N))
    rnd = random.Random(73)
    for v in range(N):
        for u in range(N):
            px_set(img, u, v, DARKWOOD[1] if rnd.random() < 0.7 else DARKWOOD[2])
    return img


def pulley_model():
    """The plain pulley's disc, groove and hub boxes, the joinery shaft through it, and the clasp arms
    0.5 px proud of each face, stopping at the hub so no face lies on another."""
    elements = shaft_elements()

    def box(lo, hi, faces):
        elements.append(el(lo, hi, {f: {'uv': box_uv(f, lo, hi), 'texture': '#' + t} for f, t in faces.items()}))
    sides = {s: 'side' for s in SIDES}
    for y0, y1, outer, inner in ((6, 7, 'down', 'up'), (9, 10, 'up', 'down')):  # the two flanges
        for x1, z1, x2, z2 in rd.boxes(rd.RIM):
            box((x1, y0, z1), (x2, y1, z2), {**sides, outer: 'face', inner: 'groove'})
    for x1, z1, x2, z2 in rd.boxes(rd.GROOVE):  # the groove's bottom
        box((x1, 7, z1), (x2, 9, z2), sides)
    for x1, z1, x2, z2 in rd.boxes(rd.HUB):  # the hub, 1 px proud of each face
        box((x1, 5, z1), (x2, 11, z2), {**sides, 'up': 'face', 'down': 'face'})
    a0, a1 = PULLEY_ARM
    for i in range(a0, a1):  # one row of each arm at a time, out from the hub to the rim
        reach = rd.FELLOE[i]
        hub = rd.HUB[i] if i < len(rd.HUB) else 0
        spans = [(C - reach, C - hub), (C + hub, C + reach)] if hub else [(C - reach, C + reach)]
        for s0, s1 in spans:
            for t0 in (C - i - 1, C + i):
                lo, hi = (s0, 5.5, t0), (s1, 10.5, t0 + 1)
                box(lo, hi, {'up': 'face', 'down': 'face', **{s: 'arm' for s in SIDES}})  # along x
                lo, hi = (t0, 5.5, s0), (t0 + 1, 10.5, s1)
                box(lo, hi, {'up': 'face', 'down': 'face', **{s: 'arm' for s in SIDES}})  # along z
    return {
        'textures': {
            'axle': 'minecraft:block/stripped_dark_oak_log', 'end': 'minecraft:block/stripped_dark_oak_log_top',
            'hoop': 'concord:block/joinery_hoop', 'face': 'concord:block/joinery_rope_pulley_face',
            'side': 'concord:block/joinery_rope_pulley_side', 'groove': 'concord:block/joinery_rope_pulley_groove',
            'arm': 'concord:block/joinery_cog_side', 'particle': 'minecraft:block/dark_oak_planks',
        },
        'elements': elements,
    }


def pulley_icon():
    """The pulley face on, lit from the top left: an outlined rim, the clasp arms, the hub's iron band
    and the shaft's square end."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y in range(N):
        for x in range(N):
            w = pulley_part(x, y)
            if w is None:
                continue
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            lit = -(dx + dy) / (r * math.sqrt(2))
            if w == 'lip':
                col = EDGE
            elif w == 'rim':
                col = DARKWOOD[2 + (lit > 0.3) - (lit < -0.4)]  # darker than the arms
            elif w == 'shaft':
                col = DARKWOOD[4] if x == 6 or y == 6 else DARKWOOD[2] if x == 9 or y == 9 else DARKWOOD[3]
            elif w == 'hub':
                col = IRON[3] if lit > 0.3 else IRON[2] if lit > -0.4 else IRON[1]
            elif w == 'arm':
                col = DARKWOOD[4] if lit > -0.2 else DARKWOOD[3]
            else:
                col = EDGE if lit > 0 else DARKWOOD[0]  # open, in the rim's shadow at the top left
            img.putpixel((x, y), col + (255,))
    return img


def pulley_sheet(out, tex, icon, model):
    """The plain pulley beside the joinery one: their textures, icons and models, and both turned along
    x with a stand-in rope at its radius (6.5 px out, 1.6 px thick) to see it sit in the groove."""
    k = 8
    plain_tex = [Image.open(os.path.join(ASSETS, 'textures', 'block', f'rope_pulley_{n}.png')).convert('RGBA')
                 for n in ('face', 'side', 'groove')]
    plain_icon = Image.open(os.path.join(ASSETS, 'textures', 'item', 'rope_pulley.png')).convert('RGBA')
    flat = []
    for p, j in zip(plain_tex + [plain_icon], list(tex.values()) + [icon]):
        flat += [p.resize((N * k, N * k), Image.NEAREST), j.resize((N * k, N * k), Image.NEAREST)]
    rows = [labelled(flat)]
    try:
        import numpy as np  # noqa: F401
    except ImportError:
        np = None
    if np is not None:
        T = resolver(tex)
        I = np.eye(3)
        plain = plain_rotor('rope_pulley_rotor')

        def shot(*a, **kw):
            im = trace(*a, **kw)
            return im.crop(im.getbbox())
        views = []
        for v in ((1, 1.1, -1), (0.3, 3.0, -0.4), (1, 0.05, 0.02)):
            views += [shot([(plain, T, (0, 0, 0), I)], view=v, k=20), shot([(model, T, (0, 0, 0), I)], view=v, k=20)]
        rows.append(labelled(views, gap=16))
        rope = {'textures': {'r': 'concord:entity/rope'}, 'elements': [el((C + 5.7, 7.2, -4), (C + 7.3, 8.8, 20),
                {f: {'uv': [0, 0, 16, 16], 'texture': '#r'} for f in ('up', 'east', 'west', 'north', 'south')})]}
        ax = rotz(-math.pi / 2)
        both = []
        for m in (plain, model):
            both.append(shot([(m, T, (0, 0, 0), ax), (rope, T, (0, 0, 0), ax)], view=(0.8, 0.7, -1), k=20))
            both.append(shot([(m, T, (0, 0, 0), ax), (rope, T, (0, 0, 0), ax)], view=(1, 0.02, 0.01), k=20))
        rows.append(labelled(both, gap=16))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_joinery_rope_pulley.png'))


# ---- the preview: a small ray tracer for models with turned elements, several in a scene ----

def roty(a):
    import numpy as np
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def rotx(a):
    import numpy as np
    c, s = math.cos(a), math.sin(a)
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def rotz(a):
    import numpy as np
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])


def trace(scene, view=(1, 1.1, -1), k=6, up=(0, 1, 0)):
    """scene: (model, textures by ref, offset in px, 3 x 3 turn about the block's middle). Orthographic,
    shaded by face name as the game does."""
    import numpy as np

    def norm(v):
        v = np.array(v, dtype=float)
        return v / np.linalg.norm(v)

    f = -norm(view)
    r = norm(np.cross(f, up))
    u = np.cross(r, f)
    cen = np.array((C, C, C))
    pts = []
    for model, _, off, M in scene:
        for e in model['elements']:
            lo, hi = np.array(e['from'], float), np.array(e['to'], float)
            ext = np.max(np.abs(np.concatenate([lo, hi]) - 8)) * 1.5
            for s in ((-1, -1, -1), (1, 1, 1), (-1, 1, -1), (1, -1, 1), (1, -1, -1), (-1, 1, 1), (1, 1, -1), (-1, -1, 1)):
                pts.append(cen + np.array(s) * ext + np.array(off))
    pts = np.array(pts)
    mid = (pts.min(0) + pts.max(0)) / 2
    xs, ys = (pts - mid) @ r, (pts - mid) @ u
    W, H = int((xs.max() - xs.min()) * k) + 2, int((ys.max() - ys.min()) * k) + 2
    SX, SY = np.meshgrid(xs.min() + (np.arange(W) + 0.5) / k, ys.max() - (np.arange(H) + 0.5) / k)
    origin = mid + SX[..., None] * r + SY[..., None] * u - 200 * f
    best = np.full((H, W), np.inf)
    out = np.zeros((H, W, 4), dtype=np.uint8)
    faces = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}
    for model, tex, off, M in scene:
        O = (origin - np.array(off) - cen) @ M + cen
        D = f @ M
        refs = model['textures']
        for e in model['elements']:
            Oe, De = O, D
            rot = e.get('rotation')
            if rot:
                R = {'x': rotx, 'y': roty, 'z': rotz}[rot['axis']](math.radians(rot['angle']))
                o = np.array(rot['origin'], float)
                Oe, De = (O - o) @ R + o, D @ R
            lo, hi = np.array(e['from'], float), np.array(e['to'], float)
            for name, face in e['faces'].items():
                axis, side = faces[name]
                if (De[axis] * (1 if side else -1)) >= 0:
                    continue
                plane = (hi if side else lo)[axis]
                t = (plane - Oe[..., axis]) / De[axis]
                p = Oe + t[..., None] * De
                a, b = [i for i in range(3) if i != axis]
                hit = (p[..., a] >= lo[a]) & (p[..., a] <= hi[a]) & (p[..., b] >= lo[b]) & (p[..., b] <= hi[b]) & (t < best)
                if not hit.any():
                    continue
                x, y, z = p[..., 0], p[..., 1], p[..., 2]
                x1, y1, z1 = lo
                x2, y2, z2 = hi
                s, w = {
                    'down': ((x - x1) / (x2 - x1), (z2 - z) / (z2 - z1)),
                    'up': ((x - x1) / (x2 - x1), (z - z1) / (z2 - z1)),
                    'north': ((x2 - x) / (x2 - x1), (y2 - y) / (y2 - y1)),
                    'south': ((x - x1) / (x2 - x1), (y2 - y) / (y2 - y1)),
                    'west': ((z - z1) / (z2 - z1), (y2 - y) / (y2 - y1)),
                    'east': ((z2 - z) / (z2 - z1), (y2 - y) / (y2 - y1)),
                }[name]
                u1, v1, u2, v2 = face.get('uv', [0, 0, 16, 16])
                turn = face.get('rotation', 0)
                if turn == 90:
                    tu, tv = u1 + w * (u2 - u1), v2 - s * (v2 - v1)
                elif turn == 180:
                    tu, tv = u2 - s * (u2 - u1), v2 - w * (v2 - v1)
                elif turn == 270:
                    tu, tv = u2 - w * (u2 - u1), v1 + s * (v2 - v1)
                else:
                    tu, tv = u1 + s * (u2 - u1), v1 + w * (v2 - v1)
                ref = face['texture'].lstrip('#')
                while refs.get(ref, '').startswith('#'):
                    ref = refs[ref].lstrip('#')
                img = np.array(tex[refs[ref]].convert('RGBA'))
                sc = img.shape[1] / 16
                iu = np.clip(np.floor(tu * sc - 1e-6 * np.sign(u2 - u1)).astype(int), math.floor(min(u1, u2) * sc), math.ceil(max(u1, u2) * sc) - 1)
                iv = np.clip(np.floor(tv * sc).astype(int), math.floor(min(v1, v2) * sc), math.ceil(max(v1, v2) * sc) - 1)
                col = img[iv, iu].astype(float)
                hit &= col[..., 3] > 0
                col[..., :3] *= SHADE[name]
                out[hit] = col[hit].astype(np.uint8)
                best[hit] = t[hit]
    return Image.fromarray(out, 'RGBA')


def vanilla():
    """Vanilla's textures from the Minecraft resources jar if it's there (only for the sheet)."""
    jars = glob.glob(os.path.join(HERE, '..', '..', 'build', 'moddev', 'artifacts', '*minecraft-resources*.jar'))
    return zipfile.ZipFile(jars[0]) if jars else None


def resolver(made):
    jar = vanilla()
    stand = {'oak': (0xb0, 0x90, 0x5c), 'spruce': (0x72, 0x54, 0x30), 'dark_oak': (0x4a, 0x34, 0x1c), 'cherry': (0xe2, 0xb0, 0xa8)}
    cache = {}

    def get(ref):
        if ref in cache:
            return cache[ref]
        ns, path = ref.split(':')
        name = path.split('/')[-1]
        if ns == 'concord':
            if name in made:
                img = made[name]
            else:
                img = Image.open(os.path.join(ASSETS, 'textures', path + '.png')).convert('RGBA')
        elif jar:
            img = Image.open(io.BytesIO(jar.read(f'assets/minecraft/textures/{path}.png'))).convert('RGBA')
        else:
            key = next((k for k in ('dark_oak', 'cherry', 'spruce', 'oak') if k in name), 'oak')
            img = Image.new('RGBA', (N, N), stand[key] + (255,))
        cache[ref] = img
        return img

    class Tex(dict):
        def __missing__(self, ref):
            return get(ref)
    return Tex()


def cube(side, end):
    """A cube_column block, for the sheet."""
    return {'textures': {'side': side, 'end': end}, 'elements': [
        el((0, 0, 0), (16, 16, 16), {**{s: {'uv': [0, 0, 16, 16], 'texture': '#side'} for s in SIDES},
                                      'up': {'uv': [0, 0, 16, 16], 'texture': '#end'}, 'down': {'uv': [0, 0, 16, 16], 'texture': '#end'}})]}


def labelled(row, gap=12):
    W = sum(v.width for v in row) + gap * (len(row) - 1)
    im = Image.new('RGBA', (W, max(v.height for v in row)), (0, 0, 0, 0))
    x = 0
    for v in row:
        im.alpha_composite(v, (x, im.height - v.height))
        x += v.width + gap
    return im


# ---- main ----

def main(out):
    os.makedirs(os.path.join(out, 'item'), exist_ok=True)
    tex = {
        'joinery_cog_face': cog_face(SMALL, 51),
        'joinery_large_cog_face': cog_face(LARGE, 54),
        'joinery_cog_side': cog_side(),
        'joinery_cog_teeth': cog_teeth(),
        'joinery_hoop': hoop(),
        'joinery_gearbox_side': gearbox(False),
        'joinery_gearbox_end': gearbox(True),
    }
    pulley = {
        'joinery_rope_pulley_face': pulley_face(),
        'joinery_rope_pulley_side': pulley_side(),
        'joinery_rope_pulley_groove': pulley_groove(),
    }
    tex.update(pulley)
    for k, img in tex.items():
        img.save(os.path.join(out, k + '.png'))
    icons = {
        'joinery_shaft': shaft_icon(),
        'joinery_cogwheel': cog_icon(teeth=8, body=5.0, tip=7.0, width=1.0, arm=(1, 2), rim=3.6),
        'joinery_large_cogwheel': cog_icon(teeth=12, body=6.3, tip=8.0, width=0.9, arm=(1, 2), rim=4.6),
        'joinery_rope_pulley': pulley_icon(),
    }
    for k, img in icons.items():
        img.save(os.path.join(out, k + '_item.png'))

    plain = {n: plain_rotor(n) for n in ('shaft_rotor', 'cogwheel_rotor', 'large_cogwheel_rotor')}
    models = {
        'joinery_shaft_rotor': shaft_model(),
        'joinery_cogwheel_rotor': cog_model(SMALL, plain['cogwheel_rotor'], 'joinery_cog_face'),
        'joinery_large_cogwheel_rotor': cog_model(LARGE, plain['large_cogwheel_rotor'], 'joinery_large_cog_face'),
        'joinery_rope_pulley_rotor': pulley_model(),
    }
    for k, m in models.items():
        with open(os.path.join(out, k + '.json'), 'w', newline='\n') as fh:
            fh.write(dump(m))
    small = {
        'joinery_shaft': {'parent': 'concord:block/joinery_shaft_rotor'},
        'joinery_cogwheel': {'parent': 'concord:block/joinery_cogwheel_rotor'},
        'joinery_large_cogwheel': {'parent': 'concord:block/joinery_large_cogwheel_rotor'},
        'joinery_rope_pulley': {'parent': 'concord:block/joinery_rope_pulley_rotor'},
        'joinery_gearbox': {'parent': 'minecraft:block/cube_column', 'textures': {
            'side': 'concord:block/joinery_gearbox_side', 'end': 'concord:block/joinery_gearbox_end'}},
    }
    for k, m in small.items():
        with open(os.path.join(out, k + '.json'), 'w', newline='\n') as fh:
            fh.write(json.dumps(m, indent=2) + '\n')
    items = {k: {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/' + k}} for k in icons}
    items['joinery_gearbox'] = {'parent': 'concord:block/joinery_gearbox'}
    for k, m in items.items():
        with open(os.path.join(out, 'item', k + '.json'), 'w', newline='\n') as fh:
            fh.write(json.dumps(m, indent=2) + '\n')

    sheet(out, {k: v for k, v in tex.items() if k not in pulley}, icons, plain, models)
    pulley_sheet(out, pulley, icons['joinery_rope_pulley'], models['joinery_rope_pulley_rotor'])


def sheet(out, tex, icons, plain, models):
    k = 8
    flat = [tex[n].resize((tex[n].width * k if tex[n].width == N else tex[n].width * k // 2,) * 2, Image.NEAREST) for n in tex]
    plain_icons = [Image.open(os.path.join(ASSETS, 'textures', 'item', n + '.png')).convert('RGBA') for n in ('shaft', 'cogwheel', 'large_cogwheel')]
    ic = []
    for p, j in zip(plain_icons, icons.values()):
        ic += [p.resize((N * k, N * k), Image.NEAREST), j.resize((N * k, N * k), Image.NEAREST)]
    rows = [labelled(flat), labelled(ic)]
    try:
        import numpy as np
    except ImportError:
        np = None
    if np is not None:
        T = resolver(tex)
        I = np.eye(3)
        gb_plain = cube('concord:block/gearbox_side', 'concord:block/gearbox_end')  # kinetics.py's
        gb_join = cube('concord:block/joinery_gearbox_side', 'concord:block/joinery_gearbox_end')
        pairs = [('shaft_rotor', 'joinery_shaft_rotor'), ('cogwheel_rotor', 'joinery_cogwheel_rotor'),
                 ('large_cogwheel_rotor', 'joinery_large_cogwheel_rotor')]
        one = []
        for a, b in pairs:
            one += [trace([(plain[a], T, (0, 0, 0), I)], k=7), trace([(models[b], T, (0, 0, 0), I)], k=7)]
        one += [trace([(gb_plain, T, (0, 0, 0), I)], k=7), trace([(gb_join, T, (0, 0, 0), I)], k=7)]
        rows.append(labelled(one))
        # From above, x to the right and z down, laid out by block as KineticRenderer draws them: small
        # cogs on blocks whose x + y + z is odd turned half a tooth. A joinery large cog at (0, 0), joinery
        # small cogs at its corners, a plain small and a plain large meshing with those.
        L, S, P = models['joinery_large_cogwheel_rotor'], models['joinery_cogwheel_rotor'], plain['cogwheel_rotor']
        PL = plain['large_cogwheel_rotor']

        def at(m, bx, bz, small=True):
            return m, T, (16 * bx, 0, 16 * bz), roty(math.pi / 8) if small and (bx + bz) % 2 else I
        mesh = [at(L, 0, 0, False), at(S, 1, 1), at(S, 1, -1), at(P, 2, 1), at(S, 2, -1), at(PL, 3, 0, False)]
        top = trace(mesh, view=(0, 1, 0), up=(0, 0, -1), k=5)
        close = [trace([(m, T, (0, 0, 0), I)], view=(0.5, 1.6, -1), k=12) for m in (P, S, PL, L)]
        # A line of shafts along x (turned as KineticRenderer does) into a joinery gearbox, a plain line beside.
        ax = rotz(-math.pi / 2)
        line = [(models['joinery_shaft_rotor'], T, (16 * i, 0, 0), ax) for i in range(3)] + [(gb_join, T, (48, 0, 0), I)]
        line += [(plain['shaft_rotor'], T, (16 * i, 0, 24), ax) for i in range(3)] + [(gb_plain, T, (48, 0, 24), I)]
        line += [(models['joinery_cogwheel_rotor'], T, (64, 0, 0), ax)]
        side = trace(line, view=(0.6, 0.8, -1), k=5)
        rows.append(labelled([top, side], gap=24))
        rows.append(labelled(close, gap=24))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_joinery.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
