"""The well head, the irrigation channel and the stamp battery: the last blocks that wore vanilla's
textures whole. Their materials are vanilla's (cobblestone, bricks, oak and spruce: tones measured
from the client jar, laid out afresh here; a face that is plainly one material names vanilla's).

python tools/textures/yard.py <dir>   writes a folder that mirrors assets/concord
  textures/block/  well_side, well_top, well_bottom
                   channel_side, channel_inner, channel_top               (its floor is vanilla's clay, by name)
                   stamp_battery_front, stamp_battery_end, stamp_battery_top (its bottom is kinetics.py's casing)
  models/block/    well, channel_base, channel_rim, channel_inventory, stamp_battery
  blockstates/     stamp_battery
  _yard.png        before and after of each, in a setting, beside vanilla's materials, with the
                   workshop and the tables' legs from blocks.py (needs numpy and the client jar)
Copy the textures, models and blockstate in; the sheet stays out.

The well head is a kerb of cobblestone under an oak curb, four beams lapped as a pinwheel (each
runs through at one end, so every side shows one beam's length and the next one's end grain at its
left). The top looks down the shaft: the curb, the stone lining, a beam across carrying an iron
collar for the rising main. The bottom is the same from inside the shaft.

The channel is brick with a clay floor. `channel_side` has rows as heights: a coping of headers
(rows 6 to 8), a course under it. `channel_inner` is the same coping in shade, for the rim's inside.
`channel_top` is the coping from above in rows 0 and 1 (rows 14 and 15 for the item's far rim); its
ends are one tone, because two rims' tops share the corner and the blockstate turns one of them.
The models keep their boxes; only the textures each face names changed.

The stamp battery is built with its camshaft along z, so the model is a `cube` and the blockstate
turns it by y for x (it was a `cube_column` on its side, which laid its sides' texture over). North
and south are the casing with the bearing where the shaft comes in; east and west the front: a
spruce frame open on two stamps, the oak camshaft behind them on rows 6 to 9 (the shaft's line), an
iron cam beside each stem and a tappet on the stem over it, an iron shoe 4 px wide at each foot over
the mortar's iron lip. One stamp is lifted. The top is the casing with a guide beam and the two
stems' ends.
"""
import json
import math
import os
import random
import sys

from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import blocks  # noqa: E402  the iron, the controllers and the tables for the sheet
import kinetics as kn  # noqa: E402  vanilla's oak and spruce, the casing and the bearing

N = 16
IRON = blocks.IRON
OAKP, SPRP, SOAK, SSPR = kn.OAKP, kn.SPRP, kn.SOAK, kn.SSPR
P = kn.P
R = kn.R

# Vanilla's tones, dark to light, measured from the client jar (check() compares them when it's there).
COBBLE = R('#525252', '#616161', '#6e6d6d', '#888788', '#a6a6a6', '#b5b5b5')  # cobblestone, all six
BRICK = R('#733f31', '#7c4536', '#8f503f', '#9b5643', '#b1624d', '#c66851')  # bricks: the brick
MORTAR = R('#8b6e67', '#a2867d', '#a9948d')  # bricks: the mortar
MEASURED = {'cobblestone': COBBLE, 'bricks': BRICK + MORTAR}
SHAFT = R('#0c0c0e', '#17171a', '#26262a')  # down the well, deepest first
FACES = ('north', 'south', 'east', 'west', 'up', 'down')


def new(w=N, h=N):
    return Image.new('RGBA', (w, h), (0, 0, 0, 0))


def dim(c, k):
    return tuple(int(v * k) for v in c[:3])


# ---- the well head ----

def cobble(seed, w=N, h=N):
    """Cobblestone by vanilla's rule: stones of mixed sizes, 3 to 6 px across, each lit along its
    top (and its top left corner most), dark along its bottom and right, the dark lines the
    joints. It tiles across and down."""
    rnd = random.Random(seed)
    pts = []
    while len(pts) < round(w * h / 21):
        x, y, big = rnd.uniform(0, w), rnd.uniform(0, h), rnd.uniform(0.7, 1.4)
        if all(min(abs(x - px), w - abs(x - px)) ** 2 + min(abs(y - py), h - abs(y - py)) ** 2 > 9 for px, py, _ in pts):
            pts.append((x, y, big))

    def cell(x, y):
        x, y = x % w, y % h
        best, at = 1e9, 0
        for i, (px, py, big) in enumerate(pts):
            dx, dy = min(abs(x - px), w - abs(x - px)), min(abs(y - py), h - abs(y - py))
            d = (dx * dx + dy * dy * 1.4) / big
            if d < best:
                best, at = d, i
        return at

    img = new(w, h)
    for y in range(h):
        for x in range(w):
            c = cell(x, y)
            below, right = cell(x, y + 1) != c, cell(x + 1, y) != c
            above, left = cell(x, y - 1) != c, cell(x - 1, y) != c
            if below and right:
                t = 0
            elif below or right:
                t = 1 if rnd.random() < 0.8 else 2
            elif above and left:
                t = 5
            elif above:
                t = 4 if rnd.random() < 0.75 else 5
            elif left:
                t = 3 if rnd.random() < 0.5 else 4
            else:
                t = 3 if rnd.random() < 0.55 else 2
            P(img, x, y, COBBLE[t])
    return img


def well_side():
    """The kerb from the side: the curb beam along the top four rows, the next beam's end at its
    left, an iron dog over the joint at its right; cobblestone below, shadowed under the beam."""
    img = new()
    img.paste(cobble(21, N, 12), (0, 4))
    for x in range(N):
        c = img.getpixel((x, 4))[:3]
        P(img, x, 4, COBBLE[max(0, COBBLE.index(c) - 1)])
    grain = kn.stripped(SOAK, 22, along_x=True)
    for y in range(4):
        for x in range(N):
            c = grain.getpixel((x, y))[:3]
            if y == 0:
                c = SOAK[5]
            elif y == 3:
                c = OAKP[0]
            P(img, x, y, c)
    for y in range(4):  # the end grain of the beam round the corner
        P(img, 0, y, (SOAK[5], OAKP[5], OAKP[4], OAKP[1])[y])
        P(img, 1, y, (SOAK[4], OAKP[2], OAKP[5], OAKP[1])[y])
        P(img, 2, y, OAKP[0] if y else OAKP[2])
    for y in range(4):  # the iron dog
        P(img, 12, y, IRON[3] if y == 0 else IRON[2])
        P(img, 13, y, IRON[2] if y == 0 else IRON[1])
    P(img, 12, 3, IRON[1])
    P(img, 13, 3, IRON[0])
    return img


BEAMS = {'north': (0, 0, 13, 1), 'east': (14, 0, 15, 13), 'south': (2, 14, 15, 15), 'west': (0, 2, 1, 15)}
COLLAR = (5, 10)  # the iron collar on the beam across the shaft, both ends in; its bore is 6 to 9


def well_mouth(img, light):
    """The shaft seen along it, inside the curb: the stone lining (in shadow under the top and left,
    lit at the bottom and right), the dark, a beam across rows 6 to 9 and the collar in its middle."""
    for y in range(2, 14):
        for x in range(2, 14):
            if x in (2, 13) or y in (2, 13):
                c = COBBLE[0] if x == 2 or y == 2 else COBBLE[3] if (x + y) % 3 else COBBLE[2]
                if (x, y) in ((2, 13), (13, 2)):
                    c = COBBLE[1]
            elif x == 3 or y == 3:
                c = SHAFT[0]
            elif x == 12 or y == 12:
                c = SHAFT[2]
            else:
                c = SHAFT[1]
            P(img, x, y, dim(c, light))
    grain = kn.stripped(SOAK, 24, along_x=True)
    for y in range(6, 10):
        for x in range(2, 14):
            c = grain.getpixel((x, y))[:3]
            if y == 6:
                c = SOAK[5]
            elif y == 9:
                c = OAKP[0]
            if x == 2:
                c = OAKP[0]  # under the curb's edge
            P(img, x, y, dim(c, light))
    a, b = COLLAR
    for y in range(a, b + 1):
        for x in range(a, b + 1):
            if a < x < b and a < y < b:
                c = kn.DARK if x == b - 1 or y == b - 1 else kn.BORE
            elif x == a or y == a:
                c = IRON[3] if (x, y) not in ((a, b), (b, a)) else IRON[2]
            else:
                c = IRON[1]
            P(img, x, y, dim(c, light))
    P(img, b, b, dim(IRON[0], light))


def well_top():
    """The well's mouth from above: the four curb beams lapped as a pinwheel, each lit on its
    outer top or left, a dark line where one butts the next."""
    img = new()
    along = kn.stripped(SOAK, 23, along_x=True)
    down = kn.stripped(SOAK, 25)
    for name, (x1, y1, x2, y2) in BEAMS.items():
        for y in range(y1, y2 + 1):
            for x in range(x1, x2 + 1):
                c = (along if name in ('north', 'south') else down).getpixel((x, y))[:3]
                if x == 0 or y == 0:
                    c = SOAK[5]
                elif x == 15 or y == 15:
                    c = OAKP[1]
                P(img, x, y, c)
    for x, y in ((13, 0), (13, 1), (14, 13), (15, 13), (2, 14), (2, 15), (0, 2), (1, 2)):
        P(img, x, y, OAKP[0])  # each beam's butt against the next
    well_mouth(img, 1.0)
    return img


def well_bottom():
    """The same from inside the shaft: the kerb's stones round the opening, all in the dark."""
    img = cobble(26)
    for y in range(N):
        for x in range(N):
            P(img, x, y, dim(img.getpixel((x, y)), 0.7))
    well_mouth(img, 0.55)
    return img


# ---- the channel ----

JOINTS = (2, 6, 9, 13)  # the coping's joints: the same from either side and from above


def brick(rnd, row, of=3):
    """A brick's tone on one of its rows: a light top, a dark foot, as vanilla's."""
    if row == 0:
        return BRICK[4] if rnd.random() < 0.7 else BRICK[5]
    if row == of - 1:
        return BRICK[rnd.choice((0, 1, 1, 2))]
    return BRICK[3] if rnd.random() < 0.7 else BRICK[2]


def channel_side():
    """The channel's outside, rows as heights: rows 6 to 8 the coping of headers over a mortar row,
    10 to 12 a course of stretchers, 14 and 15 the top of the next. Above row 6 nothing shows."""
    rnd = random.Random(31)
    img = new()
    for y in range(N):
        for x in range(N):
            k = (y - 6) % 4  # 0 to 2 a brick's rows, 3 the mortar under it
            course = (y - 6) // 4
            if course == 0:
                joint = x in JOINTS
            else:
                joint = x % 8 == (7 if course % 2 else 3)
            if k == 3:
                c = MORTAR[1] if rnd.random() < 0.6 else MORTAR[rnd.choice((0, 2))]
            elif joint:
                c = MORTAR[0] if k == 2 else MORTAR[1]
            else:
                c = brick(rnd, k)
            P(img, x, y, c)
    return img


def channel_inner():
    """The rim's inside, rows 6 to 9: the coping in the wall's own shade, wet clay against its foot."""
    rnd = random.Random(32)
    img = channel_side()
    for x in range(N):
        for y, tone in ((6, 3), (7, 1), (8, 0)):
            c = BRICK[tone] if rnd.random() < 0.75 else BRICK[max(0, tone - 1)]
            if x in JOINTS:
                c = MORTAR[0]
            P(img, x, y, c)
        P(img, x, 9, dim(kn.hexc('#9499a4'), 0.78))  # vanilla's clay's darkest, damp
    return img


def channel_top():
    """The coping from above, rows 0 and 1: a corner brick at each end in one tone, headers between."""
    img = new()
    for y in range(N):
        for x in range(N):
            P(img, x, y, BRICK[2])
    tones = {0: 4, 3: 4, 7: 3, 10: 4, 14: 4}  # each brick's first column, its tone
    for rows in ((0, 1), (15, 14)):
        tone = 4
        for x in range(N):
            tone = tones.get(x, tone)
            for i, y in enumerate(rows):
                c = MORTAR[1] if x in JOINTS else BRICK[tone]
                if x not in JOINTS and 2 < x < 13 and i == 1 and x in (4, 8, 11):
                    c = BRICK[tone - 1]  # a little wear, the same whichever way it's turned
                P(img, x, y, c)
    return img


# ---- the stamp battery ----

STEMS = (4, 10)  # each stem's left column on the front; they are 2 px wide, their shoes 4
LIFTED = 0  # which stamp is up
CAM = (6, 9)  # the camshaft's rows: the shaft's line


def battery_front():
    """The front (east and west): posts, a cap and a sill round an opening on two stamps. Behind
    them the camshaft; on each stem a tappet out over its cam; at each foot an iron shoe."""
    img = kn.casing(51)
    for y in range(2, 14):
        for x in range(2, 14):
            P(img, x, y, kn.BORE if x == 2 or y == 2 else kn.DARK)
    for x in range(2, 14):  # the guide rail the stems run in, under the cap
        P(img, x, 2, SPRP[2])
        P(img, x, 3, SPRP[0])
    for x in range(2, 14):  # the mortar's iron lip along the sill
        P(img, x, 14, IRON[2] if x % 4 == 2 else IRON[1])  # dull, so the shoes stand off it
    for x in range(2, 14):  # the camshaft
        for y, tone in zip(range(CAM[0], CAM[1] + 1), (5, 3, 1, 0)):
            P(img, x, y, SOAK[tone] if x > 2 else OAKP[0])
    for i, x0 in enumerate(STEMS):
        up = 1 if i == LIFTED else 0
        for y in range(2, 12 - up):  # the stem
            P(img, x0, y, OAKP[5] if y > 2 else OAKP[2])  # oak planks' tones: pale, to stand off the dark
            P(img, x0 + 1, y, OAKP[1] if y > 2 else OAKP[0])
        for y, tones in zip(range(CAM[0], CAM[1] + 1), ((3, 2), (2, 1), (2, 1), (1, 0))):  # its cam, a disc edge on
            P(img, x0 + 2, y, IRON[tones[0]])
            P(img, x0 + 3, y, IRON[tones[1]])
        if up:  # the cam's nose under the tappet
            P(img, x0 + 2, 5, IRON[2])
            P(img, x0 + 3, 5, IRON[1])
        for dx, tone in zip(range(4), (3, 3, 2, 1)):  # the tappet
            P(img, x0 + dx, 5 - up, IRON[tone])
        for dx in range(-1, 3):  # the shoe
            P(img, x0 + dx, 12 - up, IRON[3] if dx < 1 else IRON[2])
            P(img, x0 + dx, 13 - up, IRON[2] if dx < 0 else IRON[1] if dx < 2 else IRON[0])
    for x, tone in ((2, 1), (4, 0), (7, 1), (8, 0), (13, 0)):  # broken ore in the mortar, in the dark
        P(img, x, 13, dim(COBBLE[tone], 0.75))
    return img


def battery_end():
    """Each end (north and south): the casing with the bearing the shaft comes in through."""
    return kn.casing(52, with_bearing=True)


def battery_top():
    """From above: the casing, a guide beam along the camshaft over the stems, their two ends in it."""
    img = kn.casing(53, across=True)
    for y in range(2, 14):
        for x, tone in zip(range(6, 10), (6, 4, 4, 1)):
            P(img, x, y, SPRP[tone])
        P(img, 10, y, kn.RECESS)
    for z0 in STEMS:
        for (dx, dy), c in {(0, 0): OAKP[6], (1, 0): OAKP[5], (0, 1): OAKP[5], (1, 1): OAKP[2]}.items():
            P(img, 7 + dx, z0 + dy, c)
        for x in (7, 8, 9):
            P(img, x, z0 + 2, SPRP[0])  # its shadow on the beam
        P(img, 9, z0, SPRP[0])
        P(img, 9, z0 + 1, SPRP[0])
    return img


# ---- models ----

def cube_elements():
    return [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': {f: {'texture': '#' + f} for f in FACES}}]


def rim_faces(inner, outer):
    faces = {'down': {'texture': '#side', 'cullface': 'down'}, 'up': {'texture': '#top'},
             'west': {'texture': '#side'}, 'east': {'texture': '#side'}}
    faces[inner] = {'texture': '#inner'}
    faces[outer] = {'texture': '#side'}
    return faces


BASE = {'from': [0, 0, 0], 'to': [16, 6, 16],
        'faces': {'down': {'texture': '#floor', 'cullface': 'down'}, 'up': {'texture': '#floor'},
                  'north': {'texture': '#side'}, 'south': {'texture': '#side'},
                  'west': {'texture': '#side'}, 'east': {'texture': '#side'}}}
RIM = {'from': [0, 6, 0], 'to': [16, 10, 2], 'faces': rim_faces('south', 'north')}
FAR_RIM = {'from': [0, 6, 14], 'to': [16, 10, 16], 'faces': rim_faces('north', 'south')}
LINING = {'particle': 'concord:block/channel_side', 'floor': 'minecraft:block/clay',
          'side': 'concord:block/channel_side', 'inner': 'concord:block/channel_inner',
          'top': 'concord:block/channel_top'}


def models():
    return {
        'models/block/well.json': {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
            'side': 'concord:block/well_side', 'top': 'concord:block/well_top', 'bottom': 'concord:block/well_bottom'}},
        'models/block/channel_base.json': {'parent': 'minecraft:block/block', 'textures': LINING, 'elements': [BASE]},
        'models/block/channel_rim.json': {'textures': LINING, 'elements': [RIM]},
        'models/block/channel_inventory.json': {'parent': 'minecraft:block/block', 'textures': LINING,
                                                'elements': [BASE, RIM, FAR_RIM]},
        'models/block/stamp_battery.json': {'parent': 'minecraft:block/cube', 'textures': {
            'particle': 'concord:block/stamp_battery_front',
            'north': 'concord:block/stamp_battery_end', 'south': 'concord:block/stamp_battery_end',
            'east': 'concord:block/stamp_battery_front', 'west': 'concord:block/stamp_battery_front',
            'up': 'concord:block/stamp_battery_top', 'down': 'concord:block/casing'}},
        'blockstates/stamp_battery.json': {'variants': {
            'axis=x': {'model': 'concord:block/stamp_battery', 'y': 90},
            'axis=z': {'model': 'concord:block/stamp_battery'}}},
    }


# ---- checks ----

def check(made, mods):
    """Nothing green or orange (those mean in and out), no holes, the channel's boxes as they were,
    its coping's ends one tone and its joints the same from both sides, the battery's camshaft and
    bearing on the shaft's line and its ends along `axis`, every texture named written or there,
    and (with the jar) every palette vanilla's."""
    for name, img in made.items():
        assert img.size == (N, N), name
        for x in range(N):
            for y in range(N):
                r, g, b, a = img.getpixel((x, y))
                assert a == 255, f'{name} has a hole at {x}, {y}'
                assert not (g > r + 24 and g > b + 24), f'{name} is green at {x}, {y}'
                assert not (r > 200 and 90 < g < 170 and b < 70), f'{name} is orange at {x}, {y}'
    top = made['channel_top']
    corner = {top.getpixel((x, y)) for x in (0, 1, 14, 15) for y in (0, 1)}
    assert len(corner) == 1, 'the coping\'s ends must be one tone: two rims share the corner'
    for x in range(N):
        assert top.getpixel((x, 0)) == top.getpixel((15 - x, 0)), 'the coping reads the same from both ends'
    assert all(15 - x in JOINTS for x in JOINTS)
    here = os.path.join(kn.ASSETS, 'models', 'block')
    for name in ('channel_base', 'channel_rim', 'channel_inventory'):
        path = os.path.join(here, name + '.json')
        if os.path.exists(path):
            with open(path) as fh:
                old = json.load(fh)
            boxes = [(e['from'], e['to'], sorted(e['faces'])) for e in old['elements']]
            assert boxes == [(e['from'], e['to'], sorted(e['faces'])) for e in mods[f'models/block/{name}.json']['elements']], name
    end, front = made['stamp_battery_end'], made['stamp_battery_front']
    for y in range(6, 10):
        for x in range(6, 10):
            assert end.getpixel((x, y))[:3] in (kn.BORE, kn.DARK), 'the bore is the shaft\'s 4 x 4'
    assert front.getpixel((8, CAM[0]))[:3] == SOAK[5] and front.getpixel((8, CAM[1]))[:3] == SOAK[0], 'the camshaft is on the shaft\'s line'
    battery = mods['models/block/stamp_battery.json']['textures']
    assert battery['north'] == battery['south'] == 'concord:block/stamp_battery_end'
    states = mods['blockstates/stamp_battery.json']['variants']
    assert states['axis=z'].get('y', 0) == 0 and states['axis=x']['y'] == 90, 'north and south lie along the axis'
    for path, model in mods.items():
        for ref in model.get('textures', {}).values():
            if ref.startswith('concord:block/'):
                name = ref.split('/', 1)[1]
                assert name in made or os.path.exists(os.path.join(kn.ASSETS, 'textures', 'block', name + '.png')), f'{path} names {ref}'
    jar = kn.vanilla_jar()
    if jar:
        for name, pal in MEASURED.items():
            have = set(kn.vanilla_png(jar, f'block/{name}').convert('RGB').getdata())
            assert all(c in have for c in pal), name
        assert 'assets/minecraft/textures/block/clay.png' in jar.namelist()


# ---- the sheet: a small tracer for blocks set side by side ----

SHADE = {(0, 1): 1.0, (0, -1): 0.5}  # by the world's axis a face ends up on: up, down, then z 0.8 and x 0.6


def turn(v, n):
    """A vector (or an array of them) turned n quarters about y, as a blockstate's y turns a model."""
    x, y, z = v[..., 0], v[..., 1], v[..., 2]
    for _ in range(n % 4):
        x, z = -z, x
    import numpy as np
    return np.stack([x, y, z], -1)


def trace(scene, view=(1, 1.1, -1), k=6):
    """scene: a list of (elements, textures, (x, y, z) in blocks, quarter turns about y, clear).
    textures maps a face's '#key' to an image; a `clear` model is laid over the rest (water)."""
    import numpy as np

    def norm(v):
        v = np.array(v, dtype=float)
        return v / np.linalg.norm(v)

    f = -norm(view)
    r = norm(np.cross(f, (0, 1, 0)))
    u = np.cross(r, f)
    corners = np.array([[(bx + i) * 16, (by + j) * 16, (bz + l) * 16] for _, _, (bx, by, bz), _, _ in scene
                        for i in (0, 1) for j in (0, 1) for l in (0, 1)], dtype=float)
    centre = (corners.max(0) + corners.min(0)) / 2
    xs, ys = (corners - centre) @ r, (corners - centre) @ u
    W, H = int((xs.max() - xs.min()) * k) + 2, int((ys.max() - ys.min()) * k) + 2
    SX, SY = np.meshgrid(xs.min() + (np.arange(W) + 0.5) / k, ys.max() - (np.arange(H) + 0.5) / k)
    origin = centre + SX[..., None] * r + SY[..., None] * u - 4000 * f
    best = np.full((H, W), np.inf)
    out = np.zeros((H, W, 4), dtype=np.uint8)
    over_t = np.full((H, W), np.inf)
    over = np.zeros((H, W, 4), dtype=float)
    sides = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}
    for elements, textures, at, n, clear in scene:
        off = np.array(at, dtype=float) * 16
        o = turn(origin - off - 8, -n) + 8
        d = turn(np.array(f), -n)
        for e in elements:
            lo, hi = np.array(e['from'], float), np.array(e['to'], float)
            for name, face in e['faces'].items():
                axis, side = sides[name]
                normal = np.zeros(3)
                normal[axis] = 1 if side else -1
                if normal @ d >= 0:
                    continue
                plane = (hi if side else lo)[axis]
                t = (plane - o[..., axis]) / d[axis]
                p = o + t[..., None] * d
                a, b = [i for i in range(3) if i != axis]
                eps = 1e-6
                hit = ((p[..., a] >= lo[a] - eps) & (p[..., a] <= hi[a] + eps) & (p[..., b] >= lo[b] - eps)
                       & (p[..., b] <= hi[b] + eps) & (t < (over_t if clear else best)))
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
                u1, v1, u2, v2 = face.get('uv') or blocks.default_uv(name, lo, hi)
                tu = np.clip(np.floor(u1 + s * (u2 - u1)).astype(int), math.floor(min(u1, u2)), math.ceil(max(u1, u2)) - 1)
                tv = np.clip(np.floor(v1 + w * (v2 - v1)).astype(int), math.floor(min(v1, v2)), math.ceil(max(v1, v2)) - 1)
                img = np.array(textures[face['texture'].lstrip('#')].convert('RGBA'))
                col = img[np.clip(tv, 0, 15), np.clip(tu, 0, 15)].astype(float)
                wn = turn(normal, n)
                col[..., :3] *= 1.0 if wn[1] > 0.5 else 0.5 if wn[1] < -0.5 else 0.8 if abs(wn[2]) > 0.5 else 0.6
                if clear:
                    over[hit] = col[hit]
                    over_t[hit] = t[hit]
                else:
                    hit &= col[..., 3] > 0
                    out[hit] = col[hit].astype(np.uint8)
                    best[hit] = t[hit]
    show = over_t < best
    alpha = (over[..., 3:4] / 255) * show[..., None]
    rgb = out[..., :3] * (1 - alpha) + over[..., :3] * alpha
    res = np.concatenate([rgb, np.maximum(out[..., 3:4], 255 * show[..., None])], -1)
    return Image.fromarray(res.astype(np.uint8), 'RGBA')


def cube(tex, at=(0, 0, 0), n=0, **faces):
    """A whole block: tex gives images by name, faces which name each face wears ('all' for the rest)."""
    return (cube_elements(), {f: tex[faces.get(f, faces.get('all'))] for f in FACES}, at, n, False)


def column(tex, side, top, bottom=None, at=(0, 0, 0)):
    return cube(tex, at, all=side, up=top, down=bottom or top)


def sheet(out, made, mods):
    """One sheet: vanilla's materials, then each block before and after with its faces, alone and
    in a setting, the workshop and the tables from blocks.py, and the items as a slot shows them."""
    jar = kn.vanilla_jar()
    try:
        import numpy  # noqa: F401
    except ImportError:
        jar = None
    if not jar:
        print('no sheet: it needs numpy and the client jar under build/moddev/artifacts')
        return
    V = {}
    for name in ('cobblestone', 'composter_top', 'terracotta', 'clay', 'bricks', 'oak_planks', 'spruce_planks',
                 'stripped_oak_log', 'stripped_oak_log_top', 'stripped_spruce_log', 'dark_oak_planks',
                 'stripped_dark_oak_log_top', 'spruce_log', 'crafter_north', 'crafter_east', 'crafter_west',
                 'crafter_top', 'crafter_bottom', 'dirt', 'stone', 'farmland_moist', 'grass_block_top', 'water_still',
                 'stone_bricks'):
        V[name] = kn.vanilla_png(jar, f'block/{name}').crop((0, 0, N, N))
    V['grass'] = Image.merge('RGBA', [c.point(lambda v, k=k: int(v * k / 255)) for c, k in
                                      zip(V['grass_block_top'].split(), (0x91, 0xBD, 0x59, 255))])
    V['water'] = Image.merge('RGBA', [c.point(lambda v, k=k: int(v * k / 255)) for c, k in
                                      zip(V['water_still'].split(), (0x3F, 0x76, 0xE4, 255))])
    V['planks_turned'] = V['dark_oak_planks'].transpose(Image.ROTATE_90)

    def repo(name):
        return Image.open(os.path.join(kn.ASSETS, 'textures', 'block', name + '.png')).convert('RGBA').crop((0, 0, N, N))

    T = dict(V)
    T.update(made)
    for name in ('casing', 'gearbox_side', 'gearbox_end', 'mine_side', 'mine_top', 'town_hall_side', 'town_hall_top',
                 'workbench_top', 'workbench_side', 'workbench_bottom', 'study_desk_top', 'study_desk_side',
                 'study_desk_bottom'):
        T[name] = repo(name)
    for face, img in blocks.controller('workshop').items():
        T['workshop_' + face] = img
    T['workbench_leg'] = blocks.table_leg(blocks.WOOD, 64)
    T['study_desk_leg'] = blocks.table_leg(blocks.DARKWOOD, 74)
    T['pipe'] = Image.new('RGBA', (N, N), (58, 60, 66, 255))

    BG = (46, 46, 52, 255)
    rows = []

    def big(img, k=6):
        return img.resize((img.width * k, img.height * k), Image.NEAREST)

    def labelled(img, text):
        im = Image.new('RGBA', (max(img.width, 6 * len(text) + 4), img.height + 14), BG)
        im.alpha_composite(img, (0, 14))
        ImageDraw.Draw(im).text((0, 1), text, fill=(225, 225, 225))
        return im

    def row(title, items):
        rows.append((title, [labelled(i, t) for t, i in items]))

    # vanilla's materials
    row('vanilla, from the jar (the sheet only)', [(n, big(V[n], 4)) for n in (
        'cobblestone', 'bricks', 'clay', 'stripped_oak_log', 'oak_planks', 'stripped_spruce_log', 'spruce_planks', 'stone_bricks')]
        + [('ours: cobble', big(cobble(21), 4)), ('casing', big(T['casing'], 4)), ('gearbox_end', big(T['gearbox_end'], 4))])

    grass = lambda at: cube(T, at, all='dirt', up='grass')  # noqa: E731
    stone = lambda at: cube(T, at, all='stone')  # noqa: E731

    # the well head
    def well_scene(well):
        scene = [grass((x, -1, z)) for x in range(3) for z in range(3)] + [well]
        scene.append(([{'from': [6, 0, 6], 'to': [10, 16, 10], 'faces': {f: {'texture': '#pipe'} for f in FACES}}],
                      T, (1, 1, 1), 0, False))
        return trace(scene, (1, 1.2, -1), 5)

    old_well = column(T, 'cobblestone', 'composter_top')
    new_well = lambda at=(0, 0, 0): column(T, 'well_side', 'well_top', 'well_bottom', at)  # noqa: E731
    row('well head', [
        ('before', trace([old_well])), ('side', big(made['well_side'])), ('top', big(made['well_top'])),
        ('bottom', big(made['well_bottom'])), ('after', trace([new_well()])), ('from below', trace([new_well()], (1, -1.1, -1))),
        ('before, a pipe up', well_scene(column(T, 'cobblestone', 'composter_top', at=(1, 0, 1)))),
        ('after, a pipe up', well_scene(new_well((1, 0, 1)))),
        ('beside cobblestone', trace([new_well(), cube(T, (0, 0, 1), all='cobblestone'), cube(T, (0, 0, 2), all='oak_planks')], (1, 1.1, -1), 5)),
    ])

    # the channel
    def channel(tex, cells, wet, ground=True):
        water = [{'from': [0, 6, 0], 'to': [16, 9, 16], 'faces': {'up': {'texture': '#water'}}}]
        scene = []
        if ground:
            for x in range(5):
                for z in range(4):
                    if (x, z) in cells:
                        scene.append(stone((x, -1, z)))
                    elif z >= 2 and x != 4:
                        scene.append(([{'from': [0, 0, 0], 'to': [16, 15, 16], 'faces': {
                            f: {'texture': '#farmland_moist' if f == 'up' else '#dirt'} for f in FACES}}], T, (x, 0, z), 0, False))
                        scene.append(stone((x, -1, z)))
                    else:
                        scene.append(grass((x, 0, z)))
                        scene.append(stone((x, -1, z)))
        for x, z in cells:
            scene.append(([BASE], tex, (x, 0, z), 0, False))
            for n, (dx, dz) in enumerate(((0, -1), (1, 0), (0, 1), (-1, 0))):
                if (x + dx, z + dz) not in cells:
                    scene.append(([RIM], tex, (x, 0, z), n, False))
            if wet:
                scene.append((water, {'water': T['water']}, (x, 0, z), 0, True))
        return scene

    before = {'floor': T['terracotta'], 'side': T['terracotta'], 'inner': T['terracotta'], 'top': T['terracotta']}
    after = {'floor': T['clay'], 'side': made['channel_side'], 'inner': made['channel_inner'], 'top': made['channel_top']}
    run = {(0, 1), (1, 1), (2, 1), (3, 1), (3, 2), (3, 3)}
    piece = [([BASE, RIM, FAR_RIM], after, (0, 0, 0), 0, False)]
    row('irrigation channel', [
        ('side', big(made['channel_side'])), ('inner', big(made['channel_inner'])), ('top', big(made['channel_top'])),
        ('floor: vanilla clay', big(V['clay'])),
        ('before', trace([([BASE, RIM, FAR_RIM], before, (0, 0, 0), 0, False)])),
        ('after (the item)', trace(piece)),
        ('end on', trace(piece, (-1, 0.6, 0.25))),
        ('a lone one, wet', trace(channel(after, {(0, 0)}, True, False))),
    ])
    row('irrigation channel in a field', [
        ('before, dry', trace(channel(before, run, False), (1, 1.5, -1.4), 4)),
        ('before, wet', trace(channel(before, run, True), (1, 1.5, -1.4), 4)),
        ('after, dry', trace(channel(after, run, False), (1, 1.5, -1.4), 4)),
        ('after, wet', trace(channel(after, run, True), (1, 1.5, -1.4), 4)),
        ('after, from the other side', trace(channel(after, run, True), (-1, 1.3, 1.2), 4)),
    ])

    # the stamp battery
    shaft = [{'from': [6, 6, 0], 'to': [10, 10, 16], 'faces': {
        'north': {'texture': '#end', 'uv': [6, 6, 10, 10]}, 'south': {'texture': '#end', 'uv': [6, 6, 10, 10]},
        'up': {'texture': '#log', 'uv': [0, 0, 4, 16]}, 'down': {'texture': '#log', 'uv': [4, 0, 8, 16]},
        'east': {'texture': '#turned', 'uv': [0, 8, 16, 12]}, 'west': {'texture': '#turned', 'uv': [0, 12, 16, 16]}}}]
    logs = {'end': T['stripped_oak_log_top'], 'log': T['stripped_oak_log'],
            'turned': T['stripped_oak_log'].transpose(Image.ROTATE_90)}
    old_battery = lambda at=(0, 0, 0), n=0: cube(T, at, n, all='planks_turned', north='stripped_dark_oak_log_top',  # noqa: E731
                                                 south='stripped_dark_oak_log_top', up='dark_oak_planks', down='dark_oak_planks')
    new_battery = lambda at=(0, 0, 0), n=0: cube(T, at, n, north='stamp_battery_end', south='stamp_battery_end',  # noqa: E731
                                                 east='stamp_battery_front', west='stamp_battery_front',
                                                 up='stamp_battery_top', down='casing')

    def battery_scene(battery):
        scene = [stone((x, -1, z)) for x in range(3) for z in range(5)]
        scene += [battery((0, 0, 1)), battery((0, 0, 2)), (shaft, logs, (0, 0, 0), 0, False), (shaft, logs, (0, 0, 3), 0, False),
                  cube(T, (0, 0, 4), all='gearbox_side', north='gearbox_end', south='gearbox_end'),
                  battery((2, 0, 3), 1), (shaft, logs, (1, 0, 3), 1, False)]
        return trace(scene, (1.3, 1.0, -1), 5)

    row('stamp battery', [
        ('before', trace([old_battery()])), ('front', big(made['stamp_battery_front'])), ('end', big(made['stamp_battery_end'])),
        ('top', big(made['stamp_battery_top'])), ('bottom: casing', big(T['casing'])),
        ('after, axis z', trace([new_battery()])), ('axis x', trace([new_battery(n=1)])),
        ('from behind', trace([new_battery()], (-1, 0.7, 1.3))),
    ])
    row('stamp battery on a line of shafts', [
        ('before', battery_scene(old_battery)), ('after: two along z, a gearbox, one along x', battery_scene(new_battery)),
        ('front, 3 x 1', big(Image.merge('RGBA', Image.new('RGBA', (48, 16)).split()), 1)),
    ])
    three = Image.new('RGBA', (48, 16))
    for i in range(3):
        three.paste(made['stamp_battery_front'], (i * 16, 0))
    rows[-1][1][-1] = labelled(big(three, 5), 'front, three in a row')

    # the workshop
    old_shop = cube(T, north='crafter_north', south='crafter_north', east='crafter_east', west='crafter_west',
                    up='crafter_top', down='crafter_bottom')
    shop = lambda at=(0, 0, 0): column(T, 'workshop_side', 'workshop_top', 'workshop_bottom', at)  # noqa: E731
    row('workshop (blocks.py)', [
        ('before', trace([old_shop])), ('side', big(T['workshop_side'])), ('top', big(T['workshop_top'])),
        ('bottom', big(T['workshop_bottom'])), ('after', trace([shop()])),
        ('town hall, workshop, mine; a battery', trace(
            [stone((x, -1, z)) for x in range(4) for z in range(2)] + [
                column(T, 'town_hall_side', 'town_hall_top', at=(0, 0, 0)), shop((1, 0, 0)),
                column(T, 'mine_side', 'mine_top', at=(2, 0, 0)), new_battery((3, 0, 0), 1)], (-0.6, 0.9, -1), 5)),
    ])

    # the tables
    def table(name, leg):
        with open(os.path.join(kn.ASSETS, 'models', 'block', name + '.json')) as fh:
            model = json.load(fh)
        tex = {'top': T[name + '_top'], 'side': T[name + '_side'], 'bottom': T[name + '_bottom'], 'leg': T[leg]}
        return (model['elements'], tex, (0, 0, 0), 0, False)

    floor = [cube(T, (x, -1, z), all='oak_planks') for x in (-1, 0, 1) for z in (-1, 0, 1)]
    items = []
    for name in ('workbench', 'study_desk'):
        items += [(f'{name}: leg', big(T[name + '_leg'])), ('before', trace(floor + [table(name, 'spruce_log')], (1, 0.7, -1.3), 5)),
                  ('after', trace(floor + [table(name, name + '_leg')], (1, 0.7, -1.3), 5)),
                  ('low', trace([table(name, name + '_leg')], (1, 0.25, -1.4), 6))]
    row('table legs (blocks.py)', items)

    # the items, as a slot shows them
    def slot(scene, size):
        icon = trace(scene, (1, 0.8165, -1), 10)
        w = round(size * 14.1 / 16)
        icon = icon.resize((w, max(1, round(icon.height * w / icon.width))), Image.LANCZOS)
        im = Image.new('RGBA', (size + 2, size + 2), (139, 139, 139, 255))
        im.alpha_composite(icon, ((size + 2 - icon.width) // 2, (size + 2 - icon.height) // 2))
        return im

    icons = [('well', [new_well()]), ('channel', piece), ('stamp battery', [new_battery()]), ('workshop', [shop()]),
             ('workbench', [table('workbench', 'workbench_leg')]), ('study desk', [table('study_desk', 'study_desk_leg')])]
    strip = Image.new('RGBA', (len(icons) * 150, 110), BG)
    d = ImageDraw.Draw(strip)
    for i, (name, scene) in enumerate(icons):
        d.text((i * 150, 0), name, fill=(225, 225, 225))
        strip.alpha_composite(slot(scene, 16), (i * 150, 20))
        strip.alpha_composite(slot(scene, 32), (i * 150 + 24, 20))
        strip.alpha_composite(big(slot(scene, 16), 4), (i * 150 + 64, 20))
    row('items in a slot: 1x, 2x, and 1x enlarged', [('', strip)])

    pad = 12
    W = max(sum(i.width + pad for i in items) for _, items in rows) + pad
    H = sum(max(i.height for i in items) + 18 + pad for _, items in rows) + pad
    im = Image.new('RGBA', (W, H), BG)
    d = ImageDraw.Draw(im)
    y = pad
    for title, items in rows:
        d.text((pad, y), title, fill=(255, 214, 120))
        x = pad
        for i in items:
            im.alpha_composite(i, (x, y + 16))
            x += i.width + pad
        y += max(i.height for i in items) + 18 + pad
    im.save(os.path.join(out, '_yard.png'))


def main(out):
    made = {
        'well_side': well_side(), 'well_top': well_top(), 'well_bottom': well_bottom(),
        'channel_side': channel_side(), 'channel_inner': channel_inner(), 'channel_top': channel_top(),
        'stamp_battery_front': battery_front(), 'stamp_battery_end': battery_end(), 'stamp_battery_top': battery_top(),
    }
    mods = models()
    check(made, mods)
    os.makedirs(os.path.join(out, 'textures', 'block'), exist_ok=True)
    for name, img in made.items():
        img.save(os.path.join(out, 'textures', 'block', name + '.png'))
    for path, model in mods.items():
        full = os.path.join(out, *path.split('/'))
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, 'w', newline='\n') as fh:
            fh.write(json.dumps(model, indent=2) + '\n')
    sheet(out, made, mods)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
