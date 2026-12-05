"""The steam engine: the bed, the small and large cylinders, the crosshead guide, the governor and the flywheel.

python tools/textures/engine.py <dir>   writes
  engine_steel.png, engine_brass.png, engine_iron.png, engine_paint.png     (block: shared small atlases)
  engine_bed_side.png, engine_bed_end.png, engine_bed_top.png               (block: the bed)
  cylinder_lagging.png, cylinder_small_side.png, cylinder_small_end.png,
  cylinder_large_side.png, cylinder_large_end.png,
  cylinder_small_chest.png, cylinder_large_chest.png, cylinder_exhaust.png  (block: the cylinders and their ports)
  crosshead_guide_side.png, crosshead_guide_end.png, crosshead_guide_top.png (block: the guide)
  governor_base.png, flywheel.png                                           (block)
  flywheel_item.png                                                         (item icon: copy as item/flywheel.png)
  models/block/*.json, models/item/*.json, blockstates/*.json               (all written here: copy them too)
  _engine.png                                                               (8x sheet, ray traced; needs numpy)

The look is a Victorian mill engine: cast iron painted maroon (green and orange mean inlet and outlet
here, so not green), with a gold line on the big panels, bright steel rods and brass fittings. The
cylinders are lagged in oak strips under two brass bands. Lit from the top left, except the flywheel,
which turns.

Most faces read their texture by where they sit (u and v are the face's own block coordinates: x or z
across, 16 - y down, or x and z from above), so each block's side, end and top textures are drawn as
views of it, and the parts' boxes below must agree with them. Small parts (rods, bands, balls) read
regions of the shared atlases; those regions are named where they're drawn.

Shapes, as the models are built:
- engine_bed: shaft along x (axis=z turns it y 90). A plinth, a standard at each end carrying the main
  bearing, top rails along both sides, the crank pit between with the crank throw up.
- small_cylinder: standing (axis=y), piston rod down 2 px into the bed below to meet the crank pin.
  small_cylinder_lying is the same lying down: the blockstate's x 90 turns the rod to the south (axis=z)
  or west (axis=x) and the feet to the floor.
- large_cylinder: fills the block; one model turned for every axis.
- *_cylinder_chest and *_cylinder_exhaust: the steam inlet's valve chest on the north face and the exhaust
  flange on the south, centred on the face. The multipart blockstate turns both by `inlet` (never along the
  axis), north to the inlet, so the exhaust is always opposite. check() asserts it for every valid state.
- crosshead_guide: runs along z (axis=x turns it y 90). Base, four posts, two slide bars, the crosshead
  and a rod 2.5 px across the whole length (the cylinder's 2 px rod pokes into it).
- governor: a base plate, a gear box, a frame across z, the spindle, two balls on arms out in x.
- flywheel_rotor: about Y, 46 px across, centred on the block: a 16-sided rim, eight arms (block models
  turn only by 22.5 degrees, so six evenly spaced arms can't be drawn), a hub and a steel shaft.
  flywheel is its still part, the hub and shaft, for particles and the breaking overlay.
"""
import json
import math
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from pump import IRON, hexc  # noqa: E402  the pump's and boiler's cast iron
from blocks import BRASS, WOOD  # noqa: E402  the controllers' brass, the shared oak

N = 16
STEEL = [hexc(c) for c in ('#3a3a42', '#6e6e7a', '#9c9ca8', '#d0d0da')]  # take_up.py's worked steel
PAINT = [hexc(c) for c in ('#260b0d', '#441418', '#5e1c1f', '#782826', '#93382f')]  # maroon engine paint
LINE = hexc('#c49a46')  # the gold lining
PIT = [hexc('#141214'), hexc('#1e1c1e'), hexc('#2a2628')]  # the crank pit's oily floor
DIRS = ('north', 'south', 'east', 'west', 'up', 'down')


# ---- drawing helpers ----

def grid(c=(0, 0, 0)):
    return [[c] * N for _ in range(N)]


def put(px, x, y, c):
    if 0 <= x < N and 0 <= y < N:
        px[y][x] = c


def rect(px, x0, y0, x1, y1, c):
    """Fill columns x0..x1-1, rows y0..y1-1."""
    for y in range(y0, y1):
        for x in range(x0, x1):
            put(px, x, y, c)


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


def painted(px, cells, rnd, ramp=PAINT, lit=True):
    """Paint over a set of (x, y) cells as one casting: a smooth field with a few flecks, its top and left
    edges lit and its bottom and right edges in shadow (lit False: no light from one side)."""
    for x, y in cells:
        n = rnd.random()
        c = ramp[2] if n < 0.86 else ramp[1] if n < 0.94 else ramp[3]
        if lit:
            up, left = (x, y - 1) not in cells, (x - 1, y) not in cells
            down, right = (x, y + 1) not in cells, (x + 1, y) not in cells
            if (up or left) and not (down or right):
                c = ramp[4] if up and left else ramp[3]
            elif (down or right) and not (up or left):
                c = ramp[1]
        put(px, x, y, c)


def cells(x0, y0, x1, y1):
    return {(x, y) for x in range(x0, x1) for y in range(y0, y1)}


def outline(px, x0, y0, x1, y1, c):
    """A one pixel rectangle through columns x0..x1 and rows y0..y1 (inclusive)."""
    for x in range(x0, x1 + 1):
        put(px, x, y0, c)
        put(px, x, y1, c)
    for y in range(y0, y1 + 1):
        put(px, x0, y, c)
        put(px, x1, y, c)


def bolt(px, x, y, under=PAINT[0]):
    """A bright bolt head with its shadow below right."""
    put(px, x, y, STEEL[3])
    put(px, x + 1, y + 1, under)


def nut(px, x, y, under=PAINT[0]):
    """A 2 x 2 hex nut: lit top left, its shadow under it."""
    put(px, x, y, STEEL[3])
    put(px, x + 1, y, STEEL[2])
    put(px, x, y + 1, STEEL[2])
    put(px, x + 1, y + 1, STEEL[1])
    put(px, x + 2, y + 1, under)
    put(px, x + 1, y + 2, under)


def ring(px, cx, cy, r0, r1, ramp, lit=True):
    """A ring (a disc if r0 is 0) shaded by its angle to the top left light (or flat, lit False)."""
    top = len(ramp) - 1
    for y in range(N):
        for x in range(N):
            d = math.hypot(x - cx, y - cy)
            if r0 <= d <= r1:
                if not lit:
                    put(px, x, y, ramp[top // 2])
                    continue
                v = 0.0 if d == 0 else -((x - cx) + (y - cy)) / (d * math.sqrt(2))
                i = 0 if v < -0.6 else 1 if v < 0 else 2 if v < 0.6 else 3
                put(px, x, y, ramp[min(top, i + max(0, top - 3))])


# ---- the shared atlases ----

def steel():
    """Bright steel. Rows 0-3: a 4 px shaft's side (dark edges, bright middle, streaks along u). Rows 4-5: a
    2 px rod's side, lit top. Rows 6-7: a machined flat, streaks along u. (0..4, 8..12): a shaft's end.
    (4..6, 8..10): a rod's end. (8..16, 8..16): a polished cover boss with its nut. Rows 12-15, cols 0-7:
    a plain polished field."""
    rnd = random.Random(11)
    px = grid(STEEL[2])
    for x in range(N):
        for y, c in enumerate((STEEL[1], STEEL[2], STEEL[3], STEEL[1])):
            put(px, x, y, c)
        put(px, x, 4, STEEL[3])
        put(px, x, 5, STEEL[1])
        put(px, x, 6, STEEL[3] if x % 5 else STEEL[2])
        put(px, x, 7, STEEL[2])
    for y in (1, 2):  # streaks along the shaft
        for x in range(N):
            if rnd.random() < 0.22:
                put(px, x, y, STEEL[3] if y == 1 else STEEL[2])
    end = ['ABBA', 'BccB', 'BccB', 'ABBA']
    pal = {'A': STEEL[1], 'B': STEEL[2], 'c': STEEL[1]}
    for j, row in enumerate(end):
        for i, ch in enumerate(row):
            put(px, i, 8 + j, pal[ch])
    put(px, 1, 9, STEEL[3])
    for (x, y), c in zip(((4, 8), (5, 8), (4, 9), (5, 9)), (STEEL[3], STEEL[2], STEEL[2], STEEL[1])):
        put(px, x, y, c)
    rect(px, 6, 8, 8, 12, STEEL[2])
    # The cover boss: a turned disc on the 8 x 8, the corners darker, a hex nut in the middle.
    for y in range(8, 16):
        for x in range(8, 16):
            d = math.hypot(x - 11.5, y - 11.5)
            v = -((x - 11.5) + (y - 11.5)) / (max(d, 0.01) * math.sqrt(2))
            if d > 4.2:
                c = STEEL[1]
            elif d > 3.2:
                c = STEEL[3] if v > 0.3 else STEEL[1] if v < -0.3 else STEEL[2]
            else:
                c = STEEL[2]
            put(px, x, y, c)
    for (x, y), c in zip(((11, 11), (12, 11), (11, 12), (12, 12)), (STEEL[3], STEEL[2], STEEL[2], STEEL[0])):
        put(px, x, y, c)
    put(px, 13, 13, STEEL[1])
    for y in range(12, 16):
        for x in range(8):
            n = rnd.random()
            put(px, x, y, STEEL[2] if n < 0.75 else STEEL[3] if n < 0.88 else STEEL[1])
    return px


def brass():
    """Brass. Row 0: a band's side. Row 1: a band's lit top, row 2 its underside. (0..4, 4..8): a gland's
    end, the rod's hole dark. (4..7, 4..7): a ball's face. Rows 8-9: a gland's side. Rows 12-15: a field."""
    rnd = random.Random(12)
    px = grid(BRASS[2])
    for y in range(N):
        for x in range(N):
            if rnd.random() < 0.12:
                put(px, x, y, BRASS[1] if rnd.random() < 0.5 else BRASS[3])
    for x in range(N):
        put(px, x, 0, BRASS[3] if x % 4 else BRASS[4])
        put(px, x, 1, BRASS[4])
        put(px, x, 2, BRASS[1])
        put(px, x, 8, BRASS[3])
        put(px, x, 9, BRASS[2])
    gland = ['abbc', 'bkkd', 'bkkd', 'cddd']
    pal = {'a': BRASS[4], 'b': BRASS[3], 'c': BRASS[2], 'd': BRASS[1], 'k': PIT[1]}
    for j, row in enumerate(gland):
        for i, ch in enumerate(row):
            put(px, i, 4 + j, pal[ch])
    ball = [(BRASS[4], BRASS[3], BRASS[2]), (BRASS[3], BRASS[2], BRASS[1]), (BRASS[2], BRASS[1], BRASS[0])]
    for j, row in enumerate(ball):
        for i, c in enumerate(row):
            put(px, 4 + i, 4 + j, c)
    return px


def iron():
    """Plain cast iron, unpainted: undersides and the crank webs' faces."""
    rnd = random.Random(13)
    px = grid()
    for y in range(N):
        for x in range(N):
            n = rnd.random()
            put(px, x, y, IRON[2] if n < 0.7 else IRON[1] if n < 0.92 else IRON[3])
    return px


def paint():
    """Plain paint for small parts, no edges: the faces' own shading does the rest."""
    px = grid()
    painted(px, cells(0, 0, N, N), random.Random(14), lit=False)
    return px


# ---- models ----

def num(v):
    v = round(v, 4)
    return int(v) if float(v).is_integer() else v


def pos_uv(face, lo, hi):
    """A face's uv by where it sits: x or z across, 16 - y down, x and z from above and below."""
    (x1, y1, z1), (x2, y2, z2) = lo, hi
    for v in lo + hi:
        assert 0 <= v <= 16, (face, lo, hi)
    return [num(t) for t in {
        'up': [x1, z1, x2, z2], 'down': [x1, z2, x2, z1],
        'north': [x2, 16 - y2, x1, 16 - y1], 'south': [x1, 16 - y2, x2, 16 - y1],
        'west': [z1, 16 - y2, z2, 16 - y1], 'east': [z2, 16 - y2, z1, 16 - y1],
    }[face]]


def size(face, lo, hi):
    """A face's width and height in px (along u and v as vanilla lays them)."""
    dx, dy, dz = (h - l for l, h in zip(lo, hi))
    return {'up': (dx, dz), 'down': (dx, dz), 'north': (dx, dy), 'south': (dx, dy), 'east': (dz, dy), 'west': (dz, dy)}[face]


def region(u0, v0, u1, v1):
    """A face reading a fixed atlas region, whatever its size."""
    return lambda face, lo, hi: [num(u0), num(v0), num(u1), num(v1)]


def crop(u0, v0, w=16, h=16):
    """A face reading its own size from an atlas corner, as far as w x h."""
    def f(face, lo, hi):
        a, b = size(face, lo, hi)
        return [num(u0), num(v0), num(u0 + min(a, w)), num(v0 + min(b, h))]
    return f


class Model:
    def __init__(self, textures, particle, parent='minecraft:block/block'):
        self.textures = dict(textures)
        self.textures['particle'] = particle
        self.parent = parent
        self.elements = []

    def box(self, name, lo, hi, faces, skip=(), rotation=None, cull=()):
        """faces: a texture name (every face by position) or {face: spec}, a spec being a texture name
        (by position), (texture, uv function) or (texture, uv function, face rotation). '*' is any other face."""
        if isinstance(faces, (str, tuple)):
            faces = {'*': faces}
        out = {}
        for d in DIRS:
            if d in skip:
                continue
            spec = faces.get(d, faces.get('*'))
            if spec is None:
                continue
            if isinstance(spec, str):
                spec = (spec, pos_uv)
            tex, uv = spec[0], spec[1]
            f = {'uv': uv(d, lo, hi), 'texture': '#' + tex}
            if len(spec) > 2 and spec[2]:
                f['rotation'] = spec[2]
            if d in cull:
                f['cullface'] = d
            out[d] = f
        e = {'__comment': name, 'from': [num(v) for v in lo], 'to': [num(v) for v in hi], 'faces': out}
        if rotation:
            e['rotation'] = rotation
        self.elements.append(e)

    def json(self):
        m = {}
        if self.parent:
            m['parent'] = self.parent
        m['textures'] = self.textures
        m['elements'] = self.elements
        return m


def dump(m):
    """JSON with each element on a few lines, like the take-up's."""
    lines = ['{']
    if 'parent' in m:
        lines.append(f'  "parent": "{m["parent"]}",')
    lines += ['  "textures": ' + json.dumps(m['textures'], indent=4).replace('\n}', '\n  }') + ',', '  "elements": [']
    for i, e in enumerate(m['elements']):
        faces = ',\n'.join(f'        "{k}": {json.dumps(v)}' for k, v in e['faces'].items())
        rot = f',\n      "rotation": {json.dumps(e["rotation"])}' if 'rotation' in e else ''
        comma = ',' if i + 1 < len(m['elements']) else ''
        lines.append(f'    {{\n      "__comment": "{e["__comment"]}",\n      "from": {json.dumps(e["from"])}, '
                     f'"to": {json.dumps(e["to"])},\n      "faces": {{\n{faces}\n      }}{rot}\n    }}{comma}')
    lines += ['  ]', '}', '']
    return '\n'.join(lines)


def tex(*names):
    return {n: 'concord:block/' + n for n in names}


# Atlas regions, by name, as drawn above.
SHAFT_SIDE = region(0, 0, 16, 4)
ROD_SIDE = region(0, 4, 16, 6)
FLAT = region(0, 6, 16, 8)
SHAFT_END = region(0, 8, 4, 12)
ROD_END = region(4, 8, 6, 10)
BOSS = region(8, 8, 16, 16)
POLISH = crop(0, 12, 8, 4)
BAND_SIDE = region(0, 0, 16, 1)
BAND_TOP = region(0, 1, 16, 2)
BAND_UNDER = region(0, 2, 16, 3)
GLAND_END = region(0, 4, 4, 8)
GLAND_SIDE = region(0, 8, 16, 10)
BALL = region(4, 4, 7, 7)


# ---- the bed ----

def bed_model():
    m = Model(tex('engine_bed_side', 'engine_bed_end', 'engine_bed_top', 'engine_steel', 'engine_iron'),
              'concord:block/engine_bed_side')
    walls = {'north': 'engine_bed_side', 'south': 'engine_bed_side', 'east': 'engine_bed_end',
             'west': 'engine_bed_end', 'up': 'engine_bed_top', 'down': ('engine_iron', pos_uv)}
    m.box('plinth', (0, 0, 0), (16, 4, 16), walls, cull=('down', 'north', 'south', 'east', 'west'))
    m.box('standard', (0, 4, 0), (4, 16, 16), walls, skip=('down',), cull=('up', 'north', 'south', 'west'))
    m.box('standard', (12, 4, 0), (16, 16, 16), walls, skip=('down',), cull=('up', 'north', 'south', 'east'))
    m.box('rail', (4, 13, 0), (12, 16, 2), walls, skip=('east', 'west'), cull=('up', 'north'))
    m.box('rail', (4, 13, 14), (12, 16, 16), walls, skip=('east', 'west'), cull=('up', 'south'))
    shaft = {'north': ('engine_steel', SHAFT_SIDE), 'south': ('engine_steel', SHAFT_SIDE),
             'up': ('engine_steel', SHAFT_SIDE), 'down': ('engine_steel', SHAFT_SIDE)}
    m.box('shaft', (4, 6, 6), (12, 10, 10), shaft)
    web = {'*': ('engine_steel', POLISH)}
    for x in (5, 9):
        m.box('web', (x, 5, 5.5), (x + 2, 14.5, 10.5), web)
    m.box('pin', (7, 12, 7), (9, 14, 9), {'north': ('engine_steel', ROD_SIDE), 'south': ('engine_steel', ROD_SIDE),
                                          'up': ('engine_steel', ROD_END), 'down': ('engine_steel', ROD_END)})
    return m


def bed_side():
    """From the north or south (u = x): the two standards and the rails over the pit's window, on the plinth."""
    rnd = random.Random(21)
    px = grid(PIT[0])
    frame = cells(0, 0, 4, 12) | cells(12, 0, 16, 12) | cells(4, 0, 12, 3)
    painted(px, frame, rnd)
    painted(px, cells(0, 12, 16, 16), rnd)
    for y in range(2, 11):  # a gold line down each standard, along the rail and the plinth
        put(px, 1, y, LINE)
        put(px, 14, y, LINE)
    for x in range(1, 15):
        put(px, x, 1, LINE)
    for x in range(1, 15):
        put(px, x, 14, LINE)
    for x in (2, 13):  # holding-down bolts through the plinth
        bolt(px, x, 13)
    return px


def bed_end():
    """Along the shaft (u = z): a standard with the main bearing round the shaft's end, the plinth under it."""
    rnd = random.Random(22)
    px = grid()
    painted(px, cells(0, 0, 16, 12), rnd)
    painted(px, cells(0, 12, 16, 16), rnd)
    outline(px, 1, 1, 14, 10, LINE)
    # The bearing: a cast boss round a brass bush, the shaft's end in it, a cap bolt each side.
    painted(px, cells(4, 4, 12, 12) - cells(4, 11, 12, 12), rnd)
    ring(px, 7.5, 7.5, 2.3, 3.2, BRASS)
    rect(px, 6, 6, 10, 10, STEEL[2])
    outline(px, 6, 6, 9, 9, STEEL[1])
    put(px, 6, 6, STEEL[3])
    put(px, 7, 6, STEEL[3])
    put(px, 6, 7, STEEL[3])
    nut(px, 2, 7)
    nut(px, 12, 7)
    for x in (2, 13):
        bolt(px, x, 13)
    return px


def bed_top():
    """From above (x across, z down): the standards' tops with the bearing caps and oil cups, the rails,
    the pit's oily floor between."""
    rnd = random.Random(23)
    px = grid()
    for x0 in (0, 12):
        painted(px, cells(x0, 0, x0 + 4, 16), rnd)
        # The main bearing's cap across the standard, two nuts, a brass oil cup on top.
        cap = cells(x0, 5, x0 + 4, 11)
        painted(px, cap, rnd, ramp=IRON)
        nut(px, x0, 5, IRON[0])
        nut(px, x0 + 2, 9, IRON[0])
        put(px, x0 + 1, 7, BRASS[4])
        put(px, x0 + 2, 7, BRASS[3])
        put(px, x0 + 1, 8, BRASS[2])
        put(px, x0 + 2, 8, BRASS[1])
    painted(px, cells(4, 0, 12, 2), rnd)
    painted(px, cells(4, 14, 12, 16), rnd)
    for y in range(2, 14):
        for x in range(4, 12):
            n = rnd.random()
            put(px, x, y, PIT[1] if n < 0.7 else PIT[0] if n < 0.9 else PIT[2])
    for x, y in ((5, 3), (6, 3), (10, 12), (9, 12)):
        put(px, x, y, PIT[2])  # oil catching the light
    return px


# ---- the cylinders ----

# Small: a 12 px body (x and z 2 to 14) between flanges 14 across, corner feet down to the bed, the gland
# and the rod under it. Large: fills the block. The valve chest and the exhaust are parts of their own.
SMALL = {'body': (2, 14), 'flange': (1, 15), 'bottom': (3, 5), 'lag': (5, 13), 'top': (13, 15), 'bands': (6.5, 10.5)}
LARGE = {'body': (1, 15), 'flange': (0, 16), 'bottom': (0, 2), 'lag': (2, 14), 'top': (14, 16), 'bands': (4.5, 10.5)}

# The ports, drawn on the north face (the chest) and the south face (the exhaust), centred on the face so
# a pipe meets them square. lo and hi are across the face (x and y), then the depth in z.
PORTS = {
    False: {'chest': (4, 12, 0, 3), 'boss': (6, 10, -1, 0), 'neck': (6, 10, 14, 15), 'exhaust': (5, 11, 15, 16)},
    True: {'chest': (3, 13, -1, 1), 'boss': (5, 11, -2, -1), 'neck': None, 'exhaust': (4, 12, 15, 16.5)},
}
# Where each part of the cylinders' atlases sits: the chest's cover, its side strip standing (for east and
# west) and lying (up and down), the boss's face and its side strip; then cylinder_exhaust's faces.
CHEST_AT = {False: {'cover': (0, 0), 'vstrip': (8, 0), 'hstrip': (0, 8), 'boss': (12, 0), 'bstrip': (12, 4)},
            True: {'cover': (0, 0), 'vstrip': (10, 0), 'hstrip': (0, 10), 'boss': (10, 10), 'bstrip': (0, 12)}}
EXHAUST_AT = {False: (0, 0), True: (8, 0)}


def cylinder_model(big, lying=False):
    g = LARGE if big else SMALL
    k = 'large' if big else 'small'
    side, end = f'cylinder_{k}_side', f'cylinder_{k}_end'
    m = Model(tex(side, end, 'cylinder_lagging', 'engine_steel', 'engine_brass'), 'concord:block/cylinder_lagging')
    a, b = g['body']
    f0, f1 = g['flange']
    paint_faces = {'north': side, 'south': side, 'east': side, 'west': side, 'up': end, 'down': end}
    m.box('bottom flange', (f0, g['bottom'][0], f0), (f1, g['bottom'][1], f1), paint_faces)
    m.box('lagging', (a, g['lag'][0], a), (b, g['lag'][1], b), 'cylinder_lagging', skip=('up', 'down'))
    for y in g['bands']:
        lo, hi = (a - 0.5, y, a - 0.5), (b + 0.5, y + 1, b + 0.5)
        m.box('band', lo, hi, {'*': ('engine_brass', BAND_SIDE), 'up': ('engine_brass', BAND_TOP),
                               'down': ('engine_brass', BAND_UNDER)})
    m.box('top flange', (f0, g['top'][0], f0), (f1, g['top'][1], f1), paint_faces)
    if big:
        m.box('gland', (6, -1, 6), (10, 0, 10), {'*': ('engine_brass', GLAND_SIDE), 'down': ('engine_brass', GLAND_END)},
              skip=('up',))
        m.box('rod', (7, -2, 7), (9, -1, 9), {'*': ('engine_steel', ROD_SIDE), 'down': ('engine_steel', ROD_END)},
              skip=('up',))
    else:
        m.box('cover boss', (4, 15, 4), (12, 16, 12), {'*': ('engine_steel', FLAT), 'up': ('engine_steel', BOSS)},
              skip=('down',))
        m.box('gland', (6, 1, 6), (10, 3, 10), {'*': ('engine_brass', GLAND_SIDE), 'down': ('engine_brass', GLAND_END)},
              skip=('up',))
        m.box('rod', (7, -2, 7), (9, 1, 9), {'*': ('engine_steel', ROD_SIDE), 'down': ('engine_steel', ROD_END)},
              skip=('up',))
        if lying:
            # Pads from each flange to the floor (model north, down once turned).
            for y0, y1 in (g['bottom'], g['top']):
                m.box('foot', (2, y0, 0), (14, y1, 1), paint_faces, skip=('south',))
        else:
            for x in (2, 12):
                for z in (2, 12):
                    m.box('foot', (x, 0, z), (x + 2, 3, z + 2), paint_faces, skip=('up',))
    return m


def strips(t, at, w, d):
    """A box's four sides reading a side strip of its atlas: vs (d wide, w tall) for east and west, hs (w wide,
    d tall) for up and down, the strip's first column or row always at the box's front (low z)."""
    (vu, vv), (hu, hv) = at
    return {'west': (t, region(vu, vv, vu + d, vv + w)), 'east': (t, region(vu + d, vv, vu, vv + w)),
            'up': (t, region(hu, hv, hu + w, hv + d)), 'down': (t, region(hu, hv + d, hu + w, hv))}


def chest_model(big):
    """The valve chest on the north face: a box from the body out, the brass boss a pipe meets in its middle.
    The blockstate turns it to the inlet face."""
    k = 'large' if big else 'small'
    t = f'cylinder_{k}_chest'
    m = Model(tex(t), f'concord:block/{t}')
    p, at = PORTS[big], CHEST_AT[big]
    a, b, z0, z1 = p['chest']
    w, d = b - a, z1 - z0
    faces = {'north': (t, region(at['cover'][0], at['cover'][1], at['cover'][0] + w, at['cover'][1] + w))}
    faces.update(strips(t, (at['vstrip'], at['hstrip']), w, d))
    m.box('valve chest', (a, a, z0), (b, b, z1), faces, skip=('south',))
    a, b, z0, z1 = p['boss']
    w = b - a
    bu, bv = at['bstrip']
    side = (t, region(bu, bv, bu + w, bv + 1))
    turned = (t, region(bu, bv, bu + w, bv + 1), 90)
    m.box('steam boss', (a, a, z0), (b, b, z1),
          {'north': (t, region(at['boss'][0], at['boss'][1], at['boss'][0] + w, at['boss'][1] + w)),
           'up': side, 'down': side, 'east': turned, 'west': turned}, skip=('south',))
    return m


def exhaust_model(big):
    """The exhaust on the south face: a plain iron flange with the port's dark bore (and on the small one a
    neck back to the body). The blockstate turns it with the chest, so it's always opposite the inlet."""
    m = Model(tex('cylinder_exhaust', 'engine_iron'), 'concord:block/cylinder_exhaust')
    p = PORTS[big]
    iron_side = ('engine_iron', crop(0, 0))
    if p['neck']:
        a, b, z0, z1 = p['neck']
        m.box('exhaust neck', (a, a, z0), (b, b, z1), iron_side, skip=('north', 'south'))
    a, b, z0, z1 = p['exhaust']
    u, v = EXHAUST_AT[big]
    w = b - a
    m.box('exhaust flange', (a, a, z0), (b, b, z1),
          {'*': iron_side, 'south': ('cylinder_exhaust', region(u, v, u + w, v + w))}, skip=('north',))
    return m


def lagging():
    """Oak strips 2 px wide down the cylinder (u across, v down its length), each its own tone, a dark
    seam on each strip's right. The bands are boxes of their own."""
    rnd = random.Random(31)
    px = grid()
    for s in range(8):
        tone = rnd.choice((2, 2, 3, 3, 1))
        for y in range(N):
            for i in (0, 1):
                x = 2 * s + i
                c = WOOD[tone]
                n = rnd.random()
                if n < 0.15:
                    c = WOOD[max(0, tone - 1)]
                elif n < 0.24:
                    c = WOOD[min(4, tone + 1)]
                if i == 1 and rnd.random() < 0.75:
                    c = WOOD[max(0, tone - 1)] if rnd.random() < 0.7 else WOOD[0]
                put(px, x, y, c)
        put(px, 2 * s, rnd.randrange(N), WOOD[4])
    return px


def round_boss(px, x0, y0, w):
    """A brass pipe boss face on, w x w: a ring lit from the top left round a dark bore, its corners in
    shadow so it reads round."""
    c = x0 + (w - 1) / 2, y0 + (w - 1) / 2
    bore = 0.8 if w <= 4 else 1.3
    for y in range(y0, y0 + w):
        for x in range(x0, x0 + w):
            dx, dy = x - c[0], y - c[1]
            d = math.hypot(dx, dy)
            v = -(dx + dy) / (max(d, 0.01) * math.sqrt(2))
            if d <= bore:
                col = PIT[0] if dx + dy > 0 else PIT[1]
            elif d > w / 2:
                col = BRASS[1]
            elif d <= bore + 0.8:
                col = BRASS[1] if v > 0 else BRASS[2]  # the bore's lip, lit on its far side
            else:
                col = BRASS[4] if v > 0.5 else BRASS[3] if v > -0.3 else BRASS[2]
            put(px, x, y, col)


def chest_tex(big):
    """The valve chest's atlas (see CHEST_AT): the cover, a bolt in each corner and the boss's shadow under it
    to the bottom right (no gold line: so close round the boss it ran into the brass); the chest's sides, a lit lip at the front and dark where they
    meet the body (no light from one side, as the chest turns to every face); the boss's face and side."""
    rnd = random.Random(45 + big)
    at = CHEST_AT[big]
    px = grid(PAINT[1])
    a, b, z0, z1 = PORTS[big]['chest']
    w, d = b - a, z1 - z0
    cu, cv = at['cover']
    painted(px, cells(cu, cv, cu + w, cv + w), rnd)
    for x, y in ((1, 1), (w - 2, 1), (1, w - 2), (w - 2, w - 2)):
        put(px, cu + x, cv + y, STEEL[3])
    ba, bb = PORTS[big]['boss'][:2]
    s0, s1 = b - bb, b - ba  # the boss's columns on the cover (north faces run from x high to low)
    for i in range(s0 + 1, s1 + 1):
        put(px, cu + i, cv + s1, PAINT[0])
        put(px, cu + s1, cv + i, PAINT[0])
    (vu, vv), (hu, hv) = at['vstrip'], at['hstrip']
    for i in range(w):
        for j in range(d):
            n = rnd.random()
            c = PAINT[2] if n < 0.85 else PAINT[1]
            if j == 0:
                c = PAINT[3]
            elif j == d - 1:
                c = PAINT[1] if n < 0.7 else PAINT[0]
            put(px, vu + j, vv + i, c)
            put(px, hu + i, hv + j, c)
    round_boss(px, at['boss'][0], at['boss'][1], bb - ba)
    bu, bv = at['bstrip']
    for i in range(bb - ba):
        put(px, bu + i, bv, BRASS[3] if 0 < i < bb - ba - 1 else BRASS[2])
    return px


def exhaust_tex():
    """The exhaust flanges face on (see EXHAUST_AT): plain cast iron, lit top left, a bolt in each corner
    and the port's round bore in the middle. No paint and no brass, so it never reads as the inlet."""
    rnd = random.Random(47)
    px = grid(IRON[2])
    for big, (u, v) in EXHAUST_AT.items():
        a, b = PORTS[big]['exhaust'][:2]
        w = b - a
        painted(px, cells(u, v, u + w, v + w), rnd, ramp=IRON)
        c = u + (w - 1) / 2, v + (w - 1) / 2
        r = 1.0 if w <= 6 else 1.6
        for y in range(v, v + w):
            for x in range(u, u + w):
                dx, dy = x - c[0], y - c[1]
                d = math.hypot(dx, dy)
                if d <= r:
                    put(px, x, y, PIT[0] if dx + dy > -0.5 else PIT[1])
                elif d <= r + 0.9 and dx + dy > 0:
                    put(px, x, y, IRON[3])  # the bore's far lip catching the light
                elif d <= r + 0.9:
                    put(px, x, y, IRON[1])
        e = 1 if w > 6 else 0  # the bolts in from the edge on the wider flange
        for x, y in ((e, e), (w - 1 - e, e), (e, w - 1 - e), (w - 1 - e, w - 1 - e)):
            put(px, u + x, v + y, STEEL[2])
    return px


def cyl_side(big):
    """The painted parts from any side (u = x or z): the flanges' edges and the feet. The chest and the
    exhaust are parts of their own."""
    rnd = random.Random(41 + big)
    px = grid(PAINT[1])
    if big:
        painted(px, cells(0, 0, 16, 2), rnd)
        painted(px, cells(0, 14, 16, 16), rnd)
    else:
        painted(px, cells(0, 1, 16, 3), rnd)
        painted(px, cells(0, 11, 16, 13), rnd)
        for x0 in (2, 12):  # the feet
            painted(px, cells(x0, 13, x0 + 2, 16), rnd)
    return px


def cyl_end(big):
    """The covers from above or below (x, z): the flange with a ring of bolts; on the large one a turned
    cover inside it (the small one's is a steel boss, a box of its own)."""
    rnd = random.Random(51 + big)
    px = grid(PAINT[1])
    if big:
        painted(px, cells(0, 0, 16, 16), rnd)
        ring(px, 7.5, 7.5, 0, 5.4, STEEL)
        ring(px, 7.5, 7.5, 0, 4.2, [STEEL[1], STEEL[1], STEEL[2], STEEL[2]])
        rect(px, 7, 7, 9, 9, STEEL[1])
        put(px, 7, 7, STEEL[3])
        for x, y in ((1, 1), (7, 1), (13, 1), (1, 7), (13, 7), (1, 13), (7, 13), (13, 13)):
            bolt(px, x, y)
    else:
        painted(px, cells(0, 0, 16, 16) - cells(0, 0, 16, 1) - cells(0, 0, 1, 16) - cells(15, 0, 16, 16)
                - cells(0, 15, 16, 16), rnd)
        painted(px, cells(0, 0, 16, 1), rnd)
        painted(px, cells(0, 15, 16, 16), rnd)
        painted(px, cells(15, 1, 16, 15), rnd)
        for x, y in ((2, 2), (7, 2), (12, 2), (2, 7), (12, 7), (2, 12), (7, 12), (12, 12)):
            bolt(px, x, y)
        rect(px, 5, 5, 11, 11, PAINT[1])  # under the boss
    return px


# ---- the crosshead guide ----

def guide_model():
    m = Model(tex('crosshead_guide_side', 'crosshead_guide_end', 'crosshead_guide_top', 'engine_steel',
                  'engine_brass', 'engine_iron'), 'concord:block/crosshead_guide_side')
    walls = {'east': 'crosshead_guide_side', 'west': 'crosshead_guide_side', 'north': 'crosshead_guide_end',
             'south': 'crosshead_guide_end', 'up': 'crosshead_guide_top', 'down': ('engine_iron', pos_uv)}
    m.box('base', (1, 0, 0), (15, 3, 16), walls, cull=('down',))
    for x in (3, 11):
        for z in (0, 14):
            m.box('post', (x, 3, z), (x + 2, 14, z + 2), walls, skip=('down',))
    bar = {'east': ('engine_steel', FLAT), 'west': ('engine_steel', FLAT), 'up': ('engine_steel', FLAT, 90),
           'down': ('engine_steel', FLAT, 90), 'north': ('engine_steel', POLISH), 'south': ('engine_steel', POLISH)}
    m.box('bottom bar', (5, 3, 0), (11, 5, 16), bar, skip=('down',))
    m.box('top bar', (5, 11, 0), (11, 13, 16), bar)
    slipper = {'*': ('engine_brass', crop(0, 12, 16, 4)), 'east': ('engine_brass', BAND_SIDE),
               'west': ('engine_brass', BAND_SIDE)}
    m.box('slipper', (5, 5, 5), (11, 6, 11), slipper, skip=('down',))
    m.box('slipper', (5, 10, 5), (11, 11, 11), slipper, skip=('up',))
    m.box('crosshead', (6, 6, 5.5), (10, 10, 10.5), {'*': ('engine_steel', POLISH)}, skip=('up', 'down'))
    pin = {'*': ('engine_steel', ROD_SIDE), 'east': ('engine_steel', ROD_END), 'west': ('engine_steel', ROD_END)}
    m.box('gudgeon pin', (5.5, 7, 7), (10.5, 9, 9), pin)
    rod = {'*': ('engine_steel', SHAFT_SIDE), 'north': ('engine_steel', SHAFT_END), 'south': ('engine_steel', SHAFT_END)}
    m.box('rod', (6.75, 6.75, 0), (9.25, 9.25, 16), rod)
    return m


def guide_side():
    """From the east or west (u = z): the base with a gold line, the posts at each end."""
    rnd = random.Random(61)
    px = grid(PAINT[1])
    painted(px, cells(0, 13, 16, 16), rnd)
    for x in range(1, 15):
        put(px, x, 14, LINE)
    for z0 in (0, 14):
        painted(px, cells(z0, 2, z0 + 2, 13), rnd)
    bolt(px, 3, 14)
    bolt(px, 11, 14)
    return px


def guide_end():
    """Along the guide (u = x): the base's end and the posts' ends."""
    rnd = random.Random(62)
    px = grid(PAINT[1])
    painted(px, cells(1, 13, 15, 16), rnd)
    for x0 in (3, 11):
        painted(px, cells(x0, 2, x0 + 2, 13), rnd)
    return px


def guide_top():
    """From above (x, z): the base's top either side of the bars, the posts' caps with a bolt each."""
    rnd = random.Random(63)
    px = grid(PAINT[1])
    painted(px, cells(1, 0, 15, 16), rnd)
    for x0 in (3, 11):
        for z0 in (0, 14):
            painted(px, cells(x0, z0, x0 + 2, z0 + 2), rnd)
            put(px, x0, z0, STEEL[3])
    for y in range(1, 15):
        put(px, 2, y, LINE)
        put(px, 13, y, LINE)
    return px


# ---- the governor ----

def governor_model():
    m = Model(tex('governor_base', 'engine_paint', 'engine_steel', 'engine_brass', 'engine_iron'),
              'concord:block/governor_base')
    pnt = ('engine_paint', crop(0, 0))
    m.box('base plate', (3, 0, 3), (13, 1, 13), {'*': pnt, 'up': 'governor_base', 'down': ('engine_iron', pos_uv)})
    m.box('gear box', (6, 1, 6), (10, 3, 10), {'*': pnt, 'up': 'governor_base'}, skip=('down',))
    m.box('drive shaft', (7.5, 1.5, 10), (8.5, 2.5, 13), {'*': ('engine_steel', ROD_SIDE), 'south': ('engine_steel', ROD_END)},
          skip=('north',))
    for z in (4, 11):
        m.box('pillar', (7, 1, z), (9, 13, z + 1), pnt, skip=('down',))
    m.box('cross bar', (7, 13, 4), (9, 14, 12), pnt)
    m.box('spindle', (7.5, 3, 7.5), (8.5, 14, 8.5), ('engine_steel', ROD_SIDE), skip=('up', 'down'))
    m.box('finial', (7, 14, 7), (9, 15, 9), {'*': ('engine_brass', GLAND_SIDE), 'up': ('engine_brass', BALL)})
    m.box('knob', (7.5, 15, 7.5), (8.5, 16, 8.5), {'*': ('engine_brass', BALL)}, skip=('down',))
    m.box('sleeve', (7, 7, 7), (9, 8.5, 9), {'*': ('engine_brass', GLAND_SIDE), 'up': ('engine_brass', GLAND_END),
                                             'down': ('engine_brass', GLAND_END)})
    m.box('pivot', (7, 11.5, 7), (9, 12.5, 9), {'*': ('engine_brass', GLAND_SIDE), 'up': ('engine_brass', GLAND_END),
                                                'down': ('engine_brass', GLAND_END)})
    arm = ('engine_steel', ROD_SIDE)
    L = 6.0
    r = L / math.sqrt(2)
    for sx in (-1, 1):
        # The arm from the pivot out and down at 45 degrees, its ball at the end.
        lo, hi = ((8 - L, 11.5, 7.5), (8, 12.5, 8.5)) if sx < 0 else ((8, 11.5, 7.5), (8 + L, 12.5, 8.5))
        m.box('arm', lo, hi, {'*': arm}, rotation={'angle': 45 * -sx, 'axis': 'z', 'origin': [8, 12, 8]})
        bx, by = 8 + sx * r, 12 - r
        m.box('ball', (bx - 1.5, by - 1.5, 6.5), (bx + 1.5, by + 1.5, 9.5), {'*': ('engine_brass', BALL)})
        # The link from the sleeve up to the arm's middle.
        lo, hi = ((8 - 3, 7.25, 7.75), (8, 8.25, 8.25)) if sx < 0 else ((8, 7.25, 7.75), (8 + 3, 8.25, 8.25))
        m.box('link', lo, hi, {'*': arm}, rotation={'angle': 45 * sx, 'axis': 'z', 'origin': [8, 7.75, 8]})
    return m


def governor_base():
    """From above: the base plate (3 to 13) with a bolt at each corner, the gear box's lid (6 to 10)."""
    rnd = random.Random(71)
    px = grid(PAINT[1])
    painted(px, cells(3, 3, 13, 13), rnd)
    for x, y in ((4, 4), (11, 4), (4, 11), (11, 11)):
        bolt(px, x, y)
    painted(px, cells(6, 6, 10, 10), rnd)
    put(px, 6, 6, STEEL[3])
    return px


# ---- the flywheel ----

RIM = (19.5, 23.0)  # the rim's inside and outside radius
RIM_Y = (4, 12)
ARM_Y = (6, 10)
HALF = 23.0 * math.tan(math.radians(11.25)) + 0.05  # half a 16-gon's side at the rim's outside


def flywheel_parts(m, still=False):
    """The hub and shaft (and unless still, the arms and the rim) into a model about Y."""
    o = [8, 8, 8]
    shaft = {'*': ('engine_steel', SHAFT_SIDE, 90), 'up': ('engine_steel', SHAFT_END), 'down': ('engine_steel', SHAFT_END)}
    m.box('shaft', (6, 0, 6), (10, 16, 10), shaft)
    hub = {'*': ('flywheel', region(9, 2, 15, 6)), 'up': ('flywheel', region(9, 6, 16, 13)),
           'down': ('flywheel', region(9, 6, 16, 13))}
    m.box('hub', (4.5, 4, 4.5), (11.5, 12, 11.5), hub)
    m.box('hub', (4.5, 4.1, 4.5), (11.5, 11.9, 11.5), hub, rotation={'angle': 45, 'axis': 'y', 'origin': o})
    if still:
        return
    face_x = ('flywheel', region(9, 0, 15, 2))
    face_z = ('flywheel', region(9, 0, 15, 2), 90)
    side = ('flywheel', region(9, 2, 15, 6))
    reach = RIM[0] + 1
    for ang in (0, 45):
        rot = {'angle': ang, 'axis': 'y', 'origin': o} if ang else None
        m.box('arm', (8 - reach, ARM_Y[0], 7), (8 + reach, ARM_Y[1], 9),
              {'up': face_x, 'down': face_x, 'north': side, 'south': side}, rotation=rot)
        m.box('arm', (7, ARM_Y[0], 8 - reach), (9, ARM_Y[1], 8 + reach),
              {'up': face_z, 'down': face_z, 'east': side, 'west': side}, rotation=rot)
    flat = region(0, 0, 9, 3.5)
    outer = region(0, 4, 9, 12)
    inner = region(0, 12, 9, 16)
    a, b = RIM
    y0, y1 = RIM_Y
    for ang in (0, 22.5, -22.5):
        rot = {'angle': ang, 'axis': 'y', 'origin': o} if ang else None
        for s in (1, -1):
            z0, z1 = (8 + a, 8 + b) if s > 0 else (8 - b, 8 - a)
            out_face, in_face = ('south', 'north') if s > 0 else ('north', 'south')
            m.box('rim', (8 - HALF, y0, z0), (8 + HALF, y1, z1),
                  {out_face: ('flywheel', outer), in_face: ('flywheel', inner), 'up': ('flywheel', flat),
                   'down': ('flywheel', flat), 'east': ('flywheel', region(0, 4, 3.5, 12)),
                   'west': ('flywheel', region(0, 4, 3.5, 12))}, rotation=rot)
    for ang in (0, 22.5, -22.5, 45, -45):
        rot = {'angle': ang, 'axis': 'y', 'origin': o} if ang else None
        for s in (1, -1):
            x0, x1 = (8 + a, 8 + b) if s > 0 else (8 - b, 8 - a)
            out_face, in_face = ('east', 'west') if s > 0 else ('west', 'east')
            m.box('rim', (x0, y0, 8 - HALF), (x1, y1, 8 + HALF),
                  {out_face: ('flywheel', outer), in_face: ('flywheel', inner), 'up': ('flywheel', flat, 90),
                   'down': ('flywheel', flat, 90), 'north': ('flywheel', region(0, 4, 3.5, 12)),
                   'south': ('flywheel', region(0, 4, 3.5, 12))}, rotation=rot)


def flywheel_models():
    rotor = Model(tex('flywheel', 'engine_steel'), 'concord:block/flywheel', parent=None)
    flywheel_parts(rotor)
    still = Model(tex('flywheel', 'engine_steel'), 'concord:block/flywheel')
    flywheel_parts(still, still=True)
    return rotor, still


def flywheel_tex():
    """The rim and arms, no light from one side (it turns). Columns 0-8: rows 0-3 the rim's flat face (outer
    edge to inner, dark at both), rows 4-11 its turned outside (bright, lines round it), rows 12-15 its
    inside. Columns 9-15: rows 0-1 an arm's face, rows 2-5 its side (and the hub's sides), rows 6-12 the hub's
    end round the shaft."""
    rnd = random.Random(81)
    px = grid(PAINT[2])
    for x in range(9):
        for y, c in enumerate((PAINT[1], PAINT[3], PAINT[2], PAINT[1])):
            put(px, x, y, c)
        for y in range(4, 12):
            c = IRON[4] if y in (6, 9) else IRON[3]
            if y in (4, 11):
                c = IRON[2]
            if rnd.random() < 0.12:
                c = IRON[4]
            put(px, x, y, c)
        for y in range(12, 16):
            put(px, x, y, PAINT[1] if rnd.random() < 0.7 else PAINT[0])
    for x in range(9, 16):
        put(px, x, 0, PAINT[3])
        put(px, x, 1, PAINT[2])
        for y, c in zip(range(2, 6), (PAINT[1], PAINT[2], PAINT[2], PAINT[1])):
            put(px, x, y, c)
    for y in range(6, 13):
        for x in range(9, 16):
            d = math.hypot(x - 12, y - 9)
            c = PAINT[2]
            if d > 3.2:
                c = PAINT[1]
            elif 2.2 < d <= 3.2:
                c = IRON[3]  # the turned boss round the shaft
            elif d <= 2.2:
                c = IRON[2]
            put(px, x, y, c)
    return px


def flywheel_icon():
    """Face on, centred on a pixel (7, 7) so the arms fall on clean lines: a dark outline, the turned rim
    lit from the top left, eight maroon arms, the hub and the shaft's end."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    c = 7

    def at(x, y, col):
        img.putpixel((x, y), col + (255,))

    for y in range(N):
        for x in range(N):
            dx, dy = x - c, y - c
            r = math.hypot(dx, dy)
            lit = -(dx + dy) / ((r or 1) * math.sqrt(2))
            if r > 7.45:
                continue
            if r > 6.6:
                at(x, y, PAINT[0])
            elif r > 5.5:
                at(x, y, IRON[4] if lit > 0.4 else IRON[3] if lit > -0.4 else IRON[2])
            elif r > 4.6:
                at(x, y, PAINT[1])
            elif r <= 1.0:
                at(x, y, STEEL[3] if dx + dy < 0 else STEEL[2] if dx + dy == 0 else STEEL[1])
            elif r <= 2.3:
                at(x, y, PAINT[4] if lit > 0.3 else PAINT[3])
            elif dx == 0 or dy == 0 or abs(dx) == abs(dy):
                at(x, y, PAINT[3] if lit > 0 else PAINT[2])
    return img


# ---- blockstates and item models ----

# The blockstate's turn taking a part from the north face to each inlet face (x first, then y).
INLET_TURN = {'north': {}, 'east': {'y': 90}, 'south': {'y': 180}, 'west': {'y': 270}, 'up': {'x': 270}, 'down': {'x': 90}}
FACE_DIR = {'north': (0, 0, -1), 'south': (0, 0, 1), 'east': (1, 0, 0), 'west': (-1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}
OPPOSITE = {'north': 'south', 'south': 'north', 'east': 'west', 'west': 'east', 'up': 'down', 'down': 'up'}
INLETS = {'y': ('north', 'south', 'east', 'west'), 'x': ('north', 'south', 'up', 'down'), 'z': ('east', 'west', 'up', 'down')}


def turn(apply):
    """A blockstate entry's x and y as a 3 x 3 turn (model to world, about the block's middle), as the game
    applies them: x first, then y."""
    import joinery as jn
    return jn.roty(-math.radians(apply.get('y', 0))) @ jn.rotx(-math.radians(apply.get('x', 0)))


def parts_for(state, props):
    """The (model name, turn) pairs a multipart blockstate draws for some properties."""
    out = []
    for p in state['multipart']:
        if all(props.get(k) in str(v).split('|') for k, v in p['when'].items()):
            out.append((p['apply']['model'].split('/')[-1], turn(p['apply'])))
    return out


def check(states, ms):
    """Every valid axis and inlet shows one body, the chest on the inlet face and the exhaust opposite."""
    import numpy as np
    for k in ('small', 'large'):
        for axis, inlets in INLETS.items():
            for inlet in inlets:
                got = parts_for(states[f'{k}_cylinder'], {'axis': axis, 'inlet': inlet, 'cutoff': '0'})
                names = sorted(n for n, _ in got)
                ports = [n for n in names if n.endswith(('_chest', '_exhaust'))]
                assert len(got) == 3 and ports == [f'{k}_cylinder_chest', f'{k}_cylinder_exhaust'], (k, axis, inlet, names)
                for name, M in got:
                    if name.endswith(('_chest', '_exhaust')):
                        es = ms[name]['elements']
                        mid = sum((np.array(e['from']) + np.array(e['to'])) / 2 for e in es) / len(es) - 8
                        d = M @ mid
                        i = int(np.argmax(np.abs(d)))
                        out = tuple(int(np.sign(d[j])) if j == i else 0 for j in range(3))
                        want = inlet if name.endswith('_chest') else OPPOSITE[inlet]
                        assert out == FACE_DIR[want], (k, axis, inlet, name, out)


def blockstates():
    out = {}
    out['engine_bed'] = {'variants': {'axis=x': {'model': 'concord:block/engine_bed'},
                                      'axis=z': {'model': 'concord:block/engine_bed', 'y': 90}}}
    out['crosshead_guide'] = {'variants': {'axis=z': {'model': 'concord:block/crosshead_guide'},
                                           'axis=x': {'model': 'concord:block/crosshead_guide', 'y': 90}}}
    for k in ('small', 'large'):
        # The body by axis; the chest (drawn on the north face) and the exhaust (on the south) both turned so
        # north goes to the inlet face, which puts the exhaust on the face opposite.
        lying = f'concord:block/{k}_cylinder' + ('_lying' if k == 'small' else '')
        parts = [{'when': {'axis': 'y'}, 'apply': {'model': f'concord:block/{k}_cylinder'}},
                 {'when': {'axis': 'z'}, 'apply': {'model': lying, 'x': 90}},
                 {'when': {'axis': 'x'}, 'apply': {'model': lying, 'x': 90, 'y': 90}}]
        for part in ('chest', 'exhaust'):
            for face, turn in INLET_TURN.items():
                parts.append({'when': {'inlet': face}, 'apply': {'model': f'concord:block/{k}_cylinder_{part}', **turn}})
        out[f'{k}_cylinder'] = {'multipart': parts}
    out['governor'] = {'variants': {f'speed={s}': {'model': 'concord:block/governor'} for s in range(6)}}
    out['flywheel'] = {'variants': {'axis=y': {'model': 'concord:block/flywheel'},
                                    'axis=z': {'model': 'concord:block/flywheel', 'x': 90},
                                    'axis=x': {'model': 'concord:block/flywheel', 'x': 90, 'y': 90}}}
    return out


def items(ms):
    out = {k: {'parent': 'concord:block/' + k} for k in ('engine_bed', 'crosshead_guide', 'governor')}
    out['flywheel'] = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/flywheel'}}
    return out


def cylinder_items(ms):
    """The cylinders' icons: standing, the chest on the north (seen in the inventory) and the exhaust south."""
    out = {}
    for k in ('small', 'large'):
        parts = [ms[f'{k}_cylinder'], ms[f'{k}_cylinder_chest'], ms[f'{k}_cylinder_exhaust']]
        textures = {}
        for m in parts:
            textures.update(m['textures'])
        textures['particle'] = parts[0]['textures']['particle']
        out[f'{k}_cylinder'] = {'parent': 'minecraft:block/block', 'textures': textures,
                                'elements': [e for m in parts for e in m['elements']]}
    return out


# ---- main and the sheet ----

def textures():
    t = {
        'engine_steel': steel(), 'engine_brass': brass(), 'engine_iron': iron(), 'engine_paint': paint(),
        'engine_bed_side': bed_side(), 'engine_bed_end': bed_end(), 'engine_bed_top': bed_top(),
        'cylinder_lagging': lagging(), 'cylinder_small_side': cyl_side(False), 'cylinder_small_end': cyl_end(False),
        'cylinder_large_side': cyl_side(True), 'cylinder_large_end': cyl_end(True),
        'cylinder_small_chest': chest_tex(False), 'cylinder_large_chest': chest_tex(True), 'cylinder_exhaust': exhaust_tex(),
        'crosshead_guide_side': guide_side(), 'crosshead_guide_end': guide_end(), 'crosshead_guide_top': guide_top(),
        'governor_base': governor_base(), 'flywheel': flywheel_tex(),
    }
    return {k: image(v) for k, v in t.items()}


def models():
    rotor, still = flywheel_models()
    return {
        'engine_bed': bed_model().json(),
        'small_cylinder': cylinder_model(False).json(),
        'small_cylinder_lying': cylinder_model(False, lying=True).json(),
        'large_cylinder': cylinder_model(True).json(),
        'small_cylinder_chest': chest_model(False).json(),
        'small_cylinder_exhaust': exhaust_model(False).json(),
        'large_cylinder_chest': chest_model(True).json(),
        'large_cylinder_exhaust': exhaust_model(True).json(),
        'crosshead_guide': guide_model().json(),
        'governor': governor_model().json(),
        'flywheel_rotor': rotor.json(),
        'flywheel': still.json(),
    }


def write_json(path, obj, pretty=False):
    with open(path, 'w', newline='\n') as fh:
        fh.write(dump(obj) if not pretty else json.dumps(obj, indent=2) + '\n')


def main(out):
    for sub in ('models/block', 'models/item', 'blockstates'):
        os.makedirs(os.path.join(out, sub), exist_ok=True)
    tx = textures()
    for k, im in tx.items():
        im.save(os.path.join(out, k + '.png'))
    icon = flywheel_icon()
    icon.save(os.path.join(out, 'flywheel_item.png'))
    ms = models()
    for k, m in ms.items():
        write_json(os.path.join(out, 'models', 'block', k + '.json'), m)
    for k, m in items(ms).items():
        write_json(os.path.join(out, 'models', 'item', k + '.json'), m, pretty=True)
    for k, m in cylinder_items(ms).items():
        write_json(os.path.join(out, 'models', 'item', k + '.json'), m)
    states = blockstates()
    for k, m in states.items():
        write_json(os.path.join(out, 'blockstates', k + '.json'), m, pretty=True)
    check(states, ms)
    sheet(out, tx, icon, ms, states)


def sheet(out, tx, icon, ms, states):
    import numpy as np
    import joinery as jn
    T = jn.resolver(tx)
    I = np.eye(3)
    k = 8
    flat = [im.resize((N * k, N * k), Image.NEAREST) for im in list(tx.values()) + [icon]]
    rows = [jn.labelled(flat[:10]), jn.labelled(flat[10:])]

    def block(name, at=(0, 0, 0), **props):
        """A cylinder as its blockstate draws it, for the scene."""
        return [(ms[n], T, at, M) for n, M in parts_for(states[name], props)]

    single = [
        [(ms['engine_bed'], T, (0, 0, 0), I)],
        [(ms['crosshead_guide'], T, (0, 0, 0), I)],
        [(ms['governor'], T, (0, 0, 0), I)],
        [(cylinder_items(ms)['small_cylinder'], T, (0, 0, 0), I)],
        [(cylinder_items(ms)['large_cylinder'], T, (0, 0, 0), I)],
    ]
    rows.append(jn.labelled([jn.trace(s, k=9) for s in single]))
    rows.append(jn.labelled([jn.trace(s, view=(-1.2, 0.7, 1), k=9) for s in single]))
    # Each cylinder by its blockstate: axis=y inlet north and east, axis=z inlet up and east, axis=x inlet
    # north; from the north east (top row) and the south west (under it).
    cases = (('y', 'north'), ('y', 'east'), ('z', 'up'), ('z', 'east'), ('x', 'north'))
    for k2 in ('small', 'large'):
        for view in ((1, 1.1, -1), (-1.2, 0.7, 1)):
            rows.append(jn.labelled([jn.trace(block(f'{k2}_cylinder', axis=a, inlet=i, cutoff='0'), view=view, k=9)
                                     for a, i in cases]))
    fw = ms['flywheel_rotor']
    rows.append(jn.labelled([jn.trace([(fw, T, (0, 0, 0), I)], view=(0.4, 1.6, -0.6), k=5),
                             jn.trace([(fw, T, (0, 0, 0), jn.rotz(-math.pi / 2))], view=(1, 0.5, -0.8), k=5),
                             jn.trace([(ms['flywheel'], T, (0, 0, 0), I)], k=9)]))
    # The two-bed engine: shaft along x. Bed 0 carries a small cylinder standing, with the governor on it;
    # bed 1 a large cylinder lying to the north beyond its guide (rod south, toward the guide); the
    # flywheel at the west end.
    RZ = jn.rotz(-math.pi / 2)
    scene = [
        (ms['engine_bed'], T, (0, 0, 0), I),
        (ms['engine_bed'], T, (16, 0, 0), I),
        *block('small_cylinder', (0, 16, 0), axis='y', inlet='north', cutoff='0'),
        (ms['governor'], T, (0, 32, 0), I),
        (ms['crosshead_guide'], T, (16, 0, -16), I),
        *block('large_cylinder', (16, 0, -32), axis='z', inlet='up', cutoff='0'),
        (fw, T, (-16, 0, 0), RZ),
    ]
    rows.append(jn.labelled([jn.trace(scene, view=(1, 0.9, 1.3), k=5), jn.trace(scene, view=(-1, 0.8, -1.2), k=5)]))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_engine.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
