"""The solar still (a basin still: a pan of brine under a sloping pane of glass) and the salt it leaves.

python tools/textures/solar_still.py <dir>   writes
  textures/block/solar_still_side.png        (the north and south walls from outside, rows heights)
  textures/block/solar_still_end.png         (the west and east walls from outside, cut to the slope)
  textures/block/solar_still_inside.png      (the pitched lining of the south wall, rows heights)
  textures/block/solar_still_end_inside.png  (the lining of the west and east walls, cut to the slope)
  textures/block/solar_still_top.png         (from above: wall tops, the gutter, its lip, the brine)
  textures/block/solar_still_glass.png       (the pane: a frame, two glazing bars, translucent glass)
  textures/block/solar_still_bottom.png      (plain boards)
  textures/item/salt.png
  models/block/solar_still.json, models/item/solar_still.json, models/item/salt.json
  blockstates/solar_still.json
  _solar_still.png                           (8x sheet, the model ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

The still fills the block's footprint and is 10 px tall. The pan is oak boards (blocks.py's WOOD), lined
with pitch. The low wall is north (3 px), the high wall south (10 px); the west and east walls are 3 px
with a gable above, two flat faces whose textures are cut to the slope (so the model is translucent, which
also draws the cut). The pane is one box 0.5 px thick turned 22.5 degrees about x at [8, 3, 0], rising
from the low wall to the high one. Inside, from the north: the gutter (fresh water, z 1 to 3), its lip
(z 3 to 4), then brine (z 4 to 15) with a salt crust round its edge.

Faces read their textures by where they sit: side and inside by x and 16 - y, end and end_inside by z
and 16 - y (north on the left), top by x and z. So the boxes in model() and the drawing must agree.
Green means an inlet and orange an outlet elsewhere, so the brine is kept grey with only a little green.

The salt is a heap of coarse crystals: white, grey-blue in shadow, square facets and a few glints.
"""
import json
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks as bl  # noqa: E402
from blocks import N, R, WOOD, hexc  # noqa: E402
from minerals import Canvas  # noqa: E402

PITCH = R('#14110e', '#1e1a16', '#2a2520', '#38322b')  # the pan's lining
BRINE = R('#34443f', '#43564f', '#536860', '#6a8076')  # grey water, a little green
FRESH = R('#2c5a86', '#4a7eac', '#7fb0d6')  # condenser.py's water, a step lighter
CRUST = R('#8e9cb0', '#b6c2d0', '#dce4ec', '#ffffff')
GLASS = (206, 230, 244)
SALT = R('#4c586e', '#8a98b0', '#b2bed0', '#d2dae6', '#ecf0f6', '#ffffff')  # outline, then shadow to glint

LOW, HIGH = 3, 10  # the low (north) and high (south) walls' heights
TILT = 22.5  # the only shallow angle a model may turn by
SLOPE = math.tan(math.radians(TILT))
GUTTER, LIP = (1, 3), 3  # the gutter's z range and its lip's z; brine from z 4 to 15
SEAMS = (9, 12)  # rows of the joints between the walls' boards


def under_pane(z, y):
    """Whether the wall texel at depth z and height y (its lower edge) is under the glass."""
    if z == 0:
        return y < LOW
    if z == 15:
        return y < HIGH
    return y + 0.5 < LOW + (z + 0.5) * SLOPE + 0.25


def rgba(c, a=255):
    return tuple(c) + (a,)


def board_tone(rnd, y, top):
    """Horizontal boards with joints at SEAMS: lit along the top of each, dark at the foot."""
    c = WOOD[2] if rnd.random() < 0.72 else WOOD[rnd.choice((1, 3))]
    if y == top:
        c = WOOD[4] if rnd.random() < 0.8 else WOOD[3]
    elif y in SEAMS:
        c = WOOD[0]
    elif y - 1 in SEAMS and rnd.random() < 0.5:
        c = WOOD[3]
    elif y == 15:
        c = WOOD[1]
    return c


def side():
    """The north wall reads rows 13 to 15, the south rows 6 to 15."""
    rnd = random.Random(301)
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), rgba(board_tone(rnd, y, 16 - HIGH)))
    for y in (7, 10, 13):  # a nail at each end of each board
        for x in (1, 14):
            im.putpixel((x, y), rgba(WOOD[0]))
    return im


def end():
    """The west wall from outside (the east one mirrored): north on the left, cut to the slope."""
    rnd = random.Random(302)
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for z in range(N):
        for row in range(N):
            y = 15 - row
            if not under_pane(z, y):
                continue
            c = board_tone(rnd, row, -1)
            if not under_pane(z, y + 1) and row not in SEAMS:
                c = WOOD[3]  # the edge the pane rests on
            if z in (0, 15) and row not in SEAMS:
                c = WOOD[1] if rnd.random() < 0.6 else WOOD[2]  # the long walls' end grain
            im.putpixel((z, row), rgba(c))
    return im


def lining_tone(rnd, row):
    c = PITCH[1] if rnd.random() < 0.7 else PITCH[rnd.choice((0, 2))]
    if row == 13:  # the crust at the waterline
        c = CRUST[rnd.choice((0, 1, 1, 2))] if rnd.random() < 0.8 else PITCH[2]
    elif row == 12 and rnd.random() < 0.3:
        c = CRUST[0]  # an old tide mark
    elif row == 7:
        c = PITCH[0]  # in the pane's shadow
    return c


def inside():
    """The south wall's inner face: pitch, a crust where the brine stands, the bare rail on row 6."""
    rnd = random.Random(303)
    im = Image.new('RGBA', (N, N))
    for row in range(N):
        for x in range(N):
            c = lining_tone(rnd, row)
            if row <= 16 - HIGH:
                c = WOOD[3] if rnd.random() < 0.7 else WOOD[4]
            im.putpixel((x, row), rgba(c))
    return im


def end_inside():
    """The west and east walls' inner faces, cut as end() is."""
    rnd = random.Random(304)
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for z in range(N):
        for row in range(N):
            if under_pane(z, 15 - row):
                im.putpixel((z, row), rgba(lining_tone(rnd, row)))
    return im


def top():
    """From above, north at the top: wall tops, the gutter's fresh water, its lip, the brine and its crust."""
    rnd = random.Random(305)
    im = Image.new('RGBA', (N, N))
    for z in range(N):
        for x in range(N):
            edge = x in (0, 15) or z in (0, 15)
            if edge:
                c = WOOD[4] if (z == 0 or x == 0) and rnd.random() < 0.7 else WOOD[3]
            elif z < GUTTER[1]:
                c = FRESH[0] if z == GUTTER[0] else FRESH[1]
                if z > GUTTER[0] and rnd.random() < 0.2:
                    c = FRESH[2]
            elif z == LIP:
                c = WOOD[4] if rnd.random() < 0.6 else WOOD[3]
            else:
                c = BRINE[1] if rnd.random() < 0.7 else BRINE[rnd.choice((0, 2))]
                if z == LIP + 1 or x == 1:
                    c = BRINE[0]  # under the lip and the west wall
                rim = min(x - 1, 14 - x, z - (LIP + 1), 14 - z)
                if rim == 0 and rnd.random() < 0.82:
                    c = CRUST[rnd.choice((0, 1, 1, 2, 2, 3))]
                elif rim == 1 and rnd.random() < 0.22:
                    c = CRUST[0]
            im.putpixel((x, z), rgba(c))
    for x, z in ((4, 8), (5, 8), (9, 11), (10, 11), (11, 11), (7, 6), (8, 6)):  # slow ripples
        im.putpixel((x, z), rgba(BRINE[3]))
    return im


def glass():
    """The pane from above, its low edge at the top: a frame, two glazing bars, three lights with
    a faint sheen along the top of each, one glint, and condensation running down to a bead."""
    rnd = random.Random(306)
    im = Image.new('RGBA', (N, N))
    bars = (5, 10)
    for y in range(N):
        for x in range(N):
            if x == 0 or y == 0:
                c = rgba(WOOD[4] if rnd.random() < 0.75 else WOOD[3])
            elif x == 15 or y == 15:
                c = rgba(WOOD[2] if rnd.random() < 0.75 else WOOD[3])
            elif x in bars:
                c = rgba(WOOD[3] if rnd.random() < 0.75 else WOOD[4])
            else:
                c = rgba(GLASS, 90 if y == 14 else 60)
            im.putpixel((x, y), c)
    # streaks: (column, the bead's row, length), running up the slope from the bead
    for x, y0, n in ((3, 3, 4), (8, 5, 6), (12, 2, 3), (13, 8, 5)):
        for i in range(n):
            im.putpixel((x, y0 + i), rgba((238, 248, 255), 190 if i == 0 else 112 if i < n - 1 else 80))
    for x, y in ((2, 9), (1, 10), (7, 12), (6, 13)):  # glints, aslant
        im.putpixel((x, y), rgba((255, 255, 255), 140))
    return im


def bottom():
    return bl.plank_bottom(WOOD, 307)


# The heap's left and right edges by row, from its peak (row 4) to its foot (row 13): low, wide and stepped.
HEAP = [(7, 8), (6, 8), (6, 9), (5, 10), (4, 10), (3, 11), (3, 12), (2, 12), (2, 13), (2, 13)]


def salt():
    """A heap of coarse salt: a low stepped mound lit from the top left, made of 2 x 2 crystals each a tone
    of its own with a bright corner toward the light and a grey-blue one away from it, and a few glints."""
    rnd = random.Random(417)
    shape = {}
    tone = {}
    for i, (x0, x1) in enumerate(HEAP):
        y = 4 + i
        for x in range(x0, x1 + 1):
            f = (x - x0) / max(1, x1 - x0)
            v = 4 if f < 0.25 else 3 if f < 0.62 else 2
            # crystals: cells of 2 x 2, staggered row by row like stacked grains
            cell = ((x + (y // 2) % 2) // 2, y // 2)
            if cell not in tone:
                tone[cell] = rnd.choice((-1, 0, 0, 1))
            v += tone[cell]
            cx, cy = (x + (y // 2) % 2) % 2, y % 2
            if (cx, cy) == (0, 0):
                v += 1
            elif (cx, cy) == (1, 1):
                v -= 1
            if y == 13:
                v -= 1  # the foot in shade
            shape[(x, y)] = max(1, min(4, v))
    for p in ((7, 4), (6, 7), (9, 8), (4, 10), (8, 11), (11, 12)):  # glints
        shape[p] = 5
    c = Canvas()
    c.paint(shape, SALT)
    return c.image()


# ---- the model ----

def box(name, lo, hi, faces, rotation=None):
    """faces: name -> (texture, how). how is 'pos' (read the texture where the face sits), 'flip' (the
    same, mirrored across, for the end views) or a uv; a fourth entry is a cullface."""
    x1, y1, z1 = lo
    x2, y2, z2 = hi
    pos = {
        'north': [16 - x2, 16 - y2, 16 - x1, 16 - y1], 'south': [x1, 16 - y2, x2, 16 - y1],
        'west': [z1, 16 - y2, z2, 16 - y1], 'east': [16 - z2, 16 - y2, 16 - z1, 16 - y1],
        'up': [x1, z1, x2, z2], 'down': [x1, 16 - z2, x2, 16 - z1],
    }
    out = {'__comment': name, 'from': list(lo), 'to': list(hi)}
    if rotation:
        out['rotation'] = rotation
    out['faces'] = {}
    for face, spec in faces.items():
        tex, how = spec[0], spec[1]
        uv = list(pos[face]) if how in ('pos', 'flip') else list(how)
        if how == 'flip':
            uv[0], uv[2] = 16 - uv[0], 16 - uv[2]
        f = {'uv': uv, 'texture': '#' + tex}
        if len(spec) > 2:
            f['cullface'] = spec[2]
        out['faces'][face] = f
    return out


PANE_FROM, PANE_TO = 0.25, 16.2  # along the slope from the pivot, before turning


def model():
    # The end textures are the west view (u = z). A west face reads that as it sits; an east face mirrored.
    west, east = 'pos', 'flip'
    els = [
        box('floor', (0, 0, 0), (16, 1, 16), {'down': ('bottom', 'pos', 'down')}),
        box('north wall, the low one', (0, 0, 0), (16, LOW, 1), {
            'north': ('side', 'pos', 'north'), 'up': ('top', 'pos'),
            'west': ('end', west, 'west'), 'east': ('end', east, 'east'),
            'south': ('inside', 'pos')}),
        box('south wall, the high one', (0, 0, 15), (16, HIGH, 16), {
            'south': ('side', 'pos', 'south'), 'up': ('top', 'pos'),
            'west': ('end', west, 'west'), 'east': ('end', east, 'east'),
            'north': ('inside', 'pos')}),
        box('west wall and its gable', (0, 0, 1), (1, HIGH, 15), {
            'west': ('end', west, 'west'), 'east': ('end_inside', east)}),
        box('east wall and its gable', (15, 0, 1), (16, HIGH, 15), {
            'east': ('end', east, 'east'), 'west': ('end_inside', west)}),
        box('fresh water in the gutter', (1, 1, GUTTER[0]), (15, 2.5, GUTTER[1]), {'up': ('top', 'pos')}),
        box("the gutter's lip", (1, 1, LIP), (15, LOW, LIP + 1), {
            'up': ('top', 'pos'), 'south': ('inside', 'pos'), 'north': ('top', [1, LIP, 15, LIP + 0.5])}),
        box('brine', (1, 1, LIP + 1), (15, 2, 15), {'up': ('top', 'pos')}),
        box('the pane', (0, LOW, PANE_FROM), (16, LOW + 0.5, PANE_TO), {
            'up': ('glass', [0, 0, 16, 16]), 'down': ('glass', [0, 16, 16, 0]),
            'north': ('glass', [0, 0, 16, 1]), 'south': ('glass', [0, 15, 16, 16]),
            'west': ('glass', [0, 0, 1, 16]), 'east': ('glass', [15, 0, 16, 16])},
            rotation={'origin': [8, LOW, 0], 'axis': 'x', 'angle': -TILT}),
    ]
    tex = {k: 'concord:block/solar_still_' + k for k in ('side', 'end', 'inside', 'end_inside', 'top', 'glass', 'bottom')}
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:translucent',
        'textures': dict(particle=tex['side'], **tex),
        'elements': els,
    }


ITEM = {  # the block, raised a little in the slot as it is only 10 px tall
    'parent': 'concord:block/solar_still',
    'display': {'gui': {'rotation': [30, 225, 0], 'translation': [0, 1.5, 0], 'scale': [0.625, 0.625, 0.625]}},
}
BLOCKSTATE = {'variants': {'': {'model': 'concord:block/solar_still'}}}
SALT_ITEM = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/salt'}}


def turn(e):
    """An element's turn as a matrix (the game's: right handed about the axis), and its pivot."""
    import numpy as np
    r = e.get('rotation')
    if not r:
        return np.eye(3), np.zeros(3)
    a = math.radians(r['angle'])
    c, s = math.cos(a), math.sin(a)
    m = {'x': [[1, 0, 0], [0, c, -s], [0, s, c]], 'y': [[c, 0, s], [0, 1, 0], [-s, 0, c]],
         'z': [[c, -s, 0], [s, c, 0], [0, 0, 1]]}[r['axis']]
    return np.array(m), np.array(r['origin'], float)


def render(mdl, textures, view=(1, 1.1, -1), k=10):
    """blocks.py's tracer with turned elements and translucency: every face a ray meets is kept and
    they are laid over one another from the far one to the near one."""
    import numpy as np

    def norm(v):
        v = np.array(v, dtype=float)
        return v / np.linalg.norm(v)

    f = -norm(view)
    r = norm(np.cross(f, (0, 1, 0)))
    u = np.cross(r, f)
    centre = np.array((8.0, 8.0, 8.0))
    corners = np.array([(x, y, z) for x in (0, 16) for y in (0, 16) for z in (0, 16)], dtype=float) - centre
    xs, ys = corners @ r, corners @ u
    W, H = int((xs.max() - xs.min()) * k) + 2, int((ys.max() - ys.min()) * k) + 2
    sx = xs.min() + (np.arange(W) + 0.5) / k
    sy = ys.max() - (np.arange(H) + 0.5) / k
    SX, SY = np.meshgrid(sx, sy)
    world = centre + SX[..., None] * r + SY[..., None] * u - 40 * f
    faces = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}
    depths, cols = [], []
    for e in mdl['elements']:
        m, o = turn(e)
        origin = (world - o) @ m + o  # into the element's own frame
        fl = f @ m
        lo, hi = np.array(e['from'], float), np.array(e['to'], float)
        for name, face in e['faces'].items():
            axis, sd = faces[name]
            if (fl[axis] if sd else -fl[axis]) >= 0:
                continue  # facing away
            plane = (hi if sd else lo)[axis]
            t = (plane - origin[..., axis]) / fl[axis]
            p = origin + t[..., None] * fl
            a, b = [i for i in range(3) if i != axis]
            hit = (p[..., a] >= lo[a]) & (p[..., a] <= hi[a]) & (p[..., b] >= lo[b]) & (p[..., b] <= hi[b])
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
            u1, v1, u2, v2 = face['uv']
            tu = np.floor(u1 + s * (u2 - u1)).astype(int)
            tv = np.floor(v1 + w * (v2 - v1)).astype(int)
            tu = np.clip(tu, math.floor(min(u1, u2)), math.ceil(max(u1, u2)) - 1)
            tv = np.clip(tv, math.floor(min(v1, v2)), math.ceil(max(v1, v2)) - 1)
            img = np.array(textures[face['texture'].lstrip('#')].convert('RGBA'))
            col = img[tv, tu].astype(np.float32)
            col[..., :3] *= bl.SHADE[name]
            hit &= col[..., 3] > 0
            depths.append(np.where(hit, t, np.inf).astype(np.float32))
            cols.append(col)
    depths, cols = np.stack(depths), np.stack(cols)
    order = np.argsort(-depths, axis=0)
    out = np.zeros((H, W, 4), dtype=np.float32)
    for i in range(order.shape[0]):
        idx = order[i][None]
        t = np.take_along_axis(depths, idx, 0)[0]
        c = np.take_along_axis(cols, idx[..., None], 0)[0]
        al = np.where(np.isfinite(t), c[..., 3] / 255.0, 0.0)[..., None]
        out[..., :3] = c[..., :3] * al + out[..., :3] * (1 - al)
        out[..., 3:] = 255 * al + out[..., 3:] * (1 - al)
    return Image.fromarray(out.clip(0, 255).astype('uint8'), 'RGBA')


def bounds(mdl):
    """The model's corners after turning: (lowest, highest) per axis."""
    import numpy as np
    pts = []
    for e in mdl['elements']:
        m, o = turn(e)
        for x in (e['from'][0], e['to'][0]):
            for y in (e['from'][1], e['to'][1]):
                for z in (e['from'][2], e['to'][2]):
                    pts.append(m @ (np.array((x, y, z), float) - o) + o)
    pts = np.array(pts)
    return pts.min(axis=0), pts.max(axis=0)


def check(mdl, made):
    lo, hi = bounds(mdl)
    assert lo.min() >= -1e-6 and hi.max() <= 16 + 1e-6, ('outside the block', lo, hi)
    assert hi[1] <= HIGH + 1e-6, ('taller than the high wall', hi[1])
    for e in mdl['elements']:
        for name, face in e['faces'].items():
            assert all(0 <= v <= 16 for v in face['uv']), (e['__comment'], name, face['uv'])
            assert 'solar_still_' + face['texture'].lstrip('#') in made, face['texture']
    px = list(made['solar_still_glass'].getdata())
    assert any(0 < p[3] < 255 for p in px), 'the glass is not translucent'
    for name in ('solar_still_side', 'solar_still_bottom', 'solar_still_top', 'solar_still_inside'):
        assert all(p[3] == 255 for p in made[name].getdata()), name + ' has a hole'
    for name in ('solar_still_end', 'solar_still_end_inside'):
        img = made[name]
        for z in range(N):  # the cut follows the pane: each column solid up to it, clear above
            col = [img.getpixel((z, row))[3] for row in range(N)]
            assert col == sorted(col) and col[-1] == 255, (name, z)
    s = made['salt']
    assert all(s.getpixel(p)[3] == 0 for i in range(N) for p in ((i, 0), (0, i), (15, i))), 'salt at the slot edge'
    return lo, hi


def chequer(img, k):
    """An image at k times on a chequered ground, so what is clear shows."""
    big = img.convert('RGBA').resize((img.width * k, img.height * k), Image.NEAREST)
    ground = Image.new('RGBA', big.size)
    d = ImageDraw.Draw(ground)
    for y in range(0, big.height, k):
        for x in range(0, big.width, k):
            d.rectangle((x, y, x + k - 1, y + k - 1), fill=(92, 92, 100, 255) if (x // k + y // k) % 2 else (72, 72, 80, 255))
    ground.alpha_composite(big)
    return ground


def sheet(made, mdl, path, k=8):
    pad = 12
    names = ['side', 'end', 'inside', 'end_inside', 'top', 'glass', 'bottom']
    tex = {n: made['solar_still_' + n] for n in names}
    views = [render(mdl, tex, v, 12) for v in ((1, 1.1, -1), (-1.2, 0.7, 1), (1, 0.35, -0.6), (0.3, 2.6, -0.8), (-1, 1.1, -1))]
    W = max(len(names) * (N * k + pad), sum(v.width + pad for v in views)) + pad
    row2 = pad * 2 + N * k + 14
    row3 = row2 + max(v.height for v in views) + pad
    im = Image.new('RGBA', (W, row3 + N * k + pad * 2), (46, 46, 52, 255))
    d = ImageDraw.Draw(im)
    for i, n in enumerate(names):
        x = pad + i * (N * k + pad)
        im.alpha_composite(chequer(tex[n], k), (x, pad + 12))
        d.text((x, pad - 2), n, fill=(230, 230, 230))
    x = pad
    for v in views:
        im.alpha_composite(v, (x, row2))
        x += v.width + pad
    # the salt: on a light and a dark ground, and at 1x, 2x and 4x beside the flour
    s = made['salt']
    big = s.resize((N * k, N * k), Image.NEAREST)
    for i, ground in enumerate(((139, 139, 139, 255), (40, 40, 44, 255))):
        cell = Image.new('RGBA', (N * k + 16, N * k + 16), ground)
        cell.alpha_composite(big, (8, 8))
        im.alpha_composite(cell, (pad + i * (cell.width + pad), row3))
    x = pad + 2 * (N * k + 16 + pad)
    slot = Image.new('RGBA', (220, N * k + 16), (139, 139, 139, 255))
    flour = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'item', 'flour.png')
    icons = [s] + ([Image.open(flour).convert('RGBA')] if os.path.exists(flour) else [])
    sx = 8
    for scale in (4, 2, 1):
        for icon in icons:
            slot.alpha_composite(icon.resize((N * scale, N * scale), Image.NEAREST), (sx, 8))
            sx += N * scale + 6
    im.alpha_composite(slot, (x, row3))
    im.save(path)


def main(out):
    tb = os.path.join(out, 'textures', 'block')
    ti = os.path.join(out, 'textures', 'item')
    mb = os.path.join(out, 'models', 'block')
    mi = os.path.join(out, 'models', 'item')
    bs = os.path.join(out, 'blockstates')
    for d in (tb, ti, mb, mi, bs):
        os.makedirs(d, exist_ok=True)
    made = {
        'solar_still_side': side(), 'solar_still_end': end(), 'solar_still_inside': inside(),
        'solar_still_end_inside': end_inside(), 'solar_still_top': top(), 'solar_still_glass': glass(),
        'solar_still_bottom': bottom(), 'salt': salt(),
    }
    for name, img in made.items():
        img.save(os.path.join(ti if name == 'salt' else tb, name + '.png'))
    mdl = model()
    for path, data in ((os.path.join(mb, 'solar_still.json'), mdl), (os.path.join(mi, 'solar_still.json'), ITEM),
                       (os.path.join(mi, 'salt.json'), SALT_ITEM), (os.path.join(bs, 'solar_still.json'), BLOCKSTATE)):
        with open(path, 'w', newline='\n') as fh:
            json.dump(data, fh, indent=2)
            fh.write('\n')
    lo, hi = check(mdl, made)
    print('solar still: x %.2f to %.2f, y %.2f to %.2f, z %.2f to %.2f' % (lo[0], hi[0], lo[1], hi[1], lo[2], hi[2]))
    sheet(made, mdl, os.path.join(out, '_solar_still.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
