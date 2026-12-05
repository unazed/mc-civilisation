"""The surface condenser: the shell, the water box, the hotwell, and the steam trap.

python tools/textures/condenser.py <dir>   writes
  condenser_shell.png, condenser_tube_plate.png                    (block: the shell's long faces and ends)
  condenser_water_box_side.png, condenser_water_box_cover.png      (block: the water box's body)
  condenser_inlet.png, condenser_outlet.png                        (block: the water box's branches, small atlases)
  hotwell_side.png, hotwell_top.png                                (block: the hotwell)
  steam_trap_cap.png, steam_trap_side.png, steam_trap_top.png,
  steam_trap_end.png                                               (block: the steam trap's pot)
  models/block/*.json, models/item/*.json, blockstates/*.json      (all written here: copy them too)
  _condenser.png                                                   (8x sheet, ray traced; needs numpy)

Cast iron painted maroon like the engine (engine.py's ramps, bolts and gold lining), brass tube ends,
lit from the top left. The steam trap sits on the steam mains, not the engine, so it is plain cast iron.
Cooling water is marked blue-grey where it comes in and dull red where it goes out (green and orange
mean inlet and outlet for the pipes, so not those).

Shapes, as the models are built:
- condenser: a full cube, axis=x as drawn (axis=z turns it y 90). Its four long faces read
  condenser_shell (u along the axis, so it tiles down a row as one long drum), its ends the tube plate.
- condenser_water_box: a full cube, axis=x as drawn; its ends the domed cover, its long faces a short
  flanged chamber whose gold lines carry on from the shell's. condenser_water_box_inlet and _outlet are
  the branches, drawn on the north and the south face and both turned so north goes to `inlet`, so the
  outlet is always opposite. Each is a 12 px iron flange 1 px proud and an 8 px neck 2 px further out,
  banded in its colour (a pipe meets it inside the neck). check() asserts it for every valid state.
- hotwell: a full cube, the same all round: a squat tank with a gauge glass a third full and an outlet
  flange low on each side.
- steam_trap: a pot from 3 to 13, its bolted cap to the north with a stub (a flange 6 px across at z 0
  to 1, a neck 4 px across to the cap) where the steam main meets it. The blockstate turns north to `steam`.
  Its faces read their textures by where they sit, so the textures are views of the block.
"""
import json
import math
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import engine as en  # noqa: E402  the engine's paint, steel, gold line, models and checks
from engine import (PAINT, STEEL, LINE, PIT, IRON, BRASS, N, grid, put, rect, painted, cells, bolt, nut,  # noqa: E402
                    ring, image, region, crop, pos_uv, Model, tex)

COLD = [en.hexc(c) for c in ('#36475a', '#52677c', '#7088a0', '#90a8be')]  # blue-grey: water in
WARM = [en.hexc(c) for c in ('#4e1a16', '#7a2a22', '#a23c30', '#c05a48')]  # dull red: water out
GLASS = [en.hexc(c) for c in ('#2a3438', '#4a5a60', '#8aa4aa', '#c8dcdc')]  # the gauge glass, empty
WATER = [en.hexc(c) for c in ('#1c3a5c', '#2c5a86', '#4a7eac')]
FULL = [0, 0, 16, 16]


# ---- the shell ----

def shell():
    """A long face (u along the axis, v across). A cast ring section: a gold line along each side that
    carries on into the next shell, dark edges and a soft light along the upper middle so the face reads
    curved (the corners of the block turning away on both faces), and a
    low flange at each end (lit at u 0, shadowed at u 15) with a bolt every 4 rows, so a row of shells
    reads as one drum bolted from rings."""
    rnd = random.Random(101)
    px = grid()
    for y in range(N):
        for x in range(N):
            n = rnd.random()
            c = PAINT[2] if n < 0.88 else PAINT[1] if n < 0.95 else PAINT[3]
            if y in (0, 15):
                c = PAINT[0] if n < 0.7 else PAINT[1]
            elif y in (1, 14):
                c = PAINT[1]
            elif y in (5, 6) and n < 0.8:
                c = PAINT[3]
            put(px, x, y, c)
    for x in range(N):
        put(px, x, 3, LINE)
        put(px, x, 12, LINE)
    for y in range(N):
        put(px, 0, y, PAINT[3] if 1 < y < 14 else PAINT[1])
        put(px, 15, y, PAINT[0])
    for y in (4, 8, 11):
        put(px, 0, y, STEEL[2])
        put(px, 15, y, STEEL[1])
    return px


def tube_plate():
    """An end: the flanged ring of the shell with eight bolts, the tube plate inside it and the brass tube
    ends in a staggered grid, each with its dark bore below right."""
    rnd = random.Random(102)
    px = grid()
    painted(px, cells(0, 0, N, N), rnd)
    c = 7.5
    ring(px, c, c, 5.6, 7.3, PAINT)
    for a in range(8):
        t = math.radians(45 * a + 22.5)
        bolt(px, round(c + 6.4 * math.cos(t) - 0.4), round(c + 6.4 * math.sin(t) - 0.4))
    for y in range(N):
        for x in range(N):
            d = math.hypot(x - c, y - c)
            if d <= 5.5:
                put(px, x, y, IRON[1] if d > 4.7 else IRON[3] if rnd.random() < 0.85 else IRON[2])
    for y in range(N):
        for x in range(N):
            if y % 2 == 1 and (x + (y // 2) % 2 * 1) % 2 == 1 and math.hypot(x - c + 0.5, y - c + 0.5) <= 4.4:
                put(px, x, y, BRASS[3])
                put(px, x + 1, y + 1, PIT[1])
    for y in range(N):  # the plate's rim in the ring's shadow, under and right
        for x in range(N):
            d = math.hypot(x - c, y - c)
            if 4.8 < d <= 5.5 and (x - c) + (y - c) > 2:
                put(px, x, y, IRON[0])
    return px


# ---- the water box ----

def box_side():
    """A long face of the water box (u along the axis): a flange at each end with bolts, the chamber between
    with the shell's gold lines carrying on."""
    rnd = random.Random(111)
    px = grid()
    painted(px, cells(2, 0, 14, N), rnd, lit=False)
    for x in range(2, 14):
        put(px, x, 0, PAINT[0])
        put(px, x, 1, PAINT[1])
        put(px, x, 14, PAINT[1])
        put(px, x, 15, PAINT[0])
        put(px, x, 3, LINE)
        put(px, x, 12, LINE)
    for x0 in (0, 14):
        for y in range(N):
            put(px, x0, y, PAINT[4] if 0 < y < 15 else PAINT[3])
            put(px, x0 + 1, y, PAINT[2] if 0 < y < 15 else PAINT[1])
        for y in (3, 7, 11):
            bolt(px, x0, y, PAINT[1])
    for y in range(1, 15):  # the chamber in the flanges' shadow
        put(px, 2, y, PAINT[1])
        put(px, 13, y, PAINT[1])
    return px


def box_cover():
    """An end of the water box: a domed cover, lit from the top left, in a bolted flange, an eyebolt for
    lifting at the crown."""
    rnd = random.Random(112)
    px = grid()
    painted(px, cells(0, 0, N, N), rnd)
    c = 7.5
    ring(px, c, c, 0, 7.4, PAINT)
    ring(px, c, c, 0, 5.3, [PAINT[1], PAINT[2], PAINT[3], PAINT[4]])
    ring(px, c, c, 0, 3.0, [PAINT[2], PAINT[3], PAINT[3], PAINT[4]])
    for y in range(N):  # the line where the dome meets the flange
        for x in range(N):
            d = math.hypot(x - c, y - c)
            if 5.3 < d <= 6.0:
                put(px, x, y, PAINT[0] if (x - c) + (y - c) > -2 else PAINT[1])
    for a in range(8):
        t = math.radians(45 * a + 22.5)
        bolt(px, round(c + 6.7 * math.cos(t) - 0.4), round(c + 6.7 * math.sin(t) - 0.4), PAINT[1])
    rect(px, 7, 7, 9, 9, STEEL[2])
    put(px, 7, 7, STEEL[3])
    put(px, 8, 8, STEEL[1])
    put(px, 9, 9, PAINT[0])
    return px


# The branch atlases: the flange's face 12 x 12 at (0, 0) (its middle 8 x 8 is the neck's end), the
# flange's side strip standing at (12, 0) and lying at (0, 12), the neck's 2 px side strip standing at
# (13, 0) and lying at (0, 13).
FLANGE, NECK = (2, 14), (4, 12)
FL_DEPTH, NECK_DEPTH = 1, 2


def branch(band):
    """A water branch: a plain iron flange with eight bolts round the neck; the neck's end a ring of band
    colour round the dark bore; the neck's sides the band."""
    rnd = random.Random(120 + band[2][0])
    px = grid(IRON[2])
    painted(px, cells(0, 0, 12, 12), rnd, ramp=IRON)
    for x, y in ((0, 0), (5, 0), (10, 0), (0, 5), (10, 5), (0, 10), (5, 10), (10, 10)):
        bolt(px, x + (1 if x < 10 else 0), y + (1 if y < 10 else 0), IRON[1])
    c = 5.5
    for y in range(2, 10):
        for x in range(2, 10):
            dx, dy = x - c, y - c
            d = math.hypot(dx, dy)
            v = -(dx + dy) / (max(d, 0.01) * math.sqrt(2))
            if d <= 2.2:
                col = PIT[0] if dx + dy > 0 else PIT[1]
            elif d <= 3.0:
                col = band[1] if v > 0 else band[2]  # the bore's lip, lit on its far side
            elif d <= 4.4:
                col = band[3] if v > 0.4 else band[2] if v > -0.4 else band[1]
            else:
                col = band[1]
            put(px, x, y, col)
    for i in range(12):
        put(px, 12, i, IRON[1] if 0 < i < 11 else IRON[0])
        put(px, i, 12, IRON[1] if 0 < i < 11 else IRON[0])
    for i in range(8):
        for j in range(NECK_DEPTH):
            col = band[2] if rnd.random() < 0.8 else band[1]  # even both ways: the strips turn with each side
            put(px, 13 + j, i, col)
            put(px, i, 13 + j, col)
    return px


def branch_boxes(m, face, t, cull_body=False):
    """A branch on any face of the block: the flange and the neck, laid out by face so the item can carry
    them on its top and bottom without turning the model. Each side reads the strip that fits its shape
    (the strips are even along and across, so which way round doesn't matter)."""
    d = en.FACE_DIR[face]
    axis = next(i for i in range(3) if d[i])
    out = d[axis] > 0

    def box(lo_across, hi_across, depth0, depth1):
        lo, hi = [lo_across] * 3, [hi_across] * 3
        if out:
            lo[axis], hi[axis] = 16 + depth0, 16 + depth1
        else:
            lo[axis], hi[axis] = -depth1, -depth0
        return tuple(lo), tuple(hi)

    def faces(face_at, strip_v, strip_h, w, dep):
        f = {face: (t, region(face_at[0], face_at[1], face_at[0] + w, face_at[1] + w))}
        for s in en.DIRS:
            if s in (face, en.OPPOSITE[face]):
                continue
            def uv(fc, lo, hi, sv=strip_v, sh=strip_h):
                a, b = en.size(fc, lo, hi)
                if a < b:
                    return [sv[0], sv[1], sv[0] + dep, sv[1] + w]
                return [sh[0], sh[1], sh[0] + w, sh[1] + dep]
            f[s] = (t, uv)
        return f

    lo, hi = box(FLANGE[0], FLANGE[1], 0, FL_DEPTH)
    m.box('branch flange', lo, hi, faces((0, 0), (12, 0), (0, 12), 12, FL_DEPTH), skip=(en.OPPOSITE[face],))
    lo, hi = box(NECK[0], NECK[1], FL_DEPTH, FL_DEPTH + NECK_DEPTH)
    m.box('branch neck', lo, hi, faces((2, 2), (13, 0), (0, 13), 8, NECK_DEPTH), skip=(en.OPPOSITE[face],))


# ---- the hotwell ----

def hotwell_side():
    """Any side: the lid's flange along the top with its bolts, the tank's wall with a gold panel, the
    foot along the bottom; a gauge glass on the left a third full of water between two brass cocks, and
    the outlet's flange low on the right with its dark bore."""
    rnd = random.Random(131)
    px = grid()
    painted(px, cells(0, 0, N, 3), rnd)
    painted(px, cells(0, 3, N, 14), rnd)
    painted(px, cells(0, 14, N, N), rnd)
    for x in range(N):
        put(px, x, 3, PAINT[1])  # under the lid's lip
    for x in (1, 5, 10, 14):
        bolt(px, x, 1, PAINT[1])
    en.outline(px, 1, 5, 14, 12, LINE)
    for x in (2, 13):
        bolt(px, x, 14)
    # The gauge glass: brass cocks at rows 5 and 12, the glass between, water a third of the way up.
    for y in (4, 12):
        put(px, 3, y, BRASS[4] if y == 4 else BRASS[3])
        put(px, 4, y, BRASS[2])
        put(px, 5, y, PAINT[0])
    for y in range(5, 12):
        wet = y >= 10
        put(px, 3, y, (WATER[2] if wet else GLASS[3]) if y != 10 else WATER[2])
        put(px, 4, y, WATER[1] if wet else GLASS[2])
        put(px, 5, y, PAINT[0])
    put(px, 3, 9, GLASS[3])
    put(px, 4, 10, WATER[2])  # the meniscus
    # The outlet: a round iron flange near the bottom on the right, four bolts, a dark bore.
    c = (10.5, 10.5)
    for y in range(7, 14):
        for x in range(7, 14):
            dx, dy = x - c[0], y - c[1]
            dd = math.hypot(dx, dy)
            v = -(dx + dy) / (max(dd, 0.01) * math.sqrt(2))
            if dd <= 1.3:
                put(px, x, y, PIT[0] if dx + dy > 0 else PIT[1])
            elif dd <= 2.1:
                put(px, x, y, IRON[1] if v > 0 else IRON[3])
            elif dd <= 3.5:
                put(px, x, y, IRON[4] if v > 0.5 else IRON[3] if v > -0.3 else IRON[2])
            elif dd <= 4.0:
                put(px, x, y, PAINT[0] if dx + dy > 0 else PAINT[3])
    for x, y in ((8, 8), (13, 8), (8, 13), (13, 13)):
        put(px, x, y, STEEL[2])
    return px


def hotwell_top():
    """From above: the lid, bolted round its edge, the condensate's mouth in the middle (a flange round a
    dark opening) and a brass air vent in a corner."""
    rnd = random.Random(132)
    px = grid()
    painted(px, cells(0, 0, N, N), rnd)
    for x in range(1, 15):
        put(px, x, 1, PAINT[3])
        put(px, x, 14, PAINT[1])
    for y in range(1, 15):
        put(px, 1, y, PAINT[3])
        put(px, 14, y, PAINT[1])
    for x, y in ((2, 2), (7, 2), (12, 2), (2, 7), (12, 7), (2, 12), (7, 12), (12, 12)):
        bolt(px, x, y)
    # The mouth: a raised flange 6 px across with its corners cut, round a 4 px opening, the opening's
    # far lip catching the light.
    painted(px, cells(5, 5, 11, 11) - {(5, 5), (10, 5), (5, 10), (10, 10)}, rnd)
    hole = cells(6, 6, 10, 10) - {(6, 6), (9, 6), (6, 9), (9, 9)}
    for x, y in hole:
        put(px, x, y, PIT[1] if x + y < 14 else PIT[0])
    for x, y in ((8, 9), (9, 8), (9, 7), (7, 9)):
        put(px, x, y, PIT[2])
    for x, y in ((6, 6), (9, 6), (6, 9)):
        put(px, x, y, PAINT[1])
    put(px, 9, 9, PAINT[3])
    put(px, 12, 4, BRASS[4])
    put(px, 13, 4, BRASS[3])
    put(px, 12, 5, BRASS[2])
    put(px, 13, 5, BRASS[1])
    return px


# ---- the steam trap ----

POT = (3, 13)
CAP = (3, 5)    # the cap's flange, z 3 to 5 from the steam face
STUB_FL = (5, 11, 0, 1)
STUB = (6, 10, 1, 3)


def trap_cap():
    """The cap face on (north, x and y 3 to 13): a bolted round cover, lit from the top left, the stub's
    boss in its middle."""
    rnd = random.Random(141)
    px = grid(IRON[2])
    painted(px, cells(3, 3, 13, 13), rnd, ramp=IRON)
    c = 7.5
    ring(px, c, c, 0, 4.6, IRON)
    ring(px, c, c, 0, 3.2, IRON[1:])
    for x, y in ((4, 4), (11, 4), (4, 11), (11, 11)):
        put(px, x, y, STEEL[3])
        put(px, x + 1, y + 1, IRON[0])
    return px


def trap_side(rows):
    """A long side of the pot by where it sits: the cap's flange (z 3 to 5) with a bolt each end, a
    shadow line, the pot's body to its round bottom. rows False: z runs across (u) for east and west;
    rows True: z runs down (v) for up and down."""
    rnd = random.Random(142 + rows)
    px = grid(IRON[2])
    for a in range(3, 13):  # along z
        for b in range(3, 13):  # across
            n = rnd.random()
            if a < CAP[1]:
                c = IRON[4] if a == 3 else IRON[3]
                if b in (3, 12):
                    c = IRON[2]
            elif a == CAP[1]:
                c = IRON[0]
            else:
                c = IRON[2] if n < 0.82 else IRON[1] if n < 0.94 else IRON[3]
                if b == 4:
                    c = IRON[3]  # a soft light along the pot
                if b == 12 or a == 12:
                    c = IRON[1]  # its round edges turning away
            x, y = (b, a) if rows else (a, b)
            put(px, x, y, c)
    for b in (4, 11):
        x, y = (b, 4) if rows else (4, b)
        put(px, x, y, STEEL[3])
    return px


def trap_end():
    """The pot's bottom (south): plain iron with a hex drain plug in the middle."""
    rnd = random.Random(144)
    px = grid(IRON[2])
    painted(px, cells(3, 3, 13, 13), rnd, ramp=IRON)
    nut(px, 7, 7, IRON[0])
    return px


def trap_model():
    m = Model(tex('steam_trap_cap', 'steam_trap_side', 'steam_trap_top', 'steam_trap_end', 'engine_iron',
                  'cylinder_exhaust'), 'concord:block/steam_trap_side')
    lo, hi = (POT[0],) * 3, (POT[1],) * 3
    m.box('pot', lo, hi, {'north': 'steam_trap_cap', 'south': 'steam_trap_end', 'east': 'steam_trap_side',
                          'west': 'steam_trap_side', 'up': 'steam_trap_top', 'down': 'steam_trap_top'})
    a, b, z0, z1 = STUB
    m.box('stub', (a, a, z0), (b, b, z1), ('engine_iron', crop(0, 0)), skip=('north', 'south'))
    a, b, z0, z1 = STUB_FL
    # The flange's face is the small exhaust flange's (6 x 6, bolts and bore), so the two match.
    m.box('stub flange', (a, a, z0), (b, b, z1), {'*': ('engine_iron', crop(0, 0)),
                                                  'north': ('cylinder_exhaust', region(0, 0, 6, 6))},
          cull=('north',))
    return m


# ---- models ----

def cube(m, faces, name='body'):
    """A full cube reading each face's whole texture, every face culled."""
    m.box(name, (0, 0, 0), (16, 16, 16), {d: (t, lambda *_: FULL) for d, t in faces.items()}, cull=en.DIRS)


def condenser_model():
    m = Model(tex('condenser_shell', 'condenser_tube_plate'), 'concord:block/condenser_shell')
    s, e = 'condenser_shell', 'condenser_tube_plate'
    cube(m, {'north': s, 'south': s, 'up': s, 'down': s, 'east': e, 'west': e}, 'shell')
    return m


def water_box_model():
    m = Model(tex('condenser_water_box_side', 'condenser_water_box_cover'), 'concord:block/condenser_water_box_side')
    s, e = 'condenser_water_box_side', 'condenser_water_box_cover'
    cube(m, {'north': s, 'south': s, 'up': s, 'down': s, 'east': e, 'west': e}, 'water box')
    return m


def branch_model(kind, face):
    t = 'condenser_' + kind
    m = Model(tex(t), f'concord:block/{t}')
    branch_boxes(m, face, t)
    return m


def hotwell_model():
    m = Model(tex('hotwell_side', 'hotwell_top', 'engine_iron'), 'concord:block/hotwell_side')
    s = 'hotwell_side'
    cube(m, {'north': s, 'south': s, 'east': s, 'west': s, 'up': 'hotwell_top', 'down': 'engine_iron'}, 'tank')
    return m


def models():
    return {
        'condenser': condenser_model().json(),
        'condenser_water_box': water_box_model().json(),
        'condenser_water_box_inlet': branch_model('inlet', 'north').json(),
        'condenser_water_box_outlet': branch_model('outlet', 'south').json(),
        'hotwell': hotwell_model().json(),
        'steam_trap': trap_model().json(),
    }


# ---- blockstates and item models ----

INLETS = {'x': ('north', 'south', 'up', 'down'), 'z': ('east', 'west', 'up', 'down')}


def blockstates():
    out = {}
    out['condenser'] = {'variants': {'axis=x': {'model': 'concord:block/condenser'},
                                     'axis=z': {'model': 'concord:block/condenser', 'y': 90}}}
    # The body by axis; the inlet branch (drawn on the north face) and the outlet (on the south) both
    # turned so north goes to the inlet face, which puts the outlet on the face opposite.
    parts = [{'when': {'axis': 'x'}, 'apply': {'model': 'concord:block/condenser_water_box'}},
             {'when': {'axis': 'z'}, 'apply': {'model': 'concord:block/condenser_water_box', 'y': 90}}]
    for part in ('inlet', 'outlet'):
        for face, turn in en.INLET_TURN.items():
            parts.append({'when': {'inlet': face}, 'apply': {'model': f'concord:block/condenser_water_box_{part}', **turn}})
    out['condenser_water_box'] = {'multipart': parts}
    out['hotwell'] = {'variants': {'': {'model': 'concord:block/hotwell'}}}
    out['steam_trap'] = {'variants': {f'steam={f}': {'model': 'concord:block/steam_trap', **t}
                                      for f, t in en.INLET_TURN.items()}}
    return out


def items():
    """Block items. The water box's carries its body as axis=x with the inlet down and the outlet up,
    built in place rather than turned."""
    out = {k: {'parent': 'concord:block/' + k} for k in ('condenser', 'hotwell', 'steam_trap')}
    body = water_box_model().json()
    m = Model(dict(body['textures'], **tex('condenser_inlet', 'condenser_outlet')), body['textures']['particle'])
    m.elements = list(body['elements'])
    branch_boxes(m, 'down', 'condenser_inlet')
    branch_boxes(m, 'up', 'condenser_outlet')
    out['condenser_water_box'] = m.json()
    return out


def check(states, ms, out):
    """Every valid axis and inlet shows one body, the inlet branch on the inlet face and the outlet
    opposite; every steam face takes the trap's stub there; every model a blockstate names was written."""
    import numpy as np

    def toward(model, M):
        es = [e for e in model['elements'] if 'branch' in e['__comment'] or 'stub' in e['__comment']]
        mid = sum((np.array(e['from']) + np.array(e['to'])) / 2 for e in es) / len(es) - 8
        d = M @ mid
        i = int(np.argmax(np.abs(d)))
        return tuple(int(np.sign(d[j])) if j == i else 0 for j in range(3))

    for axis, inlets in INLETS.items():
        for inlet in inlets:
            got = en.parts_for(states['condenser_water_box'], {'axis': axis, 'inlet': inlet})
            names = sorted(n for n, _ in got)
            assert names == ['condenser_water_box', 'condenser_water_box_inlet', 'condenser_water_box_outlet'], (axis, inlet, names)
            for name, M in got:
                if name != 'condenser_water_box':
                    want = inlet if name.endswith('_inlet') else en.OPPOSITE[inlet]
                    assert toward(ms[name], M) == en.FACE_DIR[want], (axis, inlet, name)
    for face in en.DIRS:
        v = states['steam_trap']['variants'][f'steam={face}']
        assert toward(ms['steam_trap'], en.turn(v)) == en.FACE_DIR[face], face
    for st in states.values():
        for v in list(st.get('variants', {}).values()) + [p['apply'] for p in st.get('multipart', [])]:
            path = os.path.join(out, 'models', 'block', v['model'].split('/')[-1] + '.json')
            assert os.path.exists(path), path


# ---- main and the sheet ----

def textures():
    t = {
        'condenser_shell': shell(), 'condenser_tube_plate': tube_plate(),
        'condenser_water_box_side': box_side(), 'condenser_water_box_cover': box_cover(),
        'condenser_inlet': branch(COLD), 'condenser_outlet': branch(WARM),
        'hotwell_side': hotwell_side(), 'hotwell_top': hotwell_top(),
        'steam_trap_cap': trap_cap(), 'steam_trap_side': trap_side(False), 'steam_trap_top': trap_side(True),
        'steam_trap_end': trap_end(),
    }
    return {k: image(v) for k, v in t.items()}


def main(out):
    for sub in ('models/block', 'models/item', 'blockstates'):
        os.makedirs(os.path.join(out, sub), exist_ok=True)
    tx = textures()
    for k, im in tx.items():
        im.save(os.path.join(out, k + '.png'))
    ms = models()
    for k, m in ms.items():
        en.write_json(os.path.join(out, 'models', 'block', k + '.json'), m)
    its = items()
    for k, m in its.items():
        en.write_json(os.path.join(out, 'models', 'item', k + '.json'), m, pretty='elements' not in m)
    states = blockstates()
    for k, m in states.items():
        en.write_json(os.path.join(out, 'blockstates', k + '.json'), m, pretty=True)
    check(states, ms, out)
    sheet(out, tx, ms, states, its)


def sheet(out, tx, ms, states, its):
    import numpy as np
    import joinery as jn
    T = jn.resolver(tx)
    I = np.eye(3)
    k = 8
    flat = [im.resize((N * k, N * k), Image.NEAREST) for im in tx.values()]
    rows = [jn.labelled(flat[:6]), jn.labelled(flat[6:])]

    def block(name, at=(0, 0, 0), **props):
        st = states[name]
        if 'multipart' in st:
            return [(ms[n], T, at, M) for n, M in en.parts_for(st, props)]
        key = ','.join(f'{a}={b}' for a, b in props.items())
        v = st['variants'][key]
        return [(ms[v['model'].split('/')[-1]], T, at, en.turn(v))]

    items_row = [[(ms['condenser'], T, (0, 0, 0), I)], [(its['condenser_water_box'], T, (0, 0, 0), I)],
                 [(ms['hotwell'], T, (0, 0, 0), I)], [(ms['steam_trap'], T, (0, 0, 0), I)]]
    rows.append(jn.labelled([jn.trace(s, k=9) for s in items_row]))
    rows.append(jn.labelled([jn.trace(s, view=(-1.2, 0.7, 1), k=9) for s in items_row]))
    # The water box by its blockstate: axis x with the inlet north and up, axis z with east and down.
    cases = (('x', 'north'), ('x', 'up'), ('z', 'east'), ('z', 'down'))
    rows.append(jn.labelled([jn.trace(block('condenser_water_box', axis=a, inlet=i), k=9) for a, i in cases]))
    # The steam trap toward each face.
    rows.append(jn.labelled([jn.trace(block('steam_trap', steam=f), k=7) for f in en.DIRS]))
    # A condenser: three shells along x, a water box on the east end (in from below, out on top), the hotwell
    # under the middle shell; then the same along z.
    def plant(axis):
        step = (16, 0, 0) if axis == 'x' else (0, 0, 16)
        sc = []
        for i in range(3):
            sc += block('condenser', (step[0] * i, 16, step[2] * i), axis=axis)
        sc += block('condenser_water_box', (step[0] * 3, 16, step[2] * 3), axis=axis, inlet='down')
        sc += block('hotwell', (step[0], 0, step[2]))
        return sc
    rows.append(jn.labelled([jn.trace(plant('x'), view=(1, 0.8, -1.3), k=5), jn.trace(plant('z'), view=(1.3, 0.8, -1), k=5),
                             jn.trace(plant('x'), view=(-1, 0.8, 1.3), k=5)]))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_condenser.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
