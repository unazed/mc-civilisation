"""The coining bench: three looks to choose from, each with its textures, model, item model and blockstate.

python tools/textures/coining.py <dir> writes a folder a look (a, b, c), each mirroring assets/concord
(textures/block, models/block, models/item, blockstates) under the same final names, and the sheet
_coining.png (needs numpy), with the smith's anvil beside them. Copy the chosen folder into
src/main/resources/assets/concord.

a: a hooped stump. b: a joined low bench with a shelf. c: a squared timber with a frame that holds the
punch plumb over the die. All face north: the smith stands there, the hammer to his right (west).
Big wooden faces read _side, _end and _top by where they sit. Small parts are drawn a face at a time
and packed into _parts (c's oak frame into _frame).
"""
import json
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the woods, the uv rule, the shades
from blocks import DARKWOOD, LODGE_WOOD, N, WOOD, Tex  # noqa: E402
from ingots import COPPER  # noqa: E402  the billet's copper
from pump import IRON  # noqa: E402  the shared iron
from smithy import ASSETS, DARKIRON, dump, mix, scale  # noqa: E402  the anvil's iron and its json

NAME = 'coining_bench'
HAFT = [LODGE_WOOD[1], LODGE_WOOD[2], LODGE_WOOD[3], mix(LODGE_WOOD[3], (255, 240, 200), 0.35)]  # ash, paler than the bench
STEEL = [IRON[1], IRON[2], IRON[3], IRON[4], scale(IRON[4], 1.25)]  # the dies and the hammer, worn bright
COIN = [COPPER[0], COPPER[4], COPPER[5], COPPER[6]]


# ---- small faces, each w x h, lit from the top left ----

def bar(ramp):
    """A plain part: dark ramp to light, its left edge lit, its right in shade, its top a step up."""
    def paint(face, w, h):
        im = Image.new('RGBA', (w, h))
        for y in range(h):
            for x in range(w):
                k = 2 if face == 'up' else 1
                if x == 0 and w > 1 or y == 0 and h > 1:
                    k += 1
                if x == w - 1 and w > 1 or face == 'up' and y == h - 1 and h > 1:
                    k -= 1
                im.putpixel((x, y), ramp[k] + (255,))
        return im
    return paint


def coins(face, w, h):
    """Coins: a lit rim from above, an edge a row from the side."""
    im = Image.new('RGBA', (w, h))
    for y in range(h):
        for x in range(w):
            if face == 'up':
                c = COIN[3] if x + y == 0 else COIN[1] if x == w - 1 and y == h - 1 else COIN[2]
            else:
                c = COIN[(2 if x < w - 1 else 1) if y % 2 == 0 else 0]
            im.putpixel((x, y), c + (255,))
    return im


def billet(face, w, h):
    return bar([COPPER[1], COPPER[3], COPPER[4], COPPER[5]])(face, w, h)


def loose(face, w, h):
    """Coins heaped loose, seen from above: bright faces and the dark between them."""
    rnd = random.Random(233)
    im = Image.new('RGBA', (w, h))
    for y in range(h):
        for x in range(w):
            im.putpixel((x, y), (COIN[0] if (x + 2 * y) % 5 == 3 else rnd.choice(COIN[1:])) + (255,))
    return im


def pile_top(face, w, h):
    """The lower die: a bright face, the coin lying on it round the punch's foot."""
    if face != 'up':
        return bar(STEEL)(face, w, h)
    im = bar([STEEL[1], STEEL[2], STEEL[3], STEEL[4]])(face, w, h)
    if w >= 4:
        for y in range(h):
            for x in range(w):
                if x in (0, w - 1) and y in (0, h - 1):
                    continue
                im.putpixel((x, y), COIN[3 if x == 0 or y == 0 else 1 if x == w - 1 or y == h - 1 else 2] + (255,))
    return im


# ---- a look: boxes and the textures they read ----

class Look:
    def __init__(self, label):
        self.label, self.elements, self.tex, self.packed = label, [], {}, []

    def view(self, name, box, uvbox=None, skip=(), up='top', down='end', sides=('side', 'end')):
        """A box that reads the big views by where it sits; uvbox where it reads as if it sat elsewhere."""
        lo, hi = uvbox or box
        faces = {}
        for f in ('north', 'south', 'west', 'east', 'up', 'down'):
            if f in skip:
                continue
            tex = up if f == 'up' else down if f == 'down' else sides[0] if f in ('north', 'south') else sides[1]
            faces[f] = {'uv': [float(v) for v in blocks.default_uv(f, lo, hi)], 'texture': '#' + tex}
            if f == 'down' and box[0][1] == 0:
                faces[f]['cullface'] = 'down'
        self.elements.append({'__comment': name, 'from': list(box[0]), 'to': list(box[1]), 'faces': faces})

    def part(self, name, lo, size, paint, turn=None, skip=('down',), sheet='parts'):
        """A small box at lo, each face painted for itself. turn: (axis, angle, origin)."""
        hi = [a + b for a, b in zip(lo, size)]
        w, h, d = (max(1, math.ceil(s)) for s in size)
        e = {'__comment': name, 'from': list(lo), 'to': hi}
        if turn:
            e['rotation'] = {'angle': turn[1], 'axis': turn[0], 'origin': list(turn[2])}
        e['faces'] = {}
        for f in ('north', 'south', 'west', 'east', 'up', 'down'):
            if f in skip:
                continue
            fw, fh = (w, d) if f in ('up', 'down') else (w, h) if f in ('north', 'south') else (d, h)
            e['faces'][f] = {'uv': None, 'texture': '#' + sheet}
            self.packed.append((paint(f, fw, fh), e['faces'][f]))
        self.elements.append(e)

    def pack(self, name):
        """Every face of a small sheet on one 16 x 16 sheet, the biggest first, the same picture only once."""
        sheet = Image.new('RGBA', (N, N), DARKIRON[1] + (255,))
        free = {(x, y) for y in range(N) for x in range(N)}
        seen = {}
        for im, face in sorted((p for p in self.packed if p[1]['texture'] == '#' + name), key=lambda p: (-p[0].height * p[0].width, -p[0].height)):
            key = (im.size, im.tobytes())
            if key not in seen:
                w, h = im.size
                spot = next(((x, y) for y in range(N) for x in range(N)
                             if all((x + i, y + j) in free for j in range(h) for i in range(w))), None)
                assert spot, f'{self.label}: the parts do not fit their sheet'
                x, y = spot
                free -= {(x + i, y + j) for j in range(h) for i in range(w)}
                sheet.paste(im, spot)
                seen[key] = (x, y, x + w, y + h)
            face['uv'] = [float(v) for v in seen[key]]
        self.tex[name] = sheet

    def model(self, particle):
        for name in sorted({face['texture'][1:] for _, face in self.packed}):
            self.pack(name)
        names = {'particle': f'concord:block/{NAME}_{particle}'}
        names.update({k: f'concord:block/{NAME}_{k}' for k in self.tex})
        return {'parent': 'minecraft:block/block', 'textures': names, 'elements': self.elements}


def hammer(look, x, y, z, turn=0, haft=7):
    """Lying down, its head toward the front (north) at x, z, its haft running back."""
    t = ('y', turn, (x + 2, y, z + 1)) if turn else None
    look.part("the hammer's haft", (x + 1.5, y + 0.5, z + 2), (1, 1, haft), bar(HAFT), t, skip=('north', 'down'))
    look.part("the hammer's head", (x, y, z), (4, 2, 2), bar(STEEL), t)


# ---- wood ----

def bark(seed, x0, x1, y0, hoops):
    """Furrowed bark from row y0 down, pale at the saw cut, with iron hoops on the rows given."""
    t = Tex()
    rnd = random.Random(seed)
    furrow = {x for x in range(N) if rnd.random() < 0.3}
    for y in range(N):
        for x in range(N):
            r = rnd.random()
            c = DARKWOOD[2] if r < 0.6 else DARKWOOD[3] if r < 0.85 else DARKWOOD[1]
            if x in furrow and r < 0.85:
                c = DARKWOOD[1]
            if x == x0:
                c = DARKWOOD[4]
            elif x == x1:
                c = DARKWOOD[1]
            if y == y0:
                c = WOOD[3] if r < 0.7 else WOOD[2]
            elif y == N - 1:
                c = scale(c, 0.75)
            if y - 1 in hoops and y not in hoops:
                c = scale(c, 0.65)  # the hoop's shadow
            if y in hoops:
                first = y - 1 not in hoops
                c = IRON[3] if first else IRON[1]
                if x == x0:
                    c = IRON[4] if first else IRON[2]
                elif x == x1:
                    c = IRON[2] if first else IRON[0]
                elif x == (x0 + x1) // 2 and not first:
                    c = IRON[4]  # the rivet
            t.set(x, y, c)
    return t.image()


def rings(seed, edge, bands=2.4):
    """A sawn end: rings round the pith, bark past the edge, a check running out."""
    t = Tex()
    rnd = random.Random(seed)
    for y in range(N):
        for x in range(N):
            a = math.atan2(y - 7.5, x - 7.5)
            r = math.hypot(x - 7.5, y - 7.5) + 0.35 * math.sin(a * 3 + 1)
            ring = r % bands
            c = WOOD[2] if ring < 0.8 else WOOD[4] if ring < bands - 0.7 else WOOD[3]
            if rnd.random() < 0.08:
                c = WOOD[3]
            if max(abs(x - 7.5), abs(y - 7.5)) > edge or r > edge + 1.4:
                c = DARKWOOD[3] if x + y < 15 else DARKWOOD[2]
            t.set(x, y, c)
    return t


def grain(seed, ramp, x0, x1, y0, y1, seams=(), vertical=False):
    """Boards seen along the grain: long streaks, a dark seam, a lit top edge and a shaded foot."""
    t = Tex()
    rnd = random.Random(seed)
    tone = {}
    for y in range(N):
        for x in range(N):
            along, across = (y, x) if vertical else (x, y)
            key = (across, (along + across * 5) // 6)
            k = tone.setdefault(key, rnd.choice((2, 2, 3, 3, 3, 1)))
            if across in seams:
                k = 0
            elif across - 1 in seams or y == y0:
                k = 4
            elif y == y1:
                k = 1
            if x == x1 and k:
                k = max(1, k - 1)
            elif x == x0 and k:
                k = min(4, k + 1)
            t.set(x, y, ramp[k])
    return t


def strap(t, xs, y0, y1, flat=False):
    """An iron strap two wide down a board face, a nail in it."""
    for y in range(y0, y1 + 1):
        t.set(xs, y, IRON[3] if y > y0 or flat else IRON[4])
        t.set(xs + 1, y, IRON[1])
    for y in ((y0 + 1, y1 - 1) if y1 - y0 > 3 else ()):
        t.set(xs, y, IRON[4])


# ---- the three looks ----

def look_a():
    """A stump, eight sided in plan, bound with two hoops."""
    k = Look('A')
    top = 10
    hoops = (8, 9, 13, 14)  # rows: heights 6 to 8 and 1 to 3
    k.tex['side'], k.tex['end'] = bark(201, 2, 13, 6, hoops), bark(202, 2, 13, 6, hoops)
    k.tex['top'] = rings(203, 5.2).image()
    slabs = (('', (2, 3), (14, 13), ()), (', north', (3, 2), (13, 3), ('south',)), (', south', (3, 13), (13, 14), ('north',)))
    for tag, (x1, z1), (x2, z2), skip in slabs:
        k.view('the stump' + tag, ((x1, 0, z1), (x2, top, z2)), skip=skip, down='top')
    p = 0.35  # how far a hoop stands proud
    for name, y1, y2 in (('the foot hoop', 1, 3), ('the head hoop', 6, 8)):
        for tag, (x1, z1), (x2, z2), skip in slabs:
            lo, hi = [x1 - p, y1, z1 - p], [x2 + p, y2, z2 + p]
            if tag == ', north':
                hi[2] = z2 - p
            elif tag == ', south':
                lo[2] = z1 + p
            k.view(name + tag, (lo, hi), ((x1, y1, z1), (x2, y2, z2)), skip=skip + ('up', 'down'))
            e = k.elements[-1]  # its top and bottom edges read a strip of the band
            for f in ('up', 'down'):
                e['faces'][f] = {'uv': [4.0, 8.0, 10.0, 9.0] if f == 'up' else [4.0, 9.0, 7.0, 10.0], 'texture': '#side'}
    k.part("the pile's collar", (7, top, 6), (6, 1, 6), bar(DARKIRON))
    k.part('the pile', (8, top + 1, 7), (4, 2, 4), pile_top)
    k.part('the punch', (9, top + 3, 8), (2, 3, 2), bar(STEEL))
    hammer(k, 2.5, top, 3.5, 0, 7)
    k.part('a coin', (8, top, 3), (2, 0.5, 2), coins)
    k.part('a coin', (10.5, top, 3.5), (2, 0.5, 2), coins, ('y', 22.5, (11.5, top, 4.5)))
    return k, k.model('side')


def look_b():
    """A joined bench, low enough to strike down on: a post under the die takes the blow."""
    k = Look('B')
    top = 10
    side = grain(211, WOOD, 0, 15, 6, 7)
    end = grain(212, WOOD, 2, 13, 6, 7)
    for t, posts in ((side, ((1, 2), (13, 14), (6, 9))), (end, ((3, 4), (11, 12), (6, 9)))):
        for y in range(8, N):  # the legs and the post, in shade under the top
            for a, b in posts:
                for x in range(a, b + 1):
                    c = WOOD[4] if x == a else WOOD[1] if x == b else WOOD[3] if (x * 3 + y) % 5 else WOOD[2]
                    t.set(x, y, scale(c, 0.55 if y == 8 else 0.8 if y == 15 else 0.92))
    strap(side, 1, 6, 7)
    strap(side, 13, 6, 7)
    k.tex['side'], k.tex['end'] = side.image(), end.image()
    t = grain(213, WOOD, 0, 15, 2, 13, seams=(7,))
    strap(t, 1, 2, 13, True)
    strap(t, 13, 2, 13, True)
    k.tex['top'] = t.image()
    k.view('the top', ((0, 8, 2), (16, top, 14)), down='top')
    for x in (1, 13):
        for z in (3, 11):
            k.view('a leg', ((x, 0, z), (x + 2, 8, z + 2)), skip=('up',), down='side')
    k.view("the die's post", ((6, 0, 6), (10, 8, 10)), skip=('up',), down='side')
    k.view('the shelf', ((3, 2, 4), (13, 3, 12)), ((3, 8, 4), (13, 9, 12)), down='top')
    k.part('a leg rail', (1.5, 2, 5), (1, 1, 6), bar(DARKWOOD[1:]), skip=('north', 'south'))
    k.part('a leg rail', (13.5, 2, 5), (1, 1, 6), bar(DARKWOOD[1:]), skip=('north', 'south'))
    for x, y in ((3.5, 3), (11, 3)):
        k.part('a copper billet', (x, y, 5), (2, 1, 6), billet)
    k.part("the pile's collar", (5, top, 5), (6, 1, 6), bar(DARKIRON))
    k.part('the pile', (6, top + 1, 6), (4, 2, 4), pile_top)
    k.part('the punch', (7, top + 3, 7), (2, 3, 2), bar(STEEL))
    tray = bar(DARKWOOD[1:])
    for z in (7, 11):
        k.part('the tray', (11, top, z), (5, 2, 1), tray)
    for x in (11, 15):
        k.part('the tray', (x, top, 8), (1, 2, 3), tray, skip=('north', 'south', 'down'))
    k.part('the coins in the tray', (12, top, 8), (3, 1.25, 3), loose, skip=('north', 'south', 'west', 'east', 'down'))
    k.part('a coin', (12, top, 3.5), (2, 0.5, 2), coins)
    hammer(k, 0.5, top, 3, 0, 8)
    return k, k.model('top')


def look_c():
    """A squared timber on its side with a frame over it: the crosspiece holds the punch plumb."""
    k = Look('C')
    top = 7
    side = grain(221, WOOD, 0, 15, 9, 15)
    strap(side, 2, 9, 15)
    strap(side, 12, 9, 15)
    k.tex['side'] = side.image()
    end = rings(222, 9, 2.6)  # the end grain of a squared log, its pith off centre
    face = Tex()
    for y in range(N):
        for x in range(N):
            c = end.px[min(15, max(0, y - 4))][x]
            if x == 3 or y == 9:
                c = WOOD[4]
            elif x == 12 or y == 15:
                c = WOOD[1]
            face.set(x, y, c)
    k.tex['end'] = face.image()
    t = grain(223, WOOD, 0, 15, 3, 12)
    strap(t, 2, 3, 12, True)
    strap(t, 12, 3, 12, True)
    k.tex['top'] = t.image()
    k.view('the timber', ((0, 0, 3), (16, top, 13)), down='top')
    oak = bar(DARKWOOD[1:])
    for x in (2, 12):
        k.part('an upright', (x, top, 8), (2, 7, 2), oak, sheet='frame')
    k.part('the crosspiece', (1, 12, 7.5), (14, 2, 3), oak, skip=(), sheet='frame')
    k.part("the punch's guide", (6, 11.5, 7), (4, 3, 4), bar(DARKIRON), skip=())
    k.part("the pile's collar", (5, top, 6), (6, 1, 6), bar(DARKIRON))
    k.part('the pile', (6, top + 1, 7), (4, 1, 4), pile_top)
    k.part('the punch', (7, top + 2, 8), (2, 7, 2), bar(STEEL))
    k.part('a stack of coins', (11.5, top, 4), (2, 3, 2), coins)
    k.part('a stack of coins', (9.25, top, 3.5), (2, 1, 2), coins)
    # the hammer lies across the front: the uprights are in the way of its haft the other way
    k.part("the hammer's haft", (2.5, top + 0.5, 4), (6, 1, 1), bar(HAFT), skip=('west', 'down'))
    k.part("the hammer's head", (0.5, top, 3), (2, 2, 3), bar(STEEL))
    return k, k.model('side')


# ---- the sheet: a tracer that knows turned elements and several blocks at once ----

def turned(p, rot, back=False):
    """Points turned about a rotation's origin, as the game turns an element."""
    import numpy as np
    if not rot:
        return p
    a = math.radians(-rot['angle'] if back else rot['angle'])
    i = 'xyz'.index(rot['axis'])
    j, m = (i + 1) % 3, (i + 2) % 3
    q = np.array(p, float) - rot['origin']
    out = q.copy()
    out[..., j] = q[..., j] * math.cos(a) - q[..., m] * math.sin(a)
    out[..., m] = q[..., j] * math.sin(a) + q[..., m] * math.cos(a)
    return out + rot['origin']


FACES = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}


def corners(e):
    import numpy as np
    pts = np.array([(x, y, z) for x in (e['from'][0], e['to'][0]) for y in (e['from'][1], e['to'][1])
                    for z in (e['from'][2], e['to'][2])], float)
    return turned(pts, e.get('rotation'))


def trace(scene, view, k, up=(0, 1, 0)):
    """scene: a list of (model, textures, how far it stands off in x and z)."""
    import numpy as np
    norm = lambda v: np.array(v, float) / np.linalg.norm(v)  # noqa: E731
    f = -norm(view)
    r = norm(np.cross(f, up))
    u = np.cross(r, f)
    pts = np.concatenate([corners(e) + (dx, 0, dz) for m, _, (dx, dz) in scene for e in m['elements']])
    xs, ys = pts @ r, pts @ u
    W, H = int((xs.max() - xs.min()) * k) + 2, int((ys.max() - ys.min()) * k) + 2
    SX, SY = np.meshgrid(xs.min() + (np.arange(W) + 0.5) / k, ys.max() - (np.arange(H) + 0.5) / k)
    base = SX[..., None] * r + SY[..., None] * u - 200 * f
    best = np.full((H, W), np.inf)
    out = np.zeros((H, W, 4), np.uint8)
    for m, tex, (dx, dz) in scene:
        for e in m['elements']:
            rot = e.get('rotation')
            o = turned(base - (dx, 0, dz), rot, True)
            g = f if not rot else turned(f, {**rot, 'origin': (0, 0, 0)}, True)
            lo, hi = np.array(e['from'], float), np.array(e['to'], float)
            for name, face in e['faces'].items():
                axis, far = FACES[name]
                if (g[axis] if far else -g[axis]) >= -1e-9:
                    continue
                t = ((hi if far else lo)[axis] - o[..., axis]) / g[axis]
                p = o + t[..., None] * g
                a, b = [i for i in range(3) if i != axis]
                hit = (p[..., a] >= lo[a]) & (p[..., a] <= hi[a]) & (p[..., b] >= lo[b]) & (p[..., b] <= hi[b]) & (t < best)
                if not hit.any():
                    continue
                q = (p - lo) / np.maximum(hi - lo, 1e-9)
                x, y, z = q[..., 0], q[..., 1], q[..., 2]
                s, w = {'down': (x, 1 - z), 'up': (x, z), 'north': (1 - x, 1 - y), 'south': (x, 1 - y),
                        'west': (z, 1 - y), 'east': (1 - z, 1 - y)}[name]
                u1, v1, u2, v2 = face['uv']
                img = np.array(tex[face['texture'][1:]].convert('RGBA'))
                tu = np.clip(np.floor(u1 + s * (u2 - u1)), math.floor(min(u1, u2)), math.ceil(max(u1, u2)) - 1).astype(int)
                tv = np.clip(np.floor(v1 + w * (v2 - v1)), math.floor(min(v1, v2)), math.ceil(max(v1, v2)) - 1).astype(int)
                tu, tv = np.where(hit, tu, 0), np.where(hit, tv, 0)
                col = img[tv, tu].astype(float)
                col[..., :3] *= blocks.SHADE[name]
                out[hit] = col[hit].astype(np.uint8)
                best[hit] = t[hit]
    return Image.fromarray(out, 'RGBA')


FRONT_LEFT, BACK_RIGHT = (0.8, 0.95, -1), (-0.8, 0.8, 1)


def anvil():
    with open(os.path.join(ASSETS, 'models', 'block', 'smiths_anvil.json')) as fh:
        m = json.load(fh)
    return m, {k: Image.open(os.path.join(ASSETS, 'textures', 'block', v.split('/')[1] + '.png')).convert('RGBA')
               for k, v in m['textures'].items()}


def sheet(path, looks):
    from PIL import ImageFont
    big, small = ImageFont.load_default(size=34), ImageFont.load_default(size=15)
    bg, pad = (92, 98, 106, 255), 18
    am, at = anvil()
    rows = [(k.label, note, m, k.tex) for k, m, note in looks] + [('', "the smith's anvil, to compare", am, at)]
    floor = Tex()
    rnd = random.Random(240)
    for y in range(N):
        for x in range(N):
            floor.set(x, y, scale((118, 118, 118), rnd.choice((0.94, 1, 1, 1.05))))
    ground = ({'elements': [{'from': [-2, -1, -2], 'to': [18, 0, 18], 'faces': {
        f: {'uv': [0, 0, 16, 16], 'texture': '#floor'} for f in FACES}}]}, {'floor': floor.image()})
    # side by side as in a workshop, seen from the front: the first stands furthest east, so on the left
    scene = []
    for i, (_, _, m, t) in enumerate([rows[3]] + rows[:3]):
        scene += [(ground[0], ground[1], (-20 * i, 0)), (m, t, (-20 * i, 0))]
    line = trace(scene, (0.35, 0.75, -1), 13)
    drawn = []
    for label, note, m, t in rows:
        k = 17 if label else 11
        drawn.append((label, note, [trace([(m, t, (0, 0))], FRONT_LEFT, k), trace([(m, t, (0, 0))], BACK_RIGHT, k * 0.7),
                                    trace([(m, t, (0, 0))], (0, 1, 0), k, up=(0, 0, 1)),
                                    trace([(m, t, (0, 0))], FRONT_LEFT, 2)], t))
    cols = [max(d[2][i].width for d in drawn) for i in range(4)]
    tile = 5
    width = max(sum(cols) + pad * 6 + 2 * (N * tile + 8), line.width + 2 * pad) + 60
    height = pad + line.height + 30 + sum(max(v.height for v in d[2]) + 30 + pad for d in drawn) + pad
    im = Image.new('RGBA', (width, height), bg)
    d = ImageDraw.Draw(im)
    d.text((pad, pad), "Together, from the front: the smith's anvil, A, B, C", fill='white', font=small)
    im.alpha_composite(line, (pad, pad + 24))
    y = pad + line.height + 40
    for label, note, views, t in drawn:
        d.text((pad, y - 6), label, fill='white', font=big)
        d.text((pad + 44, y + 6), note + ('   |   front left, back right, straight down (front at the foot), small, textures'
                                         if label else ''), fill='white', font=small)
        y += 30
        h = max(v.height for v in views)
        x = 60
        for v, c in zip(views, cols):
            im.alpha_composite(v, (x, y + (h - v.height) // 2))
            x += c + pad
        if label:
            for i, tx in enumerate(t.values()):
                im.paste(tx.resize((N * tile,) * 2, Image.NEAREST), (x + i % 2 * (N * tile + 8), y + i // 2 * (N * tile + 8)))
        y += h + pad
    im.convert('RGB').save(path)


# ---- writing ----

def check(look, model):
    """What can be asserted without the game. Hands back the model's bounds."""
    pts = [p for e in model['elements'] for p in corners(e)]
    lo, hi = [min(p[i] for p in pts) for i in range(3)], [max(p[i] for p in pts) for i in range(3)]
    assert min(lo) >= 0 and max(hi) <= 16, f'{look.label} leaves its block: {lo} {hi}'
    for e in model['elements']:
        for f in e['faces'].values():
            assert f['texture'][1:] in look.tex and all(0 <= v <= 16 for v in f['uv']), e['__comment']
    for name, img in look.tex.items():
        assert img.size == (N, N)
        for r, g, b, a in img.getdata():
            assert a == 255, f'{name} has a hole, so the model would want cutout'
            assert not (g > r + 12 and g > b + 12), f'{name} has green, the inlet colour'
    return [round(float(v), 2) for v in lo], [round(float(v), 2) for v in hi]


def main(out):
    looks = []
    for make, note in ((look_a, 'the hooped stump'), (look_b, 'the joined bench'), (look_c, 'the guide frame')):
        look, model = make()
        print(look.label, note, len(model['elements']), 'elements, bounds', *check(look, model))
        looks.append((look, model, note))
        root = os.path.join(out, look.label.lower())
        files = {
            f'models/block/{NAME}.json': model,
            f'models/item/{NAME}.json': {'parent': f'concord:block/{NAME}'},
            f'blockstates/{NAME}.json': {'variants': {
                f'facing={f}': {'model': f'concord:block/{NAME}', **({'y': y} if y else {})}
                for f, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270))}},
        }
        for folder in ('textures/block', 'models/block', 'models/item', 'blockstates'):
            os.makedirs(os.path.join(root, *folder.split('/')), exist_ok=True)
        for rel, obj in files.items():
            with open(os.path.join(root, *rel.split('/')), 'w', newline='\n') as fh:
                fh.write(dump(obj))
        for name, img in look.tex.items():
            img.save(os.path.join(root, 'textures', 'block', f'{NAME}_{name}.png'))
    sheet(os.path.join(out, '_coining.png'), looks)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
