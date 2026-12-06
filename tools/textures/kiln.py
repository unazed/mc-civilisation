"""The brick charcoal kiln: its crown (the controller in the roof, a flue over it) and its vents.

python tools/textures/kiln.py <dir>   writes
  kiln_crown_side.png, kiln_crown_top.png, kiln_crown_bottom.png   (textures/block)
  kiln_vent_front.png, kiln_vent_back.png                          (textures/block)
  models/block/kiln_crown.json, kiln_vent.json
  models/item/kiln_crown.json, kiln_vent.json
  blockstates/kiln_crown.json, kiln_vent.json
  _kiln.png                                                        (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

The kiln is walled in vanilla's bricks, so its own brick is laid in the same bond (3 px courses under a
mortar row at 3, 7, 11 and 15, head joints at 3 and 11, then 7 and 15) in tones near vanilla's, and sits
in a wall of them. The crown is a controller (blocks.py's dark oak frame, iron brackets, a brass plaque
with a domed kiln smoking) on brick; its top has no plaque but a round opening 8 px across in a ring of
eight bricks, where the flue sits, and its bottom (the chamber's roof) the same opening, sooted. The vent is
a brick block (vanilla's bricks on four faces) with a 4 x 4 air hole low in its front and an iron
shutter parked beside it on two rails; its back, to the chamber, shows the hole in sooty brick. The
model has the front north and the back south; the blockstate turns north to facing (the outside).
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
from blocks import N, R, hexc  # noqa: E402
from firebox import IRON  # noqa: E402  cast iron, as pump.py's and boiler.py's

# Red brick, dark to light, near vanilla's bricks so a vent or crown sits in a wall of them.
BRICK = R('#5a2c22', '#733f31', '#8f503f', '#9e5844', '#b1624d', '#c26a53')
MORTAR = R('#7e655e', '#94796f', '#a8928a')  # in shadow, plain, lit
HOLE = R('#0c0807', '#1a110e', '#2e1d17')  # the dark of a hole, deepest first
SOOT = hexc('#1c1614')

# A domed kiln on its footing, a door in it, smoke off its flue (in the plate's darker brass).
EMBLEM = [
    '....+...',
    '.....+..',
    '....+...',
    '...##...',
    '.######.',
    '########',
    '###..###',
    '###..###',
]

OPENING = 4.0  # the crown's opening, as a radius from the middle of the face: 8 px across
RING = 6.3  # the brick ring's outside
# Pixels left as mortar to split the ring into eight bricks: one up, down, left and right, one on each diagonal.
RING_JOINTS = {(8, 2), (8, 3), (7, 12), (7, 13), (2, 7), (3, 7), (12, 8), (13, 8),
               (5, 4), (4, 3), (10, 4), (11, 3), (5, 11), (4, 12), (10, 11), (11, 12)}

VENT_HOLE = (3, 10, 4, 4)  # the front's air hole: column, row, width, height
SHUTTER = (8, 10, 5, 4)  # the shutter plate, parked to the right of the hole
RAILS = (9, 14)  # the shutter's rails, as rows, from column 2 to 13


def mix(a, b, t):
    return tuple(int(p + (q - p) * t) for p, q in zip(a, b))


def scale(c, k):
    return tuple(max(0, min(255, int(v * k))) for v in c)


# ---- brickwork ----

def bond(x, y):
    """Vanilla's bond: a brick's name, or None for mortar. Courses of 3 rows under a mortar row at 3, 7,
    11 and 15; head joints at 3 and 11 on courses 0 and 2, at 7 and 15 on 1 and 3. A brick cut by the
    tile's edge has the same name on both sides, so its tone carries over."""
    if y % 4 == 3:
        return None
    course = y // 4
    j = 3 if course % 2 == 0 else 7
    if x % 8 == j:
        return None
    start = (x - (x - j - 1) % 8) % N
    return f'c{course} {start}'


def lay(names, seed, soot=None):
    """Brickwork from a grid of names (None is mortar): each brick its own tone, speckled; its top and
    left edges lit and its bottom and right darker where they meet mortar; mortar lit under a brick's
    foot and shaded under its top. soot(x, y) from 0 to 1 darkens it. Edges look across the tile's
    edge, so it tiles."""
    rnd = random.Random(seed)
    tones = {}
    px = [[None] * N for _ in range(N)]

    def at(x, y):
        return names[y % N][x % N]
    for y in range(N):
        for x in range(N):
            name = at(x, y)
            if name is None:
                c = MORTAR[1]
                if at(x, y - 1) is not None and rnd.random() < 0.6:
                    c = MORTAR[0]  # the brick above shades the joint under it
                elif at(x, y + 1) is not None and rnd.random() < 0.4:
                    c = MORTAR[2]
            else:
                if name not in tones:
                    r = random.Random(f'{seed} {name}').random()
                    tones[name] = BRICK[2] if r < 0.45 else BRICK[3] if r < 0.8 else BRICK[1]
                c = tones[name]
                r = rnd.random()
                if r < 0.15:
                    c = BRICK[max(0, BRICK.index(c) - 1)]
                elif r < 0.25:
                    c = BRICK[min(len(BRICK) - 1, BRICK.index(c) + 1)]
                if at(x, y - 1) is None and rnd.random() < 0.7:
                    c = BRICK[4] if rnd.random() < 0.6 else BRICK[5]
                elif at(x - 1, y) is None and rnd.random() < 0.5:
                    c = BRICK[4]
                elif at(x, y + 1) is None:
                    c = BRICK[max(0, BRICK.index(c) - 1)] if c in BRICK else scale(c, 0.85)
                elif at(x + 1, y) is None and rnd.random() < 0.5:
                    c = BRICK[max(0, BRICK.index(c) - 1)] if c in BRICK else scale(c, 0.85)
            if soot:
                k = max(0.0, min(1.0, soot(x, y) + rnd.uniform(-0.06, 0.06)))
                c = mix(c, SOOT, 0.85 * k)
            px[y][x] = c
    return px


def bond_names():
    return [[bond(x, y) for x in range(N)] for y in range(N)]


def to_tex(px):
    t = blocks.Tex()
    for y in range(N):
        for x in range(N):
            t.set(x, y, px[y][x])
    return t


# ---- the crown ----

def polar(x, y):
    dx, dy = x + 0.5 - 8, y + 0.5 - 8
    return math.hypot(dx, dy), math.atan2(dy, dx), dx, dy


def crown_names():
    """The top's layout: the opening (marked 'hole'), a ring of eight bricks round it, a mortar joint
    round the ring, and the bond beyond it."""
    names = bond_names()
    ring = set()
    for y in range(N):
        for x in range(N):
            r = polar(x, y)[0]
            if r < OPENING:
                names[y][x] = 'hole'
            elif r < RING and (x, y) not in RING_JOINTS:
                ring.add((x, y))
            elif r < RING:
                names[y][x] = None
    for x, y in ring:  # mortar round the ring's outside
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            q = (x + dx, y + dy)
            if q not in ring and polar(*q)[0] >= RING:
                names[q[1]][q[0]] = None
    k = 0
    while ring:  # each run of ring pixels between joints is a brick
        todo = [ring.pop()]
        while todo:
            x, y = todo.pop()
            names[y][x] = f'ring {k}'
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                if (x + dx, y + dy) in ring:
                    ring.discard((x + dx, y + dy))
                    todo.append((x + dx, y + dy))
        k += 1
    return names


def crown_face(soot_ring, soot_all, seed):
    """The top (a little soot on the ring) or the chamber's roof (sooted all over): brick round the
    opening, the opening black, its top and left edges in the rim's shadow, a dim lip of brick on its
    bottom and right edges where the inside wall catches the light."""
    names = crown_names()
    lay_names = [[None if n == 'hole' else n for n in row] for row in names]

    def soot(x, y):
        r = polar(x, y)[0]
        near = soot_ring if r < RING else 0.0
        return max(near * (1.2 - (r - OPENING) / 3), soot_all * max(0.3, 1 - (r - OPENING) / 6))
    px = lay(lay_names, seed, soot=soot)
    hole = lambda x, y: names[y][x] == 'hole'  # noqa: E731
    for y in range(N):
        for x in range(N):
            if not hole(x, y):
                continue
            if not hole(x, y - 1) or not hole(x - 1, y):
                c = HOLE[0]
            elif not hole(x, y + 1) or not hole(x + 1, y):
                c = HOLE[2] if soot_all else mix(HOLE[2], BRICK[0], 0.5)
            else:
                c = HOLE[0] if polar(x, y)[0] < 2 else HOLE[1]
            px[y][x] = c
    return px


def crown():
    """The crown's three faces: blocks.py's frame round each, the plaque on the sides only."""
    side = to_tex(lay(bond_names(), 51))
    blocks.frame(side)
    blocks.plaque(side, EMBLEM)
    top = to_tex(crown_face(0.3, 0.0, 52))
    blocks.frame(top)
    bottom = to_tex(crown_face(0.0, 0.75, 53))
    blocks.frame(bottom)
    return {'side': side.image(), 'top': top.image(), 'bottom': bottom.image()}


# ---- the vent ----

def vent_front():
    """Brick, the air hole low on the left, an iron shutter parked right of it between two rails, a
    knob on its left to slide it shut by."""
    px = lay(bond_names(), 61)
    hx, hy, hw, hh = VENT_HOLE
    for y in range(hy, hy + hh):
        for x in range(hx, hx + hw):
            px[y][x] = hole_px(x - hx, y - hy, hw, hh)
    sx, sy, sw, sh = SHUTTER
    for y in range(sy, sy + sh):
        for x in range(sx, sx + sw):
            i, j = x - sx, y - sy
            c = IRON[2]
            if j == 0 or i == 0:
                c = IRON[3]
            if j == sh - 1 or i == sw - 1:
                c = IRON[1]
            px[y][x] = c
    px[sy + 1][sx + 1] = IRON[4]  # the knob, lit, its shadow under it
    px[sy + 2][sx + 1] = IRON[0]
    px[sy + 1][sx + sw - 2] = IRON[3]  # a rivet on the far edge
    for row in RAILS:
        for x in range(2, 14):
            px[row][x] = IRON[3] if row == RAILS[0] else IRON[2]
        px[row][2] = px[row][13] = IRON[4]  # bolt heads at the ends
    for x in range(2, 14):  # the top rail's shadow on the brick it overhangs
        if not (hx <= x < hx + hw or sx <= x < sx + sw):
            px[RAILS[0] + 1][x] = scale(px[RAILS[0] + 1][x], 0.7)
    return px


def hole_px(i, j, w, h):
    """A square hole's texel: deepest in the middle, its top and left reveals in shadow, its bottom
    and right reveals catching the light."""
    if j == h - 1 or i == w - 1:
        return mix(HOLE[2], BRICK[0], 0.5) if (j == h - 1 and i > 0) or (i == w - 1 and j > 0) else HOLE[1]
    if j == 0 or i == 0:
        return HOLE[0]
    return HOLE[0] if (i + j) % 3 else HOLE[1]


def vent_back():
    """From the chamber: the hole (the front's, seen from behind, so at the right) in brick sooted round
    it and up from it, the soot fading out before the tile's edges so it sits beside clean brick."""
    hx, hy, hw, hh = VENT_HOLE
    bx = N - hx - hw
    cx, cy = bx + hw / 2, hy + hh / 2

    def soot(x, y):
        dx, dy = x + 0.5 - cx, y + 0.5 - cy
        d = math.hypot(dx, dy * (0.55 if dy < 0 else 1.6))
        return max(0.0, 1.0 - d / 6.5)
    px = lay(bond_names(), 62, soot=soot)
    for y in range(hy, hy + hh):
        for x in range(bx, bx + hw):
            px[y][x] = hole_px(x - bx, y - hy, hw, hh)
    return px


def image(px):
    return to_tex(px).image()


# ---- models ----

def models():
    out = {}
    out['models/block/kiln_crown.json'] = {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
        'side': 'concord:block/kiln_crown_side', 'top': 'concord:block/kiln_crown_top',
        'bottom': 'concord:block/kiln_crown_bottom'}}
    out['models/item/kiln_crown.json'] = {'parent': 'concord:block/kiln_crown'}
    out['blockstates/kiln_crown.json'] = {'variants': {'': {'model': 'concord:block/kiln_crown'}}}
    # front north (the outside), back south (the chamber), vanilla's bricks the rest
    out['models/block/kiln_vent.json'] = {'parent': 'minecraft:block/cube', 'textures': {
        'particle': 'minecraft:block/bricks', 'north': 'concord:block/kiln_vent_front',
        'south': 'concord:block/kiln_vent_back', 'east': 'minecraft:block/bricks',
        'west': 'minecraft:block/bricks', 'up': 'minecraft:block/bricks', 'down': 'minecraft:block/bricks'}}
    out['models/item/kiln_vent.json'] = {'parent': 'concord:block/kiln_vent'}
    turns = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
    out['blockstates/kiln_vent.json'] = {'variants': {
        f'facing={f}': ({'model': 'concord:block/kiln_vent', 'y': y} if y else {'model': 'concord:block/kiln_vent'})
        for f, y in turns.items()}}
    return out


def check(made):
    """The hole goes straight through the vent (front and back line up in the block), the brickwork
    keeps vanilla's mortar rows outside the fittings, the opening is wider than the medium flue."""
    front, back = made['kiln_vent_front'], made['kiln_vent_back']
    hx, hy, hw, hh = VENT_HOLE
    dark = lambda c: sum(c[:3]) < 3 * 0x30  # noqa: E731
    for j in range(hh):
        for i in range(1, hw - 1):
            # the north face's u is 16 - x, the south face's u is x
            x = N - (hx + i) - 1
            assert dark(front.getpixel((hx + i, hy + j))) or j == hh - 1, ('front hole', i, j)
            assert dark(back.getpixel((x, hy + j))) or j == hh - 1, ('back hole', i, j)
    for y in (3, 7):
        for x in range(N):
            assert bond(x, y) is None
    names = crown_names()
    assert all(names[y][x] == 'hole' for y in range(5, 11) for x in range(5, 11)), 'opening under 6 px'
    for name, img in made.items():
        assert img.size == (N, N), name


# ---- the preview ----

def label(im, text, at):
    ImageDraw.Draw(im).text(at, text, fill=(230, 230, 230))


def box(lo, hi, ref):
    faces = {f: {'texture': '#t'} for f in ('north', 'south', 'east', 'west', 'up', 'down')}
    return {'textures': {'t': ref}, 'elements': [{'from': lo, 'to': hi, 'faces': faces}]}


def vent_model(facing):
    """The vent's cube with its faces moved round as the blockstate's y turn does."""
    order = ['north', 'east', 'south', 'west']
    q = order.index(facing)
    src = {'north': 'concord:block/kiln_vent_front', 'south': 'concord:block/kiln_vent_back',
           'east': 'minecraft:block/bricks', 'west': 'minecraft:block/bricks'}
    faces = {}
    for i, f in enumerate(order):
        faces[order[(i + q) % 4]] = {'uv': [0, 0, 16, 16], 'texture': '#' + f}
    faces['up'] = {'uv': [0, 0, 16, 16], 'texture': '#b'}
    faces['down'] = {'uv': [0, 0, 16, 16], 'texture': '#b'}
    tex = dict(src, b='minecraft:block/bricks')
    return {'textures': tex, 'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': faces}]}


def preview(path, made, crown_faces):
    tex = forestry.textures(made)
    cube = forestry.cube_model
    crown_m = cube('concord:block/kiln_crown_side', 'concord:block/kiln_crown_top', 'concord:block/kiln_crown_bottom')
    bricks = cube('minecraft:block/bricks', 'minecraft:block/bricks')
    vent_n = vent_model('north')
    k = 8
    bg = (46, 46, 52, 255)
    pad = 10
    flats = ['kiln_crown_side', 'kiln_crown_top', 'kiln_crown_bottom', 'kiln_vent_front', 'kiln_vent_back']
    flat_imgs = [made[n].resize((N * k, N * k), Image.NEAREST) for n in flats]
    flat_imgs.append(tex('minecraft:block/bricks').resize((N * k, N * k), Image.NEAREST))
    # the crown beside two other controllers, for the signature
    lodge, house = blocks.controller('forester_lodge'), blocks.controller('house')
    isos = [blocks.iso(crown_faces['top'], crown_faces['side'], crown_faces['side'], 6),
            blocks.iso(lodge['top'], lodge['side'], lodge['side'], 6),
            blocks.iso(house['top'], house['side'], house['side'], 6)]
    singles = [forestry.trace([(crown_m, tex, (0, 0, 0), None)], k=k),
               forestry.trace([(crown_m, tex, (0, 0, 0), None)], view=(1, -1.0, -1.25), k=k),
               forestry.trace([(vent_n, tex, (0, 0, 0), None)], k=k),
               forestry.trace([(vent_n, tex, (0, 0, 0), None)], view=(-1, 1.0, 1.25), k=k)]
    # a wall of vanilla bricks, a vent in its foot, from outside and from the chamber
    wall = [(bricks, (x * 16, y * 16, 0)) for x in range(3) for y in range(2) if (x, y) != (1, 0)]
    wall.append((vent_n, (16, 0, 0)))
    outside = forestry.trace([(m, tex, o, None) for m, o in wall], view=(0.5, 0.45, -1), k=5)
    inside = forestry.trace([(m, tex, o, None) for m, o in wall], view=(-0.5, 0.45, 1), k=5)
    # vents turned every way round a pillar, each from its outside
    ring = []
    for f, off in (('north', (16, 0, 0)), ('east', (32, 0, 16)), ('south', (16, 0, 32)), ('west', (0, 0, 16))):
        ring.append((vent_model(f), off))
    ring.append((bricks, (16, 0, 16)))
    turned = forestry.trace([(m, tex, o, None) for m, o in ring], view=(1, 1.2, -0.8), k=4)
    # a roof of bricks, the crown in its middle with a stand-in flue 6 px across (as the medium's core)
    roof = [(bricks, (x * 16, 0, z * 16)) for x in range(3) for z in range(3) if (x, z) != (1, 1)]
    roof.append((crown_m, (16, 0, 16)))
    flue = box([5, 0, 5], [11, 16, 11], 'minecraft:block/anvil')
    roof_bare = forestry.trace([(m, tex, o, None) for m, o in roof], view=(1, 1.6, -1.25), k=5)
    roof.append((flue, (16, 16, 16)))
    roof_flue = forestry.trace([(m, tex, o, None) for m, o in roof], view=(1, 1.0, -1.25), k=5)
    rows = [flat_imgs, isos + singles, [outside, inside, turned], [roof_bare, roof_flue]]
    names = ['crown side, top, bottom; vent front, back; vanilla bricks',
             'crown, lodge, house | crown traced from above and below, vent from the front and behind',
             'a vent in a brick wall, outside and inside | turned every way, each from outside',
             'the crown in a brick roof, bare and with a stand-in flue']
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
    tb = os.path.join(out, 'textures', 'block')
    for d in (tb, os.path.join(out, 'models', 'block'), os.path.join(out, 'models', 'item'),
              os.path.join(out, 'blockstates')):
        os.makedirs(d, exist_ok=True)
    c = crown()
    made = {'kiln_crown_side': c['side'], 'kiln_crown_top': c['top'], 'kiln_crown_bottom': c['bottom'],
            'kiln_vent_front': image(vent_front()), 'kiln_vent_back': image(vent_back())}
    check(made)
    for name, img in made.items():
        img.save(os.path.join(tb, f'{name}.png'))
    for rel, obj in models().items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    preview(os.path.join(out, '_kiln.png'), made, c)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
