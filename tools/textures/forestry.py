"""Forestry: the Forester's Lodge controller and the coppice stool, with their models and blockstates.

python tools/textures/forestry.py <dir>   writes
  forester_lodge_side.png, _top.png, _bottom.png          (textures/block; drawn by blocks.py's controller())
  coppice_stool/<species>_top.png                         (textures/block/coppice_stool: the old cut top)
  coppice_stool/<species>_leaves.png                      (textures/block/coppice_stool: shoots and leaf tufts)
  coppice_stool.png                                       (textures/item: the icon)
  models/block/forester_lodge.json, models/item/forester_lodge.json, blockstates/forester_lodge.json
  models/block/coppice_stool/<species>_<age>.json, models/item/coppice_stool.json, blockstates/coppice_stool.json
  _forestry.png                                           (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place. It prints each age's bounds.

The lodge is a controller like the rest (blocks.py has its axe emblem and its materials): a log wall
with the crossing logs' ends at the edges on the sides, a stump's rings with bark round them on the top.

The stool is a low stump of the species' vanilla log (a 10 x 10 body 5 px tall, four roots 2 px tall
splayed out), regrowing poles from round its rim. Age 0 is fresh cut (vanilla's log top, its middle);
ages 1 to 3 have a weathered top of their own. Age 1 is a ring of shoots, age 2 poles half height, age 3
seven poles 6 to 9 px above the stump with leaf tufts at their tops, up to the block's top. Poles are 1 x 1 boxes reading a column of the
vanilla log; tufts are crossed planes (as a sapling's) reading regions of the species' leaves atlas.
Oak, birch and acacia leaves are drawn grey and tinted by tintindex 0, as vanilla's are; cherry's are
drawn pink and carry no tintindex. The sheet tints them with plains, birch and savanna colours.
"""
import glob
import io
import json
import math
import os
import random
import re
import sys
import zipfile

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the controller signature
from blocks import N, R, hexc  # noqa: E402

SPECIES = ('oak', 'birch', 'acacia', 'cherry')
AGES = range(4)
TINTED = {'oak', 'birch', 'acacia'}
# What the sheet tints with (the game asks the colour handler): plains foliage, birch's fixed colour, savanna.
PREVIEW_TINT = {'oak': hexc('#77ab2f'), 'birch': hexc('#80a755'), 'acacia': hexc('#aea42a')}


# ---- the cut top, weathered (ages 1 to 3) ----

# The cut wood's colour, and the bark seen in section round the edge, per species.
CUT = {'oak': hexc('#b8945a'), 'birch': hexc('#d4c08a'), 'acacia': hexc('#b8673c'), 'cherry': hexc('#d8a49a')}
LIP = {'oak': R('#3a2c18', '#5a4630'), 'birch': R('#4a4840', '#d4d2c6'),
       'acacia': R('#4a463e', '#6a645a'), 'cherry': R('#2a1620', '#4a2c38')}
GREY = hexc('#6e6b64')


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def scale(c, k):
    return tuple(max(0, min(255, round(v * k))) for v in c)


def weathered(species):
    """Four tones of the cut wood gone grey: darkest (rot, cracks) to lightest."""
    base = mix(CUT[species], GREY, 0.5)
    return [scale(base, 0.45), scale(base, 0.75), base, scale(base, 1.12)]


def old_top(species, seed):
    """16 x 16, the body's top reading [3, 3, 13, 13]: the wood gone grey, its rings standing out as the
    softer wood weathers away, a dark heart where the middle has begun to rot, a check running out,
    and the bark round the edge. Lit from the top left."""
    rnd = random.Random(seed)
    w = weathered(species)
    lip = LIP[species]
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            dx, dy = x + 0.5 - 8, y + 0.5 - 8
            r = math.hypot(dx, dy) + 0.25 * math.sin(math.atan2(dy, dx) * 2 + 0.5)
            ring = r % 2
            c = w[1] if ring < 0.7 else w[3] if ring < 1.2 and dx + dy < 0 else w[2]
            if rnd.random() < 0.1:
                c = w[rnd.choice((1, 2))]
            if r < 1.3:
                c = w[0]
            if 3 <= x <= 12 and 3 <= y <= 12 and (x in (3, 12) or y in (3, 12)):  # the bark, lit top and left
                c = lip[1] if (x == 3 or y == 3) and not (x == 12 or y == 12) else lip[0]
            im.putpixel((x, y), c + (255,))
    for x, y in ((9, 9), (10, 9), (11, 10), (11, 11)):
        im.putpixel((x, y), w[0] + (255,))
    return im


# ---- leaves: one atlas per species ----

# Regions of the atlas: name -> (u, v, width, height). Each is drawn from a pixel map below.
REGIONS = {
    'tuft_a': (0, 0, 6, 5),   # a pole's top
    'tuft_b': (6, 0, 6, 5),
    'tuft_c': (12, 0, 4, 4),  # a smaller top, for half grown poles
    'shoot_a': (0, 6, 4, 5),  # age 1: a shoot from the stump
    'shoot_b': (4, 6, 4, 5),
    'shoot_c': (8, 6, 3, 4),
    'sprig': (12, 6, 4, 3),   # a few leaves partway up a pole
}

# Pixel maps: '.' clear, '1' to '4' dark to light, 'g' a green bud (cherry only; others read it as 2).
LEAF_MAPS = {
    'oak': {
        'tuft_a': ['.34.3.', '344432', '234431', '.3221.', '..1...'],
        'tuft_b': ['..43..', '.3443.', '344321', '13321.', '.1.1..'],
        'tuft_c': ['.43.', '3442', '2321', '.1..'],
        'shoot_a': ['.4..', '342.', '.232', '.21.', '.1..'],
        'shoot_b': ['..4.', '.43.', '231.', '.2..', '.1..'],
        'shoot_c': ['.4.', '43.', '.2.', '.1.'],
        'sprig': ['34..', '2431', '.12.'],
    },
    'birch': {  # small leaves, more gaps
        'tuft_a': ['..4...', '.34.4.', '3.4321', '.32.1.', '..1...'],
        'tuft_b': ['.4..3.', '343.42', '.23.3.', '.1.21.', '......'],
        'tuft_c': ['.4..', '3.42', '.32.', '..1.'],
        'shoot_a': ['.4..', '3.4.', '.32.', '.2..', '.1..'],
        'shoot_b': ['..4.', '.3.3', '.2..', '.21.', '..1.'],
        'shoot_c': ['4.3', '.2.', '.2.', '.1.'],
        'sprig': ['4.3.', '.32.', '..1.'],
    },
    'acacia': {  # flat sprays, wide and thin
        'tuft_a': ['......', '344443', '.2..2.', '344432', '.1221.'],
        'tuft_b': ['.3443.', '224421', '......', '.3443.', '..21..'],
        'tuft_c': ['3443', '.22.', '344.', '.21.'],
        'shoot_a': ['....', '344.', '.2..', '.3.4', '.21.'],
        'shoot_b': ['....', '.443', '..2.', '432.', '.1..'],
        'shoot_c': ['443', '.2.', '.2.', '.1.'],
        'sprig': ['3443', '.21.', '....'],
    },
    'cherry': {  # blossom pink, a little green between
        'tuft_a': ['.34.4.', '34g432', '24432g', '.g321.', '..1...'],
        'tuft_b': ['..43..', '.3g43.', '344321', 'g332g.', '.1.1..'],
        'tuft_c': ['.43.', '3g42', '2321', '.g..'],
        'shoot_a': ['.4..', '3g2.', '.23g', '.g1.', '.g..'],
        'shoot_b': ['..4.', '.43.', 'g31.', '.g..', '.g..'],
        'shoot_c': ['.4.', '43.', '.g.', '.g.'],
        'sprig': ['34..', 'g431', '.12.'],
    },
}

# Grey like vanilla's leaves (tinted by multiplying); cherry's own pinks and bud green.
LEAF_GREY = [(86, 86, 86), (118, 118, 118), (150, 150, 150), (186, 186, 186)]
CHERRY_PINK = R('#9a4a68', '#cc7494', '#e9a0bc', '#f8cadc')
CHERRY_GREEN = hexc('#6e8c2e')


def leaves(species):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    ramp = CHERRY_PINK if species == 'cherry' else LEAF_GREY
    for name, (u, v, w, h) in REGIONS.items():
        rows = LEAF_MAPS[species][name]
        assert len(rows) == h and all(len(r) == w for r in rows), (species, name)
        for y, row in enumerate(rows):
            for x, ch in enumerate(row):
                if ch == '.':
                    continue
                c = CHERRY_GREEN if ch == 'g' and species == 'cherry' else ramp[1 if ch == 'g' else int(ch) - 1]
                im.putpixel((u + x, v + y), c + (255,))
    return im


# ---- the icon ----

ICON_BARK = R('#3a2c18', '#5a4428', '#76603e')
ICON_CUT = R('#8a6a3e', '#b8945a', '#d0b078')
ICON_POLE = R('#4a3a24', '#6e5634')
ICON_LEAF = R('#2a5a14', '#3e7a1e', '#5a9a2c', '#7cb83e')


def icon():
    """A stump with a clump of poles in leaf, as a flat item (coloured, so it needs no tint)."""
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))

    def put(x, y, c):
        if 0 <= x < N and 0 <= y < N:
            im.putpixel((x, y), c + (255,))
    # poles: (x, top row), standing on the cut top at row 10
    poles = [(3, 5), (5, 2), (8, 1), (10, 3), (12, 6)]
    for x, top in poles:
        for y in range(top, 11):
            put(x, y, ICON_POLE[0] if (y + x) % 4 == 0 else ICON_POLE[1])
    # a small tuft round each top, lit top left
    for x, top in poles:
        for dy, row in enumerate(('.4.', '432', '.21')):
            for dx, ch in enumerate(row):
                if ch != '.':
                    put(x - 1 + dx, top - 1 + dy, ICON_LEAF[int(ch) - 1])
    for x, y, c in ((4, 7, 2), (9, 6, 2), (11, 8, 1), (6, 8, 1)):  # a leaf or two lower down
        put(x, y, ICON_LEAF[c])
    # the stump: the cut top seen a little from above, bark below, roots splayed at the foot
    for x in range(4, 12):
        put(x, 10, ICON_CUT[2] if x < 8 else ICON_CUT[1])
    put(3, 10, ICON_BARK[2]); put(12, 10, ICON_BARK[1])
    for x in range(3, 13):
        put(x, 11, ICON_BARK[2] if x in (3, 4) else ICON_CUT[0] if x in (5, 11) else ICON_CUT[1])
    put(3, 11, ICON_BARK[2]); put(12, 11, ICON_BARK[0])
    for y in range(12, 15):
        for x in range(3, 13):
            c = ICON_BARK[2] if x < 6 else ICON_BARK[1] if x < 11 else ICON_BARK[0]
            if (x * 3 + y) % 5 == 0:
                c = ICON_BARK[0]
            put(x, y, c)
    for x in range(2, 14):
        put(x, 15, ICON_BARK[1] if x in (2, 3, 6, 7, 12, 13) else ICON_BARK[0])
    for x in (2, 13):
        put(x, 14, ICON_BARK[1])
    return im


# ---- models ----

def default_uv(face, lo, hi):
    x1, y1, z1 = lo
    x2, y2, z2 = hi
    return {
        'down': [x1, 16 - z2, x2, 16 - z1], 'up': [x1, z1, x2, z2],
        'north': [16 - x2, 16 - y2, 16 - x1, 16 - y1], 'south': [x1, 16 - y2, x2, 16 - y1],
        'west': [z1, 16 - y2, z2, 16 - y1], 'east': [16 - z2, 16 - y2, 16 - z1, 16 - y1],
    }[face]


def box(lo, hi, tex, faces=('north', 'south', 'east', 'west', 'up', 'down'), over=None):
    over = over or {}
    out = {}
    for f in faces:
        fc = {'uv': default_uv(f, lo, hi), 'texture': over.get(f, tex)}
        if f == 'down' and lo[1] == 0:
            fc['cullface'] = 'down'
        out[f] = fc
    return {'from': list(lo), 'to': list(hi), 'faces': out}


def tuft(cx, cz, y0, region, tinted, angle=45):
    """Two crossed planes centred on (cx, cz), standing from y0, reading a region of the leaves atlas."""
    u, v, w, h = REGIONS[region]
    uv = [u, v, u + w, v + h]
    face = {'uv': uv, 'texture': '#leaves'}
    if tinted:
        face['tintindex'] = 0
    rot = {'origin': [cx, y0, cz], 'axis': 'y', 'angle': angle}
    return [
        {'from': [cx - w / 2, y0, cz], 'to': [cx + w / 2, y0 + h, cz], 'rotation': rot, 'shade': False,
         'faces': {'north': dict(face), 'south': dict(face)}},
        {'from': [cx, y0, cz - w / 2], 'to': [cx, y0 + h, cz + w / 2], 'rotation': rot, 'shade': False,
         'faces': {'west': dict(face), 'east': dict(face)}},
    ]


BODY = ((3, 0, 3), (13, 5, 13))
ROOTS = [((2, 0, 5), (3, 1, 9)), ((13, 0, 7), (14, 1, 11)), ((7, 0, 2), (10, 1, 3)), ((5, 0, 13), (9, 1, 14))]
TOP = 5
# Poles round the rim: (x, z) of the 1 x 1 box's corner, and its height above the stump at ages 2 and 3.
POLES = [((4, 4), 4, 8), ((8, 3), 5, 9), ((11, 5), 3, 8), ((11, 9), 4, 7), ((8, 11), 5, 9),
         ((4, 10), 3, 8), ((3, 7), 0, 6)]
SHOOTS = [((4.5, 4.5), 'shoot_a'), ((8.5, 3.5), 'shoot_b'), ((11.5, 6.5), 'shoot_c'),
          ((10.5, 10.5), 'shoot_a'), ((6.5, 11.5), 'shoot_b'), ((3.5, 8.5), 'shoot_c')]


def stool_model(species, age):
    tinted = species in TINTED
    els = [box(*BODY, '#bark', over={'up': '#cut', 'down': '#cut'})]
    els[0]['faces']['up']['uv'] = [3, 3, 13, 13]
    els[0]['faces']['down']['uv'] = [3, 3, 13, 13]
    for lo, hi in ROOTS:
        els.append(box(lo, hi, '#bark'))
    if age == 1:
        for (cx, cz), region in SHOOTS:
            els += tuft(cx, cz, TOP, region, tinted)
    elif age >= 2:
        for i, ((x, z), h2, h3) in enumerate(POLES):
            h = h2 if age == 2 else h3
            if h == 0:
                continue
            top = TOP + h
            els.append(box((x, TOP, z), (x + 1, top, z + 1), '#bark', faces=('north', 'south', 'east', 'west', 'up')))
            cx, cz = x + 0.5, z + 0.5
            if age == 2:
                els += tuft(cx, cz, top - 2, 'tuft_c', tinted)
            else:
                els += tuft(cx, cz, top - 3, 'tuft_a' if i % 2 == 0 else 'tuft_b', tinted)
                if i in (1, 4):
                    els += tuft(cx, cz, top - 7, 'sprig', tinted, angle=-45 if i == 1 else 45)
    cut = f'minecraft:block/{species}_log_top' if age == 0 else f'concord:block/coppice_stool/{species}_top'
    return {
        'ambientocclusion': False,
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': f'minecraft:block/{species}_log',
            'bark': f'minecraft:block/{species}_log',
            'cut': cut,
            'leaves': f'concord:block/coppice_stool/{species}_leaves',
        },
        'elements': els,
    }


def bounds(model):
    """The model's box in px, turned planes included."""
    lo, hi = [16.0] * 3, [0.0] * 3
    for e in model['elements']:
        pts = [(x, y, z) for x in (e['from'][0], e['to'][0]) for y in (e['from'][1], e['to'][1])
               for z in (e['from'][2], e['to'][2])]
        rot = e.get('rotation')
        if rot:
            a = math.radians(rot['angle'])
            ox, _, oz = rot['origin']
            pts = [(ox + (x - ox) * math.cos(a) + (z - oz) * math.sin(a), y,
                    oz - (x - ox) * math.sin(a) + (z - oz) * math.cos(a)) for x, y, z in pts]
        for p in pts:
            for i in range(3):
                lo[i], hi[i] = min(lo[i], p[i]), max(hi[i], p[i])
    return [math.floor(v * 2) / 2 for v in lo], [math.ceil(v * 2) / 2 for v in hi]


def blockstate_stool():
    return {'variants': {f'age={a},species={s}': {'model': f'concord:block/coppice_stool/{s}_{a}'}
                         for s in SPECIES for a in AGES}}


def num(v):
    return int(v) if float(v).is_integer() else v


def dump(obj):
    def clean(o):
        if isinstance(o, dict):
            return {k: clean(v) for k, v in o.items()}
        if isinstance(o, list):
            return [clean(v) for v in o]
        if isinstance(o, float):
            return num(o)
        return o
    text = json.dumps(clean(obj), indent=2)
    # lists of numbers on one line, as the hand written models have them
    return re.sub(r'\[\s*([-0-9.,\s]+?)\s*\]', lambda m: '[' + ', '.join(v.strip() for v in m.group(1).split(',')) + ']', text) + '\n'


def check(models, made):
    """Every uv inside its texture, tints only on leaves and never on cherry, every state has a model."""
    bs = blockstate_stool()['variants']
    assert len(bs) == 16
    for key, m in models.items():
        species = key.split('_')[0]
        for e in m['elements']:
            for f, face in e['faces'].items():
                u1, v1, u2, v2 = face['uv']
                assert 0 <= min(u1, u2) and max(u1, u2) <= 16 and 0 <= min(v1, v2) and max(v1, v2) <= 16, (key, face)
                if 'tintindex' in face:
                    assert face['texture'] == '#leaves' and species != 'cherry', key
                elif face['texture'] == '#leaves':
                    assert species == 'cherry', key
                if face['texture'] == '#leaves':
                    img = made[f'{species}_leaves']
                    assert any(img.getpixel((x, y))[3] for x in range(int(u1), int(u2)) for y in range(int(v1), int(v2))), key
    for v in bs.values():
        assert v['model'].split('/')[-1] in models


# ---- the preview ----

def vanilla():
    jars = glob.glob(os.path.join(HERE, '..', '..', 'build', 'moddev', 'artifacts', '*minecraft-resources*.jar'))
    return zipfile.ZipFile(jars[0]) if jars else None


STAND = {'oak': (0x6e, 0x55, 0x33), 'birch': (0xd8, 0xd6, 0xc8), 'acacia': (0x68, 0x62, 0x58), 'cherry': (0x3a, 0x22, 0x2e)}


def textures(made):
    jar = vanilla()
    cache = {}

    def get(ref):
        if ref not in cache:
            ns, path = ref.split(':')
            name = path.split('/')[-1]
            if ns == 'concord':
                img = made[name]
            elif jar:
                img = Image.open(io.BytesIO(jar.read(f'assets/minecraft/textures/{path}.png'))).convert('RGBA').crop((0, 0, 16, 16))
            else:
                key = next(k for k in SPECIES if k in name)
                img = Image.new('RGBA', (N, N), STAND[key] + (255,))
            cache[ref] = img
        return cache[ref]
    return get


def trace(scene, view=(1, 1.0, -1.25), k=8, up=(0, 1, 0)):
    """scene: [(model, texture getter, offset in px, tint)]. Orthographic, cutout (clear texels let the
    ray through), shaded by face as the game does unless the element says shade false, tint multiplied."""
    import numpy as np

    def norm(v):
        v = np.array(v, dtype=float)
        return v / np.linalg.norm(v)

    f = -norm(view)
    r = norm(np.cross(f, up))
    u = np.cross(r, f)
    pts = []
    for model, _, off, _ in scene:
        for x in (0, 16):
            for y in (0, 16):
                for z in (0, 16):
                    pts.append(np.array((x, y, z), float) + np.array(off))
    pts = np.array(pts)
    mid = (pts.min(0) + pts.max(0)) / 2
    xs, ys = (pts - mid) @ r, (pts - mid) @ u
    W, H = int((xs.max() - xs.min()) * k) + 2, int((ys.max() - ys.min()) * k) + 2
    SX, SY = np.meshgrid(xs.min() + (np.arange(W) + 0.5) / k, ys.max() - (np.arange(H) + 0.5) / k)
    origin = mid + SX[..., None] * r + SY[..., None] * u - 200 * f
    best = np.full((H, W), np.inf)
    out = np.zeros((H, W, 4), dtype=np.uint8)
    faces = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}
    for model, tex, off, tint in scene:
        O = origin - np.array(off)
        refs = model['textures']
        for e in model['elements']:
            Oe, De = O, f
            rot = e.get('rotation')
            if rot:
                a = math.radians(rot['angle'])
                c, s = math.cos(a), math.sin(a)
                Rm = np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])
                o = np.array(rot['origin'], float)
                sinv = np.array([c, 1, c]) if rot.get('rescale') else np.ones(3)
                Oe, De = ((O - o) * sinv) @ Rm + o, (f * sinv) @ Rm
            lo, hi = np.array(e['from'], float), np.array(e['to'], float)
            for name, face in e['faces'].items():
                axis, side = faces[name]
                if (De[axis] * (1 if side else -1)) >= 0:
                    continue
                plane = (hi if side else lo)[axis]
                t = (plane - Oe[..., axis]) / De[axis]
                p = Oe + t[..., None] * De
                a_, b_ = [i for i in range(3) if i != axis]
                hit = (p[..., a_] >= lo[a_]) & (p[..., a_] <= hi[a_]) & (p[..., b_] >= lo[b_]) & (p[..., b_] <= hi[b_]) & (t < best)
                if not hit.any():
                    continue
                x, y, z = p[..., 0], p[..., 1], p[..., 2]
                x1, y1, z1 = lo
                x2, y2, z2 = hi
                with np.errstate(divide='ignore', invalid='ignore'):
                    sw = {
                        'down': ((x - x1) / (x2 - x1), (z2 - z) / (z2 - z1)),
                        'up': ((x - x1) / (x2 - x1), (z - z1) / (z2 - z1)),
                        'north': ((x2 - x) / (x2 - x1), (y2 - y) / (y2 - y1)),
                        'south': ((x - x1) / (x2 - x1), (y2 - y) / (y2 - y1)),
                        'west': ((z - z1) / (z2 - z1), (y2 - y) / (y2 - y1)),
                        'east': ((z2 - z) / (z2 - z1), (y2 - y) / (y2 - y1)),
                    }[name]
                s_, w_ = np.nan_to_num(sw[0]), np.nan_to_num(sw[1])
                u1, v1, u2, v2 = face.get('uv', default_uv(name, lo, hi))
                tu, tv = u1 + s_ * (u2 - u1), v1 + w_ * (v2 - v1)
                ref = face['texture'].lstrip('#')
                while refs.get(ref, '').startswith('#'):
                    ref = refs[ref].lstrip('#')
                img = np.array(tex(refs[ref]))
                iu = np.clip(np.floor(tu - 1e-6 * np.sign(u2 - u1)).astype(int), math.floor(min(u1, u2)), math.ceil(max(u1, u2)) - 1)
                iv = np.clip(np.floor(tv).astype(int), math.floor(min(v1, v2)), math.ceil(max(v1, v2)) - 1)
                col = img[iv, iu].astype(float)
                hit &= col[..., 3] > 0
                if 'tintindex' in face and tint:
                    col[..., :3] *= np.array(tint) / 255
                if e.get('shade', True):
                    col[..., :3] *= blocks.SHADE[name]
                col[..., 3] = 255
                out[hit] = col[hit].astype(np.uint8)
                best[hit] = t[hit]
    return Image.fromarray(out, 'RGBA')


def cube_model(side, top, bottom=None):
    faces = {s: {'uv': [0, 0, 16, 16], 'texture': '#side'} for s in ('north', 'south', 'east', 'west')}
    faces['up'] = {'uv': [0, 0, 16, 16], 'texture': '#top'}
    faces['down'] = {'uv': [0, 0, 16, 16], 'texture': '#bottom'}
    return {'textures': {'side': side, 'top': top, 'bottom': bottom or top},
            'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': faces}]}


def sapling_model(species):
    with_tex = json.loads(json.dumps(CROSS))
    with_tex['textures'] = {'cross': f'minecraft:block/{species}_sapling'}
    return with_tex


CROSS = {'elements': [
    {'from': [0.8, 0, 8], 'to': [15.2, 16, 8], 'rotation': {'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True},
     'shade': False, 'faces': {'north': {'uv': [0, 0, 16, 16], 'texture': '#cross'}, 'south': {'uv': [0, 0, 16, 16], 'texture': '#cross'}}},
    {'from': [8, 0, 0.8], 'to': [8, 16, 15.2], 'rotation': {'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True},
     'shade': False, 'faces': {'west': {'uv': [0, 0, 16, 16], 'texture': '#cross'}, 'east': {'uv': [0, 0, 16, 16], 'texture': '#cross'}}},
]}


def label(im, text, at=(4, 2)):
    ImageDraw.Draw(im).text(at, text, fill=(230, 230, 230))


def preview(path, models, made, lodge):
    tex = textures(made)
    bg = (46, 46, 52, 255)
    pad = 10
    cells = []
    for s in SPECIES:
        row = [trace([(models[f'{s}_{a}'], tex, (0, 0, 0), PREVIEW_TINT.get(s))], k=8) for a in AGES]
        cells.append(row)
    cw = max(c.width for row in cells for c in row)
    ch = max(c.height for row in cells for c in row)
    # the lodge
    lodge_iso = blocks.iso(lodge['top'], lodge['side'], lodge['side'], 8)
    faces = [lodge[f].resize((N * 8, N * 8), Image.NEAREST) for f in ('side', 'top', 'bottom')]
    # scale: a log, a sapling, the grown stool and a fresh one, one block apart, from the side a little higher
    scene = [(cube_model('minecraft:block/oak_log', 'minecraft:block/oak_log_top'), tex, (0, 0, 0), None),
             (sapling_model('oak'), tex, (0, 0, -20), None),
             (models['oak_3'], tex, (0, 0, -40), PREVIEW_TINT['oak']),
             (models['birch_3'], tex, (0, 0, -60), PREVIEW_TINT['birch']),
             (sapling_model('birch'), tex, (0, 0, -80), None),
             (models['oak_0'], tex, (0, 0, -100), None)]
    scale_view = trace(scene, view=(1, 0.45, -0.25), k=6)
    items = [made['icon'].resize((N * 8, N * 8), Image.NEAREST)] + \
            [made[f'{s}_top'].resize((N * 8, N * 8), Image.NEAREST) for s in SPECIES] + \
            [made[f'{s}_leaves'].resize((N * 8, N * 8), Image.NEAREST) for s in SPECIES]
    W = max(pad + 4 * (cw + pad) + 70, pad + 3 * (N * 8 + pad) + lodge_iso.width + pad,
            pad + scale_view.width + pad, pad + 5 * (N * 8 + pad))
    H = (pad + lodge_iso.height + 14) + 4 * (ch + pad) + 18 + scale_view.height + pad + 18 + 2 * (N * 8 + pad) + pad
    im = Image.new('RGBA', (W, H), bg)
    y = pad + 12
    label(im, 'forester_lodge: side, top, bottom', (pad, 4))
    for i, f in enumerate(faces):
        im.paste(f, (pad + i * (N * 8 + pad), y))
    im.alpha_composite(lodge_iso, (pad + 3 * (N * 8 + pad), y))
    y += lodge_iso.height + 14
    label(im, 'coppice_stool: age 0, 1, 2, 3', (pad, y - 12))
    for si, row in enumerate(cells):
        for ai, c in enumerate(row):
            im.alpha_composite(c, (pad + ai * (cw + pad), y + si * (ch + pad)))
        label(im, SPECIES[si], (pad + 4 * (cw + pad), y + si * (ch + pad) + ch // 2))
    y += 4 * (ch + pad) + 4
    label(im, 'scale: oak log, oak sapling, oak stool 3, birch stool 3, birch sapling, oak stool 0', (pad, y))
    y += 14
    im.alpha_composite(scale_view, (pad, y))
    y += scale_view.height + pad
    label(im, 'icon, old tops (oak birch acacia cherry), leaf atlases', (pad, y))
    y += 14
    for i, it in enumerate(items):
        r_, c_ = divmod(i, 5)
        cx = pad + c_ * (N * 8 + pad)
        cy = y + r_ * (N * 8 + pad)
        checker = Image.new('RGBA', (N * 8, N * 8), (70, 70, 78, 255))
        checker.alpha_composite(it)
        im.paste(checker, (cx, cy))
    im.save(path)


# ---- main ----

def main(out):
    tb = os.path.join(out, 'textures', 'block')
    ti = os.path.join(out, 'textures', 'item')
    mb = os.path.join(out, 'models', 'block')
    mi = os.path.join(out, 'models', 'item')
    bs = os.path.join(out, 'blockstates')
    for d in (os.path.join(tb, 'coppice_stool'), ti, os.path.join(mb, 'coppice_stool'), mi, bs):
        os.makedirs(d, exist_ok=True)

    lodge = blocks.controller('forester_lodge')
    for face, img in lodge.items():
        img.save(os.path.join(tb, f'forester_lodge_{face}.png'))
    files = {
        os.path.join(mb, 'forester_lodge.json'): {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
            'side': 'concord:block/forester_lodge_side', 'top': 'concord:block/forester_lodge_top',
            'bottom': 'concord:block/forester_lodge_bottom'}},
        os.path.join(mi, 'forester_lodge.json'): {'parent': 'concord:block/forester_lodge'},
        os.path.join(bs, 'forester_lodge.json'): {'variants': {'': {'model': 'concord:block/forester_lodge'}}},
        os.path.join(bs, 'coppice_stool.json'): blockstate_stool(),
    }

    made = {}
    for i, s in enumerate(SPECIES):
        made[f'{s}_top'] = old_top(s, 40 + i)
        made[f'{s}_leaves'] = leaves(s)
        made[f'{s}_top'].save(os.path.join(tb, 'coppice_stool', f'{s}_top.png'))
        made[f'{s}_leaves'].save(os.path.join(tb, 'coppice_stool', f'{s}_leaves.png'))
    made['icon'] = icon()
    # The stool has no item (a forester leaves it): the icon is drawn for the sheet only.

    models = {f'{s}_{a}': stool_model(s, a) for s in SPECIES for a in AGES}
    for key, m in models.items():
        files[os.path.join(mb, 'coppice_stool', f'{key}.json')] = m
    check(models, made)
    for path, obj in files.items():
        with open(path, 'w', newline='\n') as fh:
            fh.write(dump(obj))
    for a in AGES:
        lo, hi = bounds(models[f'oak_{a}'])
        assert all(bounds(models[f'{s}_{a}']) == (lo, hi) for s in SPECIES)
        print(f'age {a}: from {[num(v) for v in lo]} to {[num(v) for v in hi]}')
    preview(os.path.join(out, '_forestry.png'), models, made, lodge)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
