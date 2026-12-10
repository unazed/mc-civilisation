"""The by-product coke oven's own blocks and its gas cooler's: the offtake in the oven's roof, the heating wall
with its gas burner, the gas outlet on the condenser shell and the tar tap under the hotwell.

python tools/textures/byproduct.py <dir>   writes
  offtake_side.png, offtake_top.png, offtake_bottom.png                           (textures/block)
  heating_wall.png, heating_wall_lit.png                                          (textures/block)
  gas_outlet_back.png, gas_outlet_front.png, gas_outlet_side.png                  (textures/block)
  tar_tap_side.png, tar_tap_top.png                                               (textures/block)
  models/block/offtake.json, heating_wall.json, heating_wall_lit.json, gas_outlet.json, tar_tap.json
  models/item/offtake.json, heating_wall.json, gas_outlet.json, tar_tap.json
  blockstates/offtake.json, heating_wall.json, gas_outlet.json, tar_tap.json
  _byproduct.png                                                                  (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

The oven's blocks are coking.py's firebrick in the kiln's bond, with pump.py's cast iron; the cooler's are
condenser.py's maroon paint, steel bolts and plain iron flanges, so each sits in with its neighbours. Tar is
near black with a cold sheen, so it reads wet against the maroon.

Shapes, as the models are built:
- offtake: a cube_bottom_top. The sides firebrick under a riveted iron band near the top; the top a round
  pipe socket, its bore 6 px across (the large pipe's size), in a dark iron ring; the bottom the chamber's
  roof, sooted, a dark opening through it.
- heating_wall: a cube_all of firebrick, a small iron burner plate in the middle with a slot; lit=true is
  heating_wall_lit, the slot aglow.
- gas_outlet: a cube with the round pipe flange (gas_outlet_front) on north and the plain flange plate
  (gas_outlet_back) on south, riveted plate the rest. The blockstate turns north to the face opposite
  `facing`, so the back lies on the shell and the item shows the flange. uvlock keeps the plates lit from
  the top left whichever way it's turned. check() asserts it for every facing.
- tar_tap: the hotwell's tank in miniature: sides with tar run down from the top edge, the top a grating
  full of tar, the bottom engine_iron as the hotwell's is.
"""
import math
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import coking  # noqa: E402  firebrick, its bond and soot
import engine as en  # noqa: E402  the paint, steel, bolts
import forestry  # noqa: E402  the tracer, the vanilla texture reader, the json writer
import kiln  # noqa: E402  the hole's tones, the preview helpers
from blocks import N, R, FLAME  # noqa: E402
from firebox import IRON  # noqa: E402  cast iron, as coking.py's
from kiln import HOLE, mix, polar  # noqa: E402
from engine import PAINT, STEEL, LINE, PIT, grid, put, painted, cells, bolt  # noqa: E402

# Tar, dark to light: brown black, a cold grey sheen where it's wet and catches the light.
TAR = R('#0a0807', '#16120f', '#221c17', '#3b3631', '#77736c')

BORE = 3.2  # the offtake socket's bore, as a radius: 6 px across, as the large pipe
SOCKET = 5.4  # its ring's outside
BAND = (2, 4)  # the offtake's band: its top and bottom rows
PORT = (5, 5, 6, 6)  # the burner plate: column, row, width, height
SLOT = (6, 7, 4, 2)  # its slot: column, row, width, height


# ---- the offtake ----

def offtake_side():
    """Firebrick under a band of dark iron near the top (lit along its top edge, a rivet every 4 px, its foot in
    shadow, a little shadow cast on the brick under it); soot over the brick, more up toward the band."""
    soot = coking.grime(201, 0.1, 0.35)
    px = coking.lay(coking.bond_names(), 201, soot=lambda x, y: soot(x, y) + (0.12 if y < 8 else 0.0))
    top, bottom = BAND
    rnd = random.Random(202)
    for x in range(N):
        for y in range(top, bottom + 1):
            if y == top:
                c = IRON[3]
            elif y == bottom:
                c = IRON[0]
            else:
                c = IRON[2] if rnd.random() < 0.8 else IRON[1]
            px[y][x] = c
        px[bottom + 1][x] = kiln.scale(px[bottom + 1][x], 0.72)
    for x in (1, 5, 9, 13):  # rivets, spaced so they run on round the corners and along a row
        px[top + 1][x] = IRON[4]
        px[top + 1][x + 1] = IRON[0]
    return px


def socket_names(bore, ring):
    """The bond round a round opening: 'hole' inside bore, 'iron' out to ring (none if ring is 0), a mortar
    joint round that, the bond beyond."""
    names = coking.bond_names()
    out = max(bore, ring)
    for y in range(N):
        for x in range(N):
            r = polar(x, y)[0]
            if r < bore:
                names[y][x] = 'hole'
            elif r < out:
                names[y][x] = 'iron'
    edge = [(x, y) for y in range(N) for x in range(N) if names[y][x] in ('hole', 'iron')]
    for x, y in edge:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            qx, qy = x + dx, y + dy
            if names[qy][qx] not in ('hole', 'iron'):
                names[qy][qx] = None
    return names


def offtake_top():
    """The pipe socket: a dark iron ring standing proud (its outside lit top left, its inner lip lit bottom
    right where the light falls in), a black bore, soot on the brick round it."""
    names = socket_names(BORE, SOCKET)

    def soot(x, y):
        return 0.15 + max(0.0, 0.4 * (1 - (polar(x, y)[0] - SOCKET) / 3))
    px = coking.lay([[None if n in ('hole', 'iron') else n for n in row] for row in names], 211, soot=soot)
    for y in range(N):
        for x in range(N):
            if names[y][x] != 'iron':
                continue
            r, _, dx, dy = polar(x, y)
            facing = -(dx + dy) / (r * 1.414)  # 1 where the outward side faces the light
            if r > (BORE + SOCKET) / 2:
                c = IRON[3] if facing > 0.35 else IRON[0] if facing < -0.35 else IRON[2]
            else:
                c = IRON[2] if facing < -0.35 else IRON[0] if facing > 0.35 else IRON[1]
            px[y][x] = c
    for y in range(N):  # the bore: black, its top left under the lip, a dim glint of the pipe's wall bottom right
        for x in range(N):
            if names[y][x] == 'hole':
                r, _, dx, dy = polar(x, y)
                px[y][x] = PIT[2] if dx + dy > 2.5 and r > BORE - 1 else HOLE[0]
    return px


def offtake_bottom():
    """From the chamber: firebrick sooted dark, nearly black round the opening, the opening black."""
    names = socket_names(BORE, 0)

    def soot(x, y):
        return max(0.45 + 0.25 * coking.wave(221, x, y), 1.0 - (polar(x, y)[0] - BORE) / 4)
    px = coking.lay([[None if n == 'hole' else n for n in row] for row in names], 221, soot=soot)
    coking.hole(px, names, HOLE[2])
    return px


# ---- the heating wall ----

def heating_wall(lit):
    """Firebrick, a little sooted, with the burner's square iron plate in the middle (in a mortar joint, lit
    top left, a rivet in each corner) and a slot across it: dark when out, glowing when lit, the glow warming
    the plate's edges round it."""
    names = coking.bond_names()
    px0, py0, pw, ph = PORT
    for y in range(py0 - 1, py0 + ph + 1):
        for x in range(px0 - 1, px0 + pw + 1):
            inside = px0 <= x < px0 + pw and py0 <= y < py0 + ph
            names[y][x] = 'plate' if inside else None
    soot = coking.grime(231, 0.05, 0.25)

    def sooty(x, y):  # a little more just over the port, where the burner's heat has smoked it
        near = px0 - 1 <= x <= px0 + pw and y < py0
        return soot(x, y) + (0.15 if near else 0.0)
    px = coking.lay([[None if n == 'plate' else n for n in row] for row in names], 231, soot=sooty)
    rnd = random.Random(232)
    plate = cells(px0, py0, px0 + pw, py0 + ph)
    for x, y in plate:
        up, left = (x, y - 1) not in plate, (x - 1, y) not in plate
        down, right = (x, y + 1) not in plate, (x + 1, y) not in plate
        c = IRON[2] if rnd.random() < 0.85 else IRON[1]
        if up or left:
            c = IRON[4] if up and left else IRON[3]
        if down or right:
            c = IRON[1] if not (up or left) else IRON[2]
        px[y][x] = c
    for x, y in ((px0 + 1, py0 + 1), (px0 + pw - 2, py0 + 1), (px0 + 1, py0 + ph - 2), (px0 + pw - 2, py0 + ph - 2)):
        px[y][x] = IRON[4]
    sx, sy, sw, sh = SLOT
    for x in range(sx, sx + sw):
        px[sy - 1][x] = IRON[0]  # the plate's lip over the slot, in shadow
        for j in range(sh):
            y = sy + j
            if lit:
                mid = 0 < x - sx < sw - 1
                c = (FLAME[5] if mid else FLAME[4]) if j == sh - 1 else (FLAME[4] if mid else FLAME[3])
            else:
                c = HOLE[0] if j == 0 else HOLE[1]
            px[y][x] = c
        if lit:  # the reveal under the slot, lit by it
            px[sy + sh][x] = mix(IRON[3], FLAME[3], 0.45)
    if lit:
        for y in range(sy, sy + sh):  # the slot's ends warm the plate beside them
            px[y][sx - 1] = mix(px[y][sx - 1], FLAME[2], 0.45)
            px[y][sx + sw] = mix(px[y][sx + sw], FLAME[2], 0.45)
        px[sy - 1][sx + 1] = mix(IRON[0], FLAME[1], 0.5)
        px[sy - 1][sx + 2] = mix(IRON[0], FLAME[1], 0.5)
    return px


# ---- the gas outlet ----

def plate_ground(seed):
    """A painted plate: the whole face one casting, lit top and left, shadowed bottom and right."""
    px = grid()
    painted(px, cells(0, 0, N, N), random.Random(seed))
    return px


def outlet_front():
    """The pipe flange: a round plain iron flange on the painted plate, eight bolts round it, a raised boss
    and a dark bore 6 px across (the large pipe's size) whose far lip catches the light."""
    px = plate_ground(241)
    c = 7.5
    en.ring(px, c, c, 4.0, 7.0, IRON)
    for y in range(N):  # the flange's edge: shadow bottom right where it stands off the plate
        for x in range(N):
            d = ((x - c) ** 2 + (y - c) ** 2) ** 0.5
            if 7.0 < d <= 7.7 and (x - c) + (y - c) > 1:
                put(px, x, y, PAINT[0])
    en.ring(px, c, c, 3.0, 4.0, [IRON[1], IRON[2], IRON[3], IRON[4]])
    for y in range(N):
        for x in range(N):
            dx, dy = x - c, y - c
            d = (dx * dx + dy * dy) ** 0.5
            if d < 3.0:
                put(px, x, y, PIT[2] if dx + dy > 2.2 else PIT[0] if dx + dy < 0 else PIT[1])
    for a in range(8):  # bolts well inside the rim, so it stays round
        t = math.radians(45 * a + 22.5)
        bolt(px, round(c + 5.4 * math.cos(t) - 0.4), round(c + 5.4 * math.sin(t) - 0.4), IRON[1])
    return px


def outlet_back():
    """The face on the shell: a plain flange plate, a raised rim round its edge with a bolt in each corner and
    one in the middle of each side, the gasket's dark line inside it."""
    px = plate_ground(242)
    for i in range(1, N - 1):
        put(px, i, 2, PAINT[0])
        put(px, i, 13, PAINT[3])
        put(px, 2, i, PAINT[0])
        put(px, 13, i, PAINT[3])
    inner = cells(3, 3, 13, 13)
    painted(px, inner, random.Random(243), lit=False)
    for x, y in ((1, 1), (7, 1), (13, 1), (1, 7), (13, 7), (1, 13), (7, 13), (13, 13)):
        bolt(px, x, y, PAINT[1])
    return px


def outlet_side():
    """Riveted plate: a lap seam round the edge (lit top and left, dark bottom and right), a row of rivets
    inside it every 3 px, corner to corner, a gold line round the panel as the hotwell has."""
    px = plate_ground(244)
    for i in (1, 4, 7, 10, 13):  # rivets: steel heads with their shadow under right
        for x, y in ((i, 1), (i, 13), (1, i), (13, i)):
            bolt(px, x, y, PAINT[1])
    en.outline(px, 3, 3, 12, 12, LINE)
    return px


# ---- the tar tap ----

# Each run of tar from the top edge: column, width, how far down it runs.
RUNS = [(2, 1, 6), (5, 2, 11), (9, 1, 4), (12, 1, 8)]


def tar_tap_side():
    """The hotwell's tank in miniature: the lid's flange along the top with its bolts, the painted wall with a
    gold panel, the foot along the bottom. Tar seeps out along the top edge and runs down in a few streaks of
    different lengths, each swelling to a drop at its end, wet and lit down its left."""
    rnd = random.Random(251)
    px = grid()
    painted(px, cells(0, 0, N, 3), rnd)
    painted(px, cells(0, 3, N, 14), rnd)
    painted(px, cells(0, 14, N, N), rnd)
    for x in range(N):
        put(px, x, 3, PAINT[1])
    en.outline(px, 1, 5, 14, 12, LINE)
    for x in (2, 13):
        bolt(px, x, 14)
    for x in (0, 7, 14):  # lid bolts clear of the runs
        bolt(px, x, 1, PAINT[1])
    for x in range(N):  # the seep along the top edge, uneven
        put(px, x, 0, TAR[1] if rnd.random() < 0.75 else TAR[2])
        if rnd.random() < 0.3:
            put(px, x, 1, TAR[1])
            put(px, x, 2, PAINT[1])
    for x0, w, n in RUNS:
        for y in range(1, n):
            put(px, x0, y, TAR[3] if w > 1 else TAR[2])  # its left catches the light
            if w > 1:
                put(px, x0 + 1, y, TAR[1])
            put(px, x0 + w, y + 1, PAINT[0])  # its shadow on the paint, under right
        # the drop at its end, a texel wider: lit top left, a glint, its shadow under
        put(px, x0, n, TAR[2])
        put(px, x0 + w, n, TAR[1])
        put(px, x0, n - 1 if w > 1 else n, TAR[4] if w > 1 else TAR[3])
        put(px, x0, n + 1, PAINT[1])
        put(px, x0 + w, n + 1, PAINT[0])
        put(px, x0 + w + 1, n + 1, PAINT[1])
        if n > 6:
            put(px, x0, 3, TAR[4] if w > 1 else TAR[3])  # a wet glint high on a long run
    return px


def tar_tap_top():
    """From above: the lid, round a cast iron grating sunk in it (bars every 3 px, the squares between full of
    tar), each pool with a sheen at its lower right where the light falls in, the bars smeared dark."""
    rnd = random.Random(261)
    px = grid()
    painted(px, cells(0, 0, N, N), rnd)
    lo, hi = 3, 12
    for i in range(lo - 1, hi + 2):  # the grating's seat sunk into the lid: its top and left edges in shadow
        put(px, i, lo - 1, PAINT[0])
        put(px, lo - 1, i, PAINT[0])
        put(px, i, hi + 1, PAINT[3])
        put(px, hi + 1, i, PAINT[3])
    for y in range(lo, hi + 1):
        for x in range(lo, hi + 1):
            bar_x, bar_y = (x - lo) % 3 == 0, (y - lo) % 3 == 0
            if bar_x or bar_y:
                c = IRON[3] if bar_y else IRON[2]
                if x == hi or y == hi:
                    c = IRON[1]
                if x == lo or y == lo:
                    c = IRON[3]
                if rnd.random() < 0.25:
                    c = mix(c, TAR[1], 0.6)  # tar smeared over the bar
            else:
                i, j = (x - lo) % 3, (y - lo) % 3
                if (i, j) == (1, 1):
                    c = TAR[0]  # under the bars' edge
                elif (i, j) == (2, 2):
                    c = TAR[3] if rnd.random() < 0.65 else TAR[2]
                else:
                    c = TAR[1] if rnd.random() < 0.8 else TAR[2]
            put(px, x, y, c)
    return px


# ---- models ----

# The blockstate's turn taking the model's north (the flange) to each face, as engine.py's.
TURN = en.INLET_TURN


def models():
    out = {}
    out['models/block/offtake.json'] = {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
        'side': 'concord:block/offtake_side', 'top': 'concord:block/offtake_top',
        'bottom': 'concord:block/offtake_bottom'}}
    out['models/item/offtake.json'] = {'parent': 'concord:block/offtake'}
    out['blockstates/offtake.json'] = {'variants': {'': {'model': 'concord:block/offtake'}}}
    for name in ('heating_wall', 'heating_wall_lit'):
        out[f'models/block/{name}.json'] = {'parent': 'minecraft:block/cube_all',
                                            'textures': {'all': f'concord:block/{name}'}}
    out['models/item/heating_wall.json'] = {'parent': 'concord:block/heating_wall'}
    out['blockstates/heating_wall.json'] = {'variants': {
        'lit=false': {'model': 'concord:block/heating_wall'},
        'lit=true': {'model': 'concord:block/heating_wall_lit'}}}
    # the flange north, the back south, so the item shows the flange; turned so the back meets facing
    out['models/block/gas_outlet.json'] = {'parent': 'minecraft:block/cube', 'textures': {
        'particle': 'concord:block/gas_outlet_side', 'north': 'concord:block/gas_outlet_front',
        'south': 'concord:block/gas_outlet_back', 'east': 'concord:block/gas_outlet_side',
        'west': 'concord:block/gas_outlet_side', 'up': 'concord:block/gas_outlet_side',
        'down': 'concord:block/gas_outlet_side'}}
    out['models/item/gas_outlet.json'] = {'parent': 'concord:block/gas_outlet'}
    variants = {}
    for f in ('north', 'south', 'east', 'west', 'up', 'down'):
        v = {'model': 'concord:block/gas_outlet', **TURN[en.OPPOSITE[f]]}
        if len(v) > 1:
            v['uvlock'] = True
        variants[f'facing={f}'] = v
    out['blockstates/gas_outlet.json'] = {'variants': variants}
    out['models/block/tar_tap.json'] = {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
        'side': 'concord:block/tar_tap_side', 'top': 'concord:block/tar_tap_top',
        'bottom': 'concord:block/engine_iron'}}
    out['models/item/tar_tap.json'] = {'parent': 'concord:block/tar_tap'}
    out['blockstates/tar_tap.json'] = {'variants': {'': {'model': 'concord:block/tar_tap'}}}
    return out


def check(made, written):
    """The gas outlet's back lies on facing and its flange opposite for all six; the socket's bore is the large
    pipe's 6 px; the slot sits inside the burner plate; every blockstate names a written model."""
    import numpy as np
    st = written['blockstates/gas_outlet.json']['variants']
    for f, d in en.FACE_DIR.items():
        M = en.turn(st[f'facing={f}'])
        back = M @ np.array(en.FACE_DIR['south'], float)
        front = M @ np.array(en.FACE_DIR['north'], float)
        assert tuple(int(round(v)) for v in back) == d, ('back', f)
        assert tuple(int(round(v)) for v in front) == en.FACE_DIR[en.OPPOSITE[f]], ('front', f)
    names = socket_names(BORE, SOCKET)
    holes = {(x, y) for y in range(N) for x in range(N) if names[y][x] == 'hole'}
    assert {x for x, _ in holes} == set(range(5, 11)) and {y for _, y in holes} == set(range(5, 11)), 'bore'
    px0, py0, pw, ph = PORT
    sx, sy, sw, sh = SLOT
    assert px0 < sx and sx + sw < px0 + pw and py0 < sy and sy + sh < py0 + ph, 'slot'
    for rel, obj in written.items():
        if rel.startswith('blockstates/'):
            for v in obj['variants'].values():
                path = v['model'].split(':')[1]
                assert f'models/{path}.json' in written, path
    for name, img in made.items():
        assert img.size == (N, N), name


# ---- the preview ----

FACES = ('north', 'south', 'east', 'west', 'up', 'down')


def cube(textures):
    """A full cube with a texture per face, read with vanilla's default uv (as uvlock does on a full cube)."""
    return {'textures': {f: textures[f] for f in FACES},
            'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16],
                          'faces': {f: {'uv': [0, 0, 16, 16], 'texture': '#' + f} for f in FACES}}]}


def outlet_cube(facing):
    """The gas outlet as its blockstate leaves it: the back on facing, the flange opposite, uvlocked."""
    t = {f: 'concord:block/gas_outlet_side' for f in FACES}
    t[facing] = 'concord:block/gas_outlet_back'
    t[en.OPPOSITE[facing]] = 'concord:block/gas_outlet_front'
    return cube(t)


def assets(name):
    p = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'block',
                     name + '.png')
    return Image.open(p).convert('RGBA').crop((0, 0, N, N))


def preview(path, made):
    for n in ('firebricks', 'condenser_shell', 'condenser_tube_plate', 'hotwell_side', 'hotwell_top', 'engine_iron'):
        made.setdefault(n, assets(n))
    tex = forestry.textures(made)
    k = 8
    pad = 10
    one = lambda n: 'concord:block/' + n  # noqa: E731
    fb = cube({f: one('firebricks') for f in FACES})
    offtake = forestry.cube_model(one('offtake_side'), one('offtake_top'), one('offtake_bottom'))
    wall = cube({f: one('heating_wall') for f in FACES})
    wall_lit = cube({f: one('heating_wall_lit') for f in FACES})
    tap = forestry.cube_model(one('tar_tap_side'), one('tar_tap_top'), one('engine_iron'))
    hotwell = forestry.cube_model(one('hotwell_side'), one('hotwell_top'), one('engine_iron'))
    shell_x = cube({'north': one('condenser_shell'), 'south': one('condenser_shell'), 'up': one('condenser_shell'),
                    'down': one('condenser_shell'), 'east': one('condenser_tube_plate'),
                    'west': one('condenser_tube_plate')})
    flats = ['offtake_side', 'offtake_top', 'offtake_bottom', 'heating_wall', 'heating_wall_lit']
    flats2 = ['gas_outlet_front', 'gas_outlet_back', 'gas_outlet_side', 'tar_tap_side', 'tar_tap_top', 'hotwell_side']
    row1 = [made[n].resize((N * k, N * k), Image.NEAREST) for n in flats]
    row2 = [made[n].resize((N * k, N * k), Image.NEAREST) for n in flats2]
    T = lambda m, v=(1, 1.0, -1.25), kk=k: forestry.trace([(m, tex, (0, 0, 0), None)], view=v, k=kk)  # noqa: E731
    row3 = [T(offtake), T(offtake, (1, -1.0, -1.25)), T(wall), T(wall_lit), T(outlet_cube('south')),
            T(outlet_cube('north'), (-1, 1.0, 1.25)), T(tap), T(tap, (-1, -1.0, 1.25))]
    # the oven's roof: firebrick with two offtakes, one with a stand-in large pipe up from it
    roof = [(fb, (x * 16, 0, z * 16)) for x in range(4) for z in range(2) if (x, z) not in ((1, 0), (2, 1))]
    roof += [(offtake, (16, 0, 0)), (offtake, (32, 0, 16)),
             (kiln.box([5, 0, 5], [11, 24, 11], 'minecraft:block/iron_block'), (32, 16, 16))]
    roof_img = forestry.trace([(m, tex, o, None) for m, o in roof], view=(1, 1.3, -1.25), k=5)
    # a heating wall: a firebrick wall with a row of burners, alternately lit
    hw = [(fb, (x * 16, y * 16, 0)) for x in range(5) for y in (0, 2)]
    hw += [((wall_lit if x % 2 else wall), (x * 16, 16, 0)) for x in range(5)]
    hw_img = forestry.trace([(m, tex, o, None) for m, o in hw], view=(0.6, 0.45, -1), k=4)
    row4 = [roof_img, hw_img]
    # a condenser shell along x with a gas outlet on its side (facing north onto it), one on top, one at its end;
    # and the hotwell over the tar tap
    plant = [(shell_x, (x * 16, 16, 16)) for x in range(3)]
    plant += [(outlet_cube('south'), (16, 16, 0)), (outlet_cube('down'), (32, 32, 16)),
              (outlet_cube('west'), (48, 16, 16))]
    plant_img = forestry.trace([(m, tex, o, None) for m, o in plant], view=(1, 0.9, -1.25), k=5)
    plant_b = forestry.trace([(m, tex, o, None) for m, o in plant], view=(-1, 0.9, 1.25), k=5)
    well = [(hotwell, (0, 16, 0)), (tap, (0, 0, 0)), (shell_x, (0, 32, 0))]
    well_img = forestry.trace([(m, tex, o, None) for m, o in well], view=(1, 0.6, -1.25), k=5)
    row5 = [plant_img, plant_b, well_img]
    # every facing of the gas outlet, from the front and the back
    row6 = [T(outlet_cube(f), kk=5) for f in FACES] + [T(outlet_cube(f), (-1, -1.0, 1.25), 5) for f in FACES]
    rows = [row1, row2, row3, row4, row5, row6]
    names = ['offtake side, top, bottom; heating wall, lit',
             'gas outlet front, back, side; tar tap side, top; the hotwell beside it',
             'offtake, from below | heating wall, lit | gas outlet, from behind | tar tap, from below',
             'offtakes in a firebrick roof, one with a stand-in large pipe | a heating wall, burners alternately lit',
             'gas outlets on a condenser shell (side, top, end), from both sides | the hotwell over a tar tap',
             'the gas outlet facing north, south, east, west, up, down; the same from the other side below']
    W = max(pad + sum(i.width + pad for i in row) for row in rows)
    H = sum(14 + max(i.height for i in row) + pad for row in rows) + pad
    im = Image.new('RGBA', (W, H), (46, 46, 52, 255))
    y = pad
    for row, name in zip(rows, names):
        kiln.label(im, name, (pad, y))
        y += 14
        x = pad
        for i in row:
            im.alpha_composite(i, (x, y))
            x += i.width + pad
        y += max(i.height for i in row) + pad
    im.save(path)


# ---- main ----

def main(out):
    tb = os.path.join(out, 'textures', 'block')
    for d in (tb, os.path.join(out, 'models', 'block'), os.path.join(out, 'models', 'item'),
              os.path.join(out, 'blockstates')):
        os.makedirs(d, exist_ok=True)
    img = kiln.image
    made = {'offtake_side': img(offtake_side()), 'offtake_top': img(offtake_top()),
            'offtake_bottom': img(offtake_bottom()),
            'heating_wall': img(heating_wall(False)), 'heating_wall_lit': img(heating_wall(True)),
            'gas_outlet_front': img(outlet_front()), 'gas_outlet_back': img(outlet_back()),
            'gas_outlet_side': img(outlet_side()),
            'tar_tap_side': img(tar_tap_side()), 'tar_tap_top': img(tar_tap_top())}
    written = models()
    check(made, written)
    for name, im in made.items():
        im.save(os.path.join(tb, f'{name}.png'))
    for rel, obj in written.items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    preview(os.path.join(out, '_byproduct.png'), dict(made))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
