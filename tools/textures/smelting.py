"""Copper smelting: the brick shaft furnace (the controller in the shaft's top, a flue over it), its
tuyere, and the items round it (crushed malachite, copper concentrate, slag).

python tools/textures/smelting.py <dir>   writes
  shaft_furnace_side.png, shaft_furnace_top.png, shaft_furnace_bottom.png   (textures/block)
  tuyere_front.png, tuyere_back.png                                         (textures/block)
  crushed_malachite.png, copper_concentrate.png, slag.png                   (textures/item)
  models/block/shaft_furnace.json, tuyere.json
  models/item/shaft_furnace.json, tuyere.json, crushed_malachite.json, copper_concentrate.json, slag.json
  blockstates/shaft_furnace.json, tuyere.json
  _smelting.png                                                             (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

The furnace is built of vanilla's bricks, so its brick is kiln.py's: the same bond and tones, and it sits
in a wall of them. The shaft furnace is a controller (blocks.py's dark oak frame, iron brackets, a brass
plaque with a shaft furnace, fire at its foot) on brick sooted toward the top, an iron hoop above and
below the plaque (PLAQUE = False leaves the plaque off and puts one band across the middle instead).
Its top has no plaque: a square throat 8 px across, the charging hole the flue sits over, in a rim of
eight bricks laid round it. Its bottom, the shaft's roof, is the same burnt nearly black, a dull glow
deep in the opening.

The tuyere is a brick block (vanilla's bricks on four faces). Its front has a round fireclay nozzle
6 px across in the upper middle, its bore dark, and a small arched tap hole at the foot, the brick
round it scorched and a lip of cold slag under it. Its back, inside the furnace, is brick burnt dark
with the nozzle's bore. The model has the front north and the back south; the blockstate turns north
to facing (the outside).

The glow is blocks.py's flame, kept dull and deep in a hole: it is fire, not an outlet's orange.

Crushed malachite is crushed.py's heap, pale gangue full of malachite's greens. Copper concentrate is
washing.py's lower, finer heap in dark rich greens alone, a few glints. Slag is a low glassy lump,
grey-black, with burst bubbles and a faint rusty and green sheen.
"""
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the controller signature
import forestry  # noqa: E402  the tracer, the vanilla texture reader, the json writer
import kiln  # noqa: E402  the brickwork
from blocks import N, R, hexc  # noqa: E402
from firebox import FLAME, IRON  # noqa: E402  cast iron, as pump.py's; the oven's fire
from kiln import BRICK, HOLE, SOOT, mix, scale  # noqa: E402
from minerals import Canvas, P, mound, specks  # noqa: E402  the items' shapes and ramps

PLAQUE = True  # the controller's plaque on the furnace's sides

# A shaft furnace: a tall stack narrowing to its throat, smoke off it, fire at the tap hole.
EMBLEM = [
    '...+....',
    '....+...',
    '...##...',
    '...##...',
    '..####..',
    '..####..',
    '..#..#..',
    '.######.',
]

HOOPS = (1, 13)  # the side's iron hoops, each 2 rows from this one, above and below the plaque
BAND = 7  # without the plaque, the one band's top row (rows 7 and 8, over a mortar row)
THROAT = (4, 12)  # the throat's columns and rows, from and to: 8 px across

CLAY = P['fireclay']  # the nozzle: the clay the firebricks are made of
NOZZLE = (5, 3)  # the nozzle's top left on the front; 6 px across
NOZZLE_MAP = [  # o the clay ring, # the bore
    '.oooo.',
    'oooooo',
    'oo##oo',
    'oo##oo',
    'oooooo',
    '.oooo.',
]
TAP = [(7, 12), (8, 12)] + [(x, y) for y in (13, 14, 15) for x in (6, 7, 8, 9)]  # the tap hole, arched

# Copper concentrate: malachite's outline, then dark rich greens.
CONC = [P['malachite'][0]] + R('#06281b', '#0a3b28', '#0e5036', '#136645', '#1a8058')
GLINT = [P['malachite'][4], P['malachite'][5]]
# Slag: a dark glass, a little blue in its lights.
SLAG = R('#060608', '#16161a', '#24252b', '#363840', '#555a66', '#a4acba')
RUST = hexc('#6e3c22')
VERDIGRIS = hexc('#2f5e4c')


# ---- the shaft furnace ----

def side():
    """Brick sooted toward the top, the frame and plaque, an iron hoop above and below the plaque."""
    px = kiln.lay(kiln.bond_names(), 71, soot=lambda x, y: max(0.0, 0.55 - y / 14))
    t = kiln.to_tex(px)
    rows = HOOPS if PLAQUE else (BAND,)
    for top in rows:
        for x in range(N):
            t.set(x, top, IRON[3])  # lit along its top
            t.set(x, top + 1, IRON[1])
            if x % 4 == 2:  # a rivet every 4 px, so they run on round the corners
                t.set(x, top, IRON[4])
                t.set(x, top + 1, IRON[0])
        if top + 2 < N:  # its shadow on the brick under it
            for x in range(N):
                t.set(x, top + 2, scale(t.px[top + 2][x], 0.7))
    blocks.frame(t)
    if PLAQUE:
        blocks.plaque(t, EMBLEM)
    return t


def rim_names():
    """The top's layout: the throat (marked 'hole') and eight bricks laid round it, each strip running
    on past the throat's corner to the next, so the joints turn as a pinwheel's."""
    a, b = THROAT
    names = [[None] * N for _ in range(N)]
    for y in range(N):
        for x in range(N):
            if a <= x < b and a <= y < b:
                names[y][x] = 'hole'
            elif y < a and x < b:  # the top strip, a head joint in its middle and at its end
                names[y][x] = None if x in (6, b - 1) else f'top {x > 6}'
            elif x >= b and y < b:
                names[y][x] = None if y in (6, b - 1) else f'right {y > 6}'
            elif y >= b and x >= a:
                names[y][x] = None if x in (a, 9) else f'bottom {x > 9}'
            else:
                names[y][x] = None if y in (a, 9) else f'left {y > 9}'
    return names


def throat(soot_near, soot_all, seed, glow):
    """The top (soot round the throat) or the shaft's roof (burnt all over): the rim, the throat black,
    its top and left edges in the rim's shadow, a dim lip on its bottom and right edges where the
    inside wall catches the light. glow puts a dull fire deep in the opening."""
    a, b = THROAT
    names = rim_names()
    lay_names = [[None if n == 'hole' else n for n in row] for row in names]

    def soot(x, y):
        d = max(a - x, x - b + 1, a - y, y - b + 1)  # texels from the throat's edge, 1 beside it
        return max(soot_near * (1.25 - d / 3), soot_all * (1.1 - d / 10))
    px = kiln.lay(lay_names, seed, soot=soot)
    for y in range(a, b):
        for x in range(a, b):
            i, j = x - a, y - a
            if i == 0 or j == 0:
                c = HOLE[0]
            elif i == b - a - 1 or j == b - a - 1:
                c = HOLE[2] if soot_all else mix(HOLE[2], BRICK[0], 0.5)
            else:
                c = HOLE[0] if 2 <= i <= 5 and 2 <= j <= 5 else HOLE[1]
            px[y][x] = c
    if glow:  # embers seen up the shaft: dull red, one brighter spot, off the middle away from the light
        for x, y in ((8, 8), (9, 8), (8, 9), (7, 9), (9, 9), (9, 7)):
            px[y][x] = FLAME[0]
        for x, y in ((8, 9), (9, 8)):
            px[y][x] = FLAME[1]
        px[9][9] = FLAME[2]
    t = kiln.to_tex(px)
    blocks.frame(t)
    return t


def furnace():
    return {'side': side().image(), 'top': throat(0.5, 0.0, 72, False).image(),
            'bottom': throat(0.0, 0.85, 73, True).image()}


# ---- the tuyere ----

def tuyere_front():
    """Brick; the clay nozzle in the upper middle, lit top left, its bore dark; the tap hole at the
    foot, the brick over and beside it scorched, a lip of cold slag across its sill."""
    def soot(x, y):
        dx, dy = x + 0.5 - 8, y + 0.5 - 14
        d = math.hypot(dx * 1.1, dy * (0.8 if dy < 0 else 2.0))
        return max(0.0, 1.0 - d / 5.0)
    px = kiln.lay(kiln.bond_names(), 81, soot=soot)
    nx, ny = NOZZLE
    for j, row in enumerate(NOZZLE_MAP):
        for i, ch in enumerate(row):
            if ch == '.':
                continue
            if ch == '#':
                c = HOLE[0] if (i, j) != (3, 3) else HOLE[2]
            else:
                d = (i - 2.5) + (j - 2.5)  # along the light: negative is the lit side
                c = CLAY[5] if d < -3.5 else CLAY[4] if d < -1 else CLAY[3] if d < 2 else CLAY[2] if d < 4 else CLAY[1]
                if (i, j) in ((1, 2), (2, 1), (1, 3), (3, 1), (2, 2)):
                    c = CLAY[2]  # the bore's lip, turned from the light
                if (i, j) in ((4, 3), (3, 4), (4, 2), (2, 4)):
                    c = CLAY[4]  # and its far side, catching it
            px[ny + j][nx + i] = c
    for i in range(1, 6):  # the nozzle's shadow on the brick under it and to its right
        x, y = nx + i + (1 if i == 5 else 0), ny + 6 - (1 if i == 5 else 0)
        px[y][x] = scale(px[y][x], 0.7)
    px[ny + 4][nx + 6] = scale(px[ny + 4][nx + 6], 0.7)
    for x, y in TAP:
        left, up = (x - 1, y) not in TAP, (x, y - 1) not in TAP
        px[y][x] = HOLE[0] if left or up else HOLE[1]
    px[14][9] = px[13][9] = mix(HOLE[2], BRICK[0], 0.5)  # the right reveal, catching the light
    px[14][8] = FLAME[0]  # a last dull glow inside
    for x in range(5, 11):  # the sill: cold slag run out over the foot
        px[15][x] = SLAG[2] if x in (5, 10) else SLAG[3] if x % 2 else SLAG[1]
    px[15][7] = SLAG[4]
    return px


def tuyere_back():
    """From inside the furnace: brick burnt dark, least at the edges so it sits beside its neighbours,
    and the nozzle's bore in a thin ring of baked clay, level with the front's."""
    cx, cy = 8.0, NOZZLE[1] + 3.0

    def soot(x, y):
        dx, dy = x + 0.5 - cx, y + 0.5 - cy
        d = math.hypot(dx, dy * (0.8 if dy < 0 else 0.55))
        return max(0.3, 1.1 - d / 10)
    px = kiln.lay(kiln.bond_names(), 82, soot=soot)
    baked = [mix(c, SOOT, 0.45) for c in CLAY]
    ring = {(7, 4): 4, (8, 4): 3, (6, 5): 4, (9, 5): 2, (6, 6): 3, (9, 6): 1, (7, 7): 2, (8, 7): 1}
    for (x, y), tone in ring.items():
        px[y][x] = baked[tone]
    for x, y in ((7, 5), (8, 5), (7, 6), (8, 6)):
        px[y][x] = HOLE[0]
    px[6][8] = HOLE[1]
    return px


# ---- the items ----

def crushed_malachite():
    """crushed.py's heap: pale gangue, most of its grains malachite's greens."""
    c = Canvas()
    rng = random.Random(131)
    s = mound(rng, 1, 14, 13, 7, 0.7)
    green = P['malachite']
    specks(rng, s, [green[2], green[3], green[3], green[4]], 46, keep_edge=False)
    specks(rng, s, [green[1]], 7)
    c.paint(s, P['quartz'])
    return c.image()


def copper_concentrate():
    """washing.py's heap, lower and finer than the crushed ore's: dark rich greens alone, a few glints."""
    c = Canvas()
    rng = random.Random(132)
    s = mound(rng, 2, 13, 13, 6, 0.55)
    for p, g in (((5, 10), 0), ((8, 9), 1), ((11, 11), 0), ((7, 12), 0)):
        assert p in s, p
        s[p] = GLINT[g]
    c.paint(s, CONC)
    return c.image()


SLAG_MAP = [  # tones 1 to 5, lit from the top left; a flat foot where it lay
    '................',
    '................',
    '................',
    '................',
    '................',
    '.....4443.......',
    '....4543332.....',
    '...443333322....',
    '..44333223222...',
    '..433322222222..',
    '..332222222211..',
    '..322222222111..',
    '...2221221111...',
    '....1111111.....',
    '................',
    '................',
]
BUBBLES = ((7, 7), (11, 8), (6, 9), (10, 10))  # burst ones: a dark pit, its far lip lit
FLECKS = (((9, 9), RUST), ((5, 11), RUST), ((4, 9), VERDIGRIS), ((10, 12), VERDIGRIS))


def slag():
    """A low lump of glass, run out and set: a hard glint and a soft sheen on its lit shoulder, dark
    low on the right, burst bubbles, a rusty and a green fleck or two. A pixel map."""
    c = Canvas()
    s = {(x, y): int(ch) for y, row in enumerate(SLAG_MAP) for x, ch in enumerate(row) if ch != '.'}
    for (x, y) in BUBBLES:
        assert (x, y) in s and (x + 1, y + 1) in s, (x, y)
        s[(x, y)] = 1
        s[(x + 1, y + 1)] = 4
    for p, col in FLECKS:
        assert p in s, p
        s[p] = col
    c.paint(s, SLAG)
    return c.image()


ITEMS = {'crushed_malachite': crushed_malachite, 'copper_concentrate': copper_concentrate, 'slag': slag}


# ---- models ----

def models():
    out = {}
    out['models/block/shaft_furnace.json'] = {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
        'side': 'concord:block/shaft_furnace_side', 'top': 'concord:block/shaft_furnace_top',
        'bottom': 'concord:block/shaft_furnace_bottom'}}
    out['models/item/shaft_furnace.json'] = {'parent': 'concord:block/shaft_furnace'}
    out['blockstates/shaft_furnace.json'] = {'variants': {'': {'model': 'concord:block/shaft_furnace'}}}
    # front north (the outside), back south (the furnace), vanilla's bricks the rest
    out['models/block/tuyere.json'] = {'parent': 'minecraft:block/cube', 'textures': {
        'particle': 'minecraft:block/bricks', 'north': 'concord:block/tuyere_front',
        'south': 'concord:block/tuyere_back', 'east': 'minecraft:block/bricks',
        'west': 'minecraft:block/bricks', 'up': 'minecraft:block/bricks', 'down': 'minecraft:block/bricks'}}
    out['models/item/tuyere.json'] = {'parent': 'concord:block/tuyere'}
    turns = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
    out['blockstates/tuyere.json'] = {'variants': {
        f'facing={f}': ({'model': 'concord:block/tuyere', 'y': y} if y else {'model': 'concord:block/tuyere'})
        for f, y in turns.items()}}
    for name in ITEMS:
        out[f'models/item/{name}.json'] = {'parent': 'minecraft:item/generated',
                                           'textures': {'layer0': f'concord:item/{name}'}}
    return out


def check(made, icons):
    """The bore goes straight through the tuyere, the tap hole reaches the floor, the throat is 8 px,
    the brick keeps vanilla's mortar rows, the blocks have no inlet green or outlet orange, and the
    icons keep clear of the slot's edge."""
    front, back = made['tuyere_front'], made['tuyere_back']
    dark = lambda c: sum(c[:3]) < 3 * 0x30  # noqa: E731
    for x, y in ((7, 5), (8, 5), (7, 6)):
        # the north face's u is 16 - x, the south face's u is x
        assert dark(front.getpixel((x, y))) and dark(back.getpixel((N - 1 - x, y))), ('bore', x, y)
    assert all(dark(front.getpixel((x, 14))) for x in (6, 7)), 'tap hole'
    names = rim_names()
    a, b = THROAT
    assert b - a == 8 and all(names[y][x] == 'hole' for y in range(a, b) for x in range(a, b))
    for y in (3, 7):
        assert all(kiln.bond(x, y) is None for x in range(N))
    for name, img in made.items():
        assert img.size == (N, N), name
        for r, g, b_, al in img.getdata():
            assert al == 255, name
            assert not (g > r + 12 and g > b_ + 12), (name, 'green', (r, g, b_))
            assert not (r > 215 and 90 < g < 180 and b_ < 110), (name, 'orange', (r, g, b_))
    for name, icon in icons.items():
        if name == 'crushed_malachite':
            continue  # crushed.py's heap is as wide as the slot, as the other crushed ores are
        for i in range(N):
            for p in ((i, 0), (i, N - 1), (0, i), (N - 1, i)):
                assert icon.getpixel(p)[3] == 0, (name, p)


# ---- the preview ----

def label(im, text, at):
    ImageDraw.Draw(im).text(at, text, fill=(230, 230, 230))


def tuyere_model(facing):
    """The tuyere's cube with its faces moved round as the blockstate's y turn does."""
    m = kiln.vent_model(facing)
    m['textures'].update(north='concord:block/tuyere_front', south='concord:block/tuyere_back')
    return m


def slots(icons, extra):
    """Each icon at 8x in a slot, then all of them at 2x and 1x in a row of slots."""
    grey = (0x8b, 0x8b, 0x8b, 255)
    out = []
    every = list(icons.values()) + extra
    for im in every:
        s = Image.new('RGBA', (N * 8 + 16, N * 8 + 16), grey)
        s.alpha_composite(im.resize((N * 8, N * 8), Image.NEAREST), (8, 8))
        out.append(s)
    for k in (2, 1):
        s = Image.new('RGBA', ((N + 2) * k * len(every) + 2, (N + 2) * k + 2), grey)
        for i, im in enumerate(every):
            s.alpha_composite(im.resize((N * k, N * k), Image.NEAREST), (2 + i * (N + 2) * k, 2))
        out.append(s)
    return out


def preview(path, made, faces, icons):
    tex = forestry.textures(made)
    cube = forestry.cube_model
    furnace_m = cube('concord:block/shaft_furnace_side', 'concord:block/shaft_furnace_top',
                     'concord:block/shaft_furnace_bottom')
    bricks = cube('minecraft:block/bricks', 'minecraft:block/bricks')
    tuyere_n = tuyere_model('north')
    k = 8
    bg = (46, 46, 52, 255)
    pad = 10
    flats = ['shaft_furnace_side', 'shaft_furnace_top', 'shaft_furnace_bottom', 'tuyere_front', 'tuyere_back']
    flat_imgs = [made[n].resize((N * k, N * k), Image.NEAREST) for n in flats]
    flat_imgs.append(tex('minecraft:block/bricks').resize((N * k, N * k), Image.NEAREST))
    # the furnace beside the kiln's crown, for the signature and the brick
    crown = kiln.crown()
    isos = [blocks.iso(faces['top'], faces['side'], faces['side'], 6),
            blocks.iso(crown['top'], crown['side'], crown['side'], 6)]
    singles = [forestry.trace([(furnace_m, tex, (0, 0, 0), None)], k=k),
               forestry.trace([(furnace_m, tex, (0, 0, 0), None)], view=(1, -1.0, -1.25), k=k),
               forestry.trace([(tuyere_n, tex, (0, 0, 0), None)], k=k),
               forestry.trace([(tuyere_n, tex, (0, 0, 0), None)], view=(-1, 1.0, 1.25), k=k)]
    # the furnace as built: a shaft one block wide in bricks, three tall under the controller, a tuyere
    # in the foot of its north wall; then cut open from the south to show the tuyere's back
    shaft = [(bricks, (x * 16, y * 16, z * 16)) for x in range(3) for z in range(3) for y in range(3)
             if (x, z) != (1, 1) and (x, y, z) != (1, 0, 0)]
    shaft.append((tuyere_n, (16, 0, 0)))
    top = [(bricks, (x * 16, 48, z * 16)) for x in range(3) for z in range(3) if (x, z) != (1, 1)]
    top.append((furnace_m, (16, 48, 16)))
    flue = kiln.box([4, 0, 4], [12, 16, 12], 'minecraft:block/anvil')
    built = forestry.trace([(m, tex, o, None) for m, o in shaft + top + [(flue, (16, 64, 16))]],
                           view=(0.7, 0.8, -1.25), k=4)
    above = forestry.trace([(m, tex, o, None) for m, o in top], view=(1, 1.6, -1.25), k=5)
    cut = [(m, o) for m, o in shaft if o[2] < 32]
    inside = forestry.trace([(m, tex, o, None) for m, o in cut], view=(-0.4, 0.5, 1), k=4)
    # a tuyere in a wall, and turned every way round a pillar, each from its outside
    wall = [(bricks, (x * 16, y * 16, 0)) for x in range(3) for y in range(2) if (x, y) != (1, 0)]
    wall.append((tuyere_n, (16, 0, 0)))
    outside = forestry.trace([(m, tex, o, None) for m, o in wall], view=(0.5, 0.45, -1), k=5)
    ring = [(tuyere_model(f), off) for f, off in
            (('north', (16, 0, 0)), ('east', (32, 0, 16)), ('south', (16, 0, 32)), ('west', (0, 0, 16)))]
    ring.append((bricks, (16, 0, 16)))
    turned = forestry.trace([(m, tex, o, None) for m, o in ring], view=(1, 1.2, -0.8), k=4)
    extra = []
    for n in ('crushed_cassiterite', 'tin_concentrate', 'malachite', 'coke', 'pitch'):
        p = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'item', n + '.png')
        if os.path.exists(p):
            extra.append(Image.open(p).convert('RGBA'))
    rows = [flat_imgs, isos + singles, [built, above, inside], [outside, turned], slots(icons, extra)]
    names = ['furnace side, top, bottom; tuyere front, back; vanilla bricks',
             'furnace, kiln crown | furnace traced from above and below, tuyere from the front and behind',
             'the furnace built, with a stand-in flue | its top bare | cut open, the tuyere from inside',
             'a tuyere in a brick wall | turned every way, each from outside',
             'crushed malachite, copper concentrate, slag | crushed cassiterite, tin concentrate, malachite, coke, pitch']
    W = max(pad + sum(i.width + pad for i in row) for row in rows)
    H = sum(14 + max(i.height for i in row) + pad for row in rows) + pad
    im = Image.new('RGBA', (W, H), bg)
    y = pad
    for row, name in zip(rows, names):
        label(im, name, (pad, y))
        y += 14
        x = pad
        for i in row:
            im.alpha_composite(i, (x, y))
            x += i.width + pad
        y += max(i.height for i in row) + pad
    im.save(path)


# ---- main ----

def main(out):
    tb, ti = os.path.join(out, 'textures', 'block'), os.path.join(out, 'textures', 'item')
    for d in (tb, ti, os.path.join(out, 'models', 'block'), os.path.join(out, 'models', 'item'),
              os.path.join(out, 'blockstates')):
        os.makedirs(d, exist_ok=True)
    f = furnace()
    made = {'shaft_furnace_side': f['side'], 'shaft_furnace_top': f['top'], 'shaft_furnace_bottom': f['bottom'],
            'tuyere_front': kiln.image(tuyere_front()), 'tuyere_back': kiln.image(tuyere_back())}
    icons = {name: draw() for name, draw in ITEMS.items()}
    check(made, icons)
    for name, img in made.items():
        img.save(os.path.join(tb, f'{name}.png'))
    for name, img in icons.items():
        img.save(os.path.join(ti, f'{name}.png'))
    for rel, obj in models().items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    preview(os.path.join(out, '_smelting.png'), made, f, icons)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
