"""The smithy: the forge, the smith's anvil, the copper and bronze billets and the tin and bronze ingots,
with their models and blockstates.

python tools/textures/smithy.py <dir> writes a folder that mirrors assets/concord (textures/block,
textures/item, models/block, models/item, blockstates) and the sheets _smithy.png (needs numpy for the
anvil's traced views) and _bronze.png (the tin and bronze icons beside the copper ones, with tools.py's
tools). Copy what changed into src/main/resources/assets/concord.

The forge is a brick hearth in the oven's brick: an arched mouth in front (a heap of charcoal, glowing
when lit), an open bed of charcoal in a brick rim on top. Its lit front and top are six frame strips.
The anvil is a model of boxes: a stump with a dark iron anvil on it, long along x, the horn east.
A billet is a short bar of copper or bronze, its far end at working heat. The ingots are pipes.py's bar
in tools.py's tin and bronze.
"""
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
import blocks  # noqa: E402  the oven's brick, the flame, the oak, the tracer
from blocks import BRICK, DARKWOOD, FLAME, N, STONE, WOOD, R, Tex, hexc  # noqa: E402
from pump import IRON  # noqa: E402  the shared iron
import pipes  # noqa: E402  the ingot's shape
import tools  # noqa: E402  the tools, for the sheet
from tools import BRONZE, COPPER, TIN  # noqa: E402  the tools' ramps, the ingots'

ASSETS = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord')
FRAMES = 6  # as the oven's fire
CHAR = R('#0c0a0a', '#191616', '#262221', '#37312f', '#4c4541')  # charcoal, a little warm
ASH = hexc('#8c8680')
DARK = hexc('#120a08')  # the dark of the mouth, the oven's


def mix(a, b, t):
    t = max(0.0, min(1.0, t))
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def scale(c, k):
    return tuple(max(0, min(255, int(c[i] * k))) for i in range(3))


def flame(h):
    """The flame ramp at a heat from 0 to 5, blended between its steps."""
    h = max(0.0, min(5.0, h))
    i = min(4, int(h))
    return mix(FLAME[i], FLAME[i + 1], h - i)


def pulse(frame, phase):
    """A slow flicker that comes round in the strip's six frames."""
    return math.sin(math.tau * frame / FRAMES + phase)


# ---- the forge ----

MOUTH = [  # rows 4..13, cols 2..13: '#' opening, 'a' arch brick, 's' the hearth's sill
    '....aaaa....',
    '..aa####aa..',
    '.a########a.',
    'a##########a',
    'a##########a',
    'a##########a',
    'a##########a',
    'a##########a',
    'a##########a',
    'ssssssssssss',
]
HEAP = {10: (6, 9), 11: (4, 11), 12: (3, 12)}  # the charcoal heap in the mouth: row -> its columns


def forge_front(frame=None):
    """frame None: cold. Else a frame of the fire."""
    t = Tex()
    blocks.oven_bricks(t, 141, soot=lambda x, y: max(0.0, 0.9 - abs(x - 7.5) * 0.14 - y * 0.24))
    rnd = random.Random(142)
    lit = frame is not None
    for j, row in enumerate(MOUTH):
        for i, ch in enumerate(row):
            x, y = 2 + i, 4 + j
            if ch == 'a':
                c = BRICK[1] if (x + y) % 3 else BRICK[0]
                if lit:
                    c = mix(c, FLAME[3], 0.25 + 0.04 * (y - 4))
                t.set(x, y, c)
            elif ch == 's':
                t.set(x, y, STONE[3] if i % 4 else STONE[2])
            elif ch == '#':
                lo, hi = HEAP.get(y, (1, 0))
                r, phase = rnd.random(), rnd.uniform(0, math.tau)
                if lo <= x <= hi:  # a lump of the heap
                    if not lit:
                        c = CHAR[2] if r < 0.5 else CHAR[3] if r < 0.75 else CHAR[1]
                        if r > 0.93:
                            c = ASH
                    elif r < 0.2:
                        c = mix(CHAR[1], FLAME[1], 0.4)  # a black lump on the fire
                    else:
                        heat = 2.6 + (y - 10) * 0.5 - abs(x - 7.5) * 0.28 + r * 1.6 + 0.7 * pulse(frame, phase)
                        c = flame(max(1.2, heat))
                else:
                    c = DARK
                    if lit:  # the glow in the dark above the heap
                        above = next((k - y for k in (10, 11, 12) if HEAP[k][0] <= x <= HEAP[k][1]), 9)
                        c = mix(DARK, FLAME[1], max(0.0, 0.75 - above * 0.2) + 0.08 * pulse(frame, phase))
                        if above <= 2 and r > 0.9 and pulse(frame, phase) > 0.3:
                            c = FLAME[4]  # a spark
                t.set(x, y, c)
    if lit:  # the glow on the bricks round the mouth
        for y in range(2, 15):
            for x in range(N):
                if 2 <= x <= 13 and 4 <= y <= 13 and MOUTH[y - 4][x - 2] != '.':
                    continue
                r, g, b = t.px[y][x]
                d = max(0.0, abs(x - 7.5) - 4) + abs(y - 9) * 0.5
                k = max(0.0, 0.3 - d * 0.07)
                t.set(x, y, (min(255, int(r + 110 * k)), min(255, int(g + 40 * k)), b))
    return t.image()


def forge_side():
    t = Tex()
    blocks.oven_bricks(t, 143, soot=lambda x, y: max(0.0, 0.55 - y * 0.2))
    return t.image()


def forge_bottom():
    t = Tex()
    blocks.oven_bricks(t, 144)
    for y in range(N):
        for x in range(N):
            t.set(x, y, scale(t.px[y][x], 0.85))
    return t.image()


def rim(x, y):
    """The top's rim: four bands laid as a pinwheel, two bricks a band. None in the bed, 'm' a joint,
    else which brick and how far along it."""
    for q in range(4):
        a, b = x, y
        for _ in range(q):  # turn back to the top band's place
            a, b = b, 15 - a
        if b <= 2 and a <= 12:
            if a in (6, 12):
                return 'm'
            return (q * 2 + (a > 6), a if a < 6 else a - 7, b)
    return None


def lumps(seed, count, lo, hi):
    """Seeds of the bed's lumps, spread by trying again when two land close."""
    rnd = random.Random(seed)
    pts = []
    while len(pts) < count:
        p = (rnd.uniform(lo, hi), rnd.uniform(lo, hi))
        if all(math.hypot(p[0] - q[0], p[1] - q[1]) > 2.1 for q in pts):
            pts.append(p)
    return pts, [rnd.uniform(0, math.tau) for _ in pts], [rnd.random() for _ in pts]


def forge_top(frame=None):
    t = Tex()
    rnd = random.Random(145)
    lit = frame is not None
    tones = [BRICK[2] if rnd.random() < 0.6 else BRICK[3] if rnd.random() < 0.6 else BRICK[1] for _ in range(8)]
    pts, phases, luck = lumps(146, 15, 3.2, 12.8)
    for y in range(N):
        for x in range(N):
            cell = rim(x, y)
            r = rnd.random()
            if cell == 'm':
                c = blocks.MORTAR
            elif cell:
                which, along, depth = cell
                c = tones[which]
                if r < 0.2:
                    c = BRICK[2]
                inner = max(abs(x - 7.5), abs(y - 7.5)) < 5.5  # the edge onto the bed
                if inner:
                    c = scale(c, 0.6)  # sooted
                    if lit:
                        c = mix(c, FLAME[3], 0.3)
                elif x + y < 15 and (x == 0 or y == 0):
                    c = BRICK[4] if r < 0.7 else c
            else:  # the bed
                d = sorted((math.hypot(x - px, y - py), i) for i, (px, py) in enumerate(pts))
                (d1, i), (d2, _) = d[0], d[1]
                gap = d2 - d1 < 0.75
                px, py = pts[i]
                up = (px - x) + (py - y)  # over 0 on the lump's top left shoulder
                centre = math.hypot(x - 7.5, y - 7.5)
                if not lit:
                    c = CHAR[0] if gap else CHAR[3] if up > 0.6 else CHAR[2] if up > -0.8 else CHAR[1]
                    if not gap and luck[i] > 0.55 and up > 0.6:
                        c = ASH if luck[i] > 0.85 and r < 0.5 else CHAR[4]
                else:
                    heat = 4.9 - centre * 0.62 + luck[i] * 1.2 + 0.6 * pulse(frame, phases[i])
                    if gap:
                        c = flame(max(1.0, heat))
                    elif luck[i] < 0.3 or centre > 4.6:  # a black lump, the fire under it
                        c = mix(CHAR[2] if up > -0.8 else CHAR[1], FLAME[1], 0.25 + 0.08 * heat)
                    else:  # a lump alight: hot through, greyer where the ash sits on its shoulder
                        c = flame(max(1.0, heat - (1.3 if up > 0.6 else 0.5)))
                        if up > 0.6 and luck[i] > 0.75:
                            c = mix(c, ASH, 0.45)
                # the bed is sunk: the rim's shadow along its top and left
                if x == 3 or y == 3:
                    c = scale(c, 0.55 if not lit else 0.75)
            t.set(x, y, c)
    return t.image()


# ---- the smith's anvil ----

# The boxes, facing north: long along x, the heel west and the horn east. Java's shape is the stump and a
# 16 x 6 x 8 box over it (SmithsAnvilBlock).
STUMP = ((3, 0, 3), (13, 8, 13))
FOOT = ((4, 8, 5), (12, 10, 11))
WAIST = ((5, 10, 6), (11, 12, 10))
FACE = ((0, 12, 4), (11, 14, 12))
HORN = ((11, 12.5, 5.5), (14, 14, 10.5))
TIP = ((14, 13, 7), (16, 14, 9))
HARDY = (1, 7)  # the hardy hole's corner on the face, 2 x 2
DARKIRON = [scale(c, 0.72) for c in IRON]  # the anvil's body, a step under the shared iron


def iron_field(seed, ramp=None):
    ramp = ramp or DARKIRON
    t = Tex()
    rnd = random.Random(seed)
    for y in range(N):
        for x in range(N):
            r = rnd.random()
            t.set(x, y, ramp[1] if r < 0.75 else ramp[2] if r < 0.9 else ramp[0])
    return t


def bark(t, seed, x0, x1):
    """The stump's side: rows 8 to 15, furrowed bark, a pale cut edge along the top."""
    rnd = random.Random(seed)
    furrow = {x for x in range(x0, x1 + 1) if rnd.random() < 0.3}
    for y in range(8, N):
        for x in range(x0, x1 + 1):
            r = rnd.random()
            c = DARKWOOD[2] if r < 0.6 else DARKWOOD[3] if r < 0.85 else DARKWOOD[1]
            if x in furrow and r < 0.85:
                c = DARKWOOD[0] if r < 0.5 else DARKWOOD[1]
            if x == x0:
                c = DARKWOOD[3] if r < 0.6 else DARKWOOD[4]
            elif x == x1:
                c = DARKWOOD[1]
            if y == 8:
                c = WOOD[3] if r < 0.7 else WOOD[2]  # the saw cut's edge
            elif y == 15:
                c = scale(c, 0.75)
            t.set(x, y, c)


def body(t, face, waist, foot, seed):
    """The anvil seen level: (first, last) columns of the face, the waist and the foot."""
    rnd = random.Random(seed)
    for (x0, x1), rows in ((face, (2, 3)), (waist, (4, 5)), (foot, (6, 7))):
        for x in range(x0, x1 + 1):
            for y in rows:
                r = rnd.random()
                if y == 2:  # the face's edge, worn bright
                    c = IRON[3] if r < 0.7 else IRON[2]
                elif y == 3:
                    c = DARKIRON[2] if r < 0.7 else DARKIRON[1]
                elif y == 4:  # under the face's overhang
                    c = DARKIRON[0]
                elif y == 5:
                    c = DARKIRON[1] if r < 0.7 else DARKIRON[2]
                elif y == 6:  # the foot's shoulder catches the light
                    c = DARKIRON[3] if r < 0.6 else DARKIRON[2]
                else:
                    c = DARKIRON[1] if r < 0.8 else DARKIRON[0]
                if x == x0 and y not in (2, 4):
                    c = mix(c, IRON[4], 0.25)
                elif x == x1 and y != 4:
                    c = scale(c, 0.8)
                t.set(x, y, c)


def anvil_side():
    """From the south: x across, heights down. The horn's two boxes read on from the face."""
    t = iron_field(151)
    body(t, (0, 15), (5, 10), (4, 11), 152)
    for x, c in ((11, DARKIRON[3]), (12, DARKIRON[2]), (13, DARKIRON[2]), (14, DARKIRON[1]), (15, DARKIRON[1])):
        t.set(x, 3, c)  # the horn's underside curves away
    bark(t, 153, 3, 12)
    return t.image()


def anvil_end():
    """From the west or east: z across. The same either way, so both read it."""
    t = iron_field(154)
    body(t, (4, 11), (6, 9), (5, 10), 155)
    bark(t, 156, 3, 12)
    return t.image()


def anvil_top():
    """From above: the face worn bright, the hardy hole by the heel, the horn greyer toward its tip."""
    t = iron_field(157)
    rnd = random.Random(158)
    for z in range(4, 12):
        for x in range(0, 16):
            r = rnd.random()
            if x <= 10:
                c = IRON[2] if r < 0.85 else IRON[1]
                if 3 <= x <= 8 and 6 <= z <= 9 and (x + z) % 5:
                    c = IRON[3]  # where the hammer lands, rubbed bright
                if z == 11 or x == 10:
                    c = IRON[1]
                elif z == 4 or x == 0:
                    c = IRON[4] if r < 0.8 else IRON[3]
            else:
                c = IRON[2] if x <= 12 else IRON[1]
                if z <= 6:
                    c = IRON[3] if x <= 13 else IRON[2]  # the horn's lit shoulder
                elif z >= 9:
                    c = scale(c, 0.8)
            t.set(x, z, c)
    for dz in range(2):
        for dx in range(2):
            t.set(HARDY[0] + dx, HARDY[1] + dz, hexc('#141216') if dx + dz < 2 else DARKIRON[1])
    return t.image()


def stump_top():
    """The stump's cut top and its foot: rings round the pith, a check, bark at the corners."""
    t = Tex()
    rnd = random.Random(159)
    for y in range(N):
        for x in range(N):
            a = math.atan2(y - 7.5, x - 7.5)
            r = math.hypot(x - 7.5, y - 7.5) + 0.35 * math.sin(a * 3 + 1)
            ring = r % 2
            c = WOOD[2] if ring < 0.7 else WOOD[4] if ring < 1.4 else WOOD[3]
            if rnd.random() < 0.08:
                c = WOOD[3]
            if r > 6.3:
                c = DARKWOOD[2]
            if x in (3, 12) or y in (3, 12):
                c = mix(c, DARKWOOD[2], 0.35)  # the thin bark at the edge
            t.set(x, y, c)
    for x, y in ((8, 8), (9, 9), (10, 10), (11, 11), (12, 11)):
        t.set(x, y, WOOD[0])
    return t.image()


def face(tex, uv, cull=None):
    f = {'uv': [float(v) for v in uv], 'texture': '#' + tex}
    if cull:
        f['cullface'] = cull
    return f


def element(name, box, skip=(), down='iron', up='top'):
    """A box whose faces read the views by where they sit. North is read backwards so u stays x."""
    (x1, y1, z1), (x2, y2, z2) = box
    faces = {
        'north': face('side', (x2, 16 - y2, x1, 16 - y1)),
        'south': face('side', (x1, 16 - y2, x2, 16 - y1)),
        'west': face('end', (z1, 16 - y2, z2, 16 - y1)),
        'east': face('end', (16 - z2, 16 - y2, 16 - z1, 16 - y1)),
        'up': face(up, (x1, z1, x2, z2)),
        'down': face(down, (x1, 16 - z2, x2, 16 - z1), 'down' if y1 == 0 else None),
    }
    return {'__comment': name, 'from': list(box[0]), 'to': list(box[1]),
            'faces': {k: v for k, v in faces.items() if k not in skip}}


def anvil_model():
    return {
        'parent': 'minecraft:block/block',
        'textures': {
            'particle': 'concord:block/smiths_anvil_iron',
            'side': 'concord:block/smiths_anvil_side',
            'end': 'concord:block/smiths_anvil_end',
            'top': 'concord:block/smiths_anvil_top',
            'stump': 'concord:block/smiths_anvil_stump',
            'iron': 'concord:block/smiths_anvil_iron',
        },
        'elements': [
            element('the stump', STUMP, up='stump', down='stump'),
            element('the foot', FOOT, skip=('down',), up='iron'),
            element('the waist', WAIST, skip=('up', 'down')),
            element('the face, the heel overhanging west', FACE),
            element('the horn', HORN, skip=('west',)),
            element("the horn's tip", TIP, skip=('west',)),
        ],
    }


# ---- the billets and the ingots ----

BILLET = [  # a square bar running back to the right, as pipes.py's ingot but longer and slimmer
    '................',
    '................',
    '................',
    '................',
    '................',
    '....ooooooooooo.',
    '...oHHHHHHHHHdo.',
    '..oHLLLLLLLLdDo.',
    '.oooooooooooDDo.',
    '.oMMMMMMMMMoDo..',
    '.oSMMMMMMMSoo...',
    '.ooooooooooo....',
    '................',
    '................',
    '................',
    '................',
]
TONE = {'o': 1, 'H': 5, 'L': 4, 'M': 3, 'd': 3, 'S': 2, 'D': 2}  # into one of tools.py's ramps, as the ingot's tones
GLOW = {'o': 1.0, 'H': 1.0, 'L': 0.95, 'M': 0.8, 'd': 1.0, 'S': 0.7, 'D': 1.05}  # how bright each face glows
HOT_FROM = 6.5  # the column where the heat starts to show
BILLETS = {'copper_billet': COPPER, 'bronze_billet': BRONZE}
INGOTS = {'tin_ingot': TIN, 'bronze_ingot': BRONZE}


def ingot(name):
    """pipes.py's bar in the middle five tones of one of tools.py's ramps."""
    return pipes.bar(None, 'bar ' + name, INGOTS[name][1:6])


def billet(ramp=COPPER):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    rnd = random.Random(161)
    for y, row in enumerate(BILLET):
        for x, ch in enumerate(row):
            if ch == '.':
                continue
            i = TONE[ch]
            if ch in 'LM' and rnd.random() < 0.15:
                i -= 1
            c = ramp[i]
            along = x + (9 - y) * 0.5  # the bar runs back to the right, so a row up is half a column on
            h = (along - HOT_FROM) / (15 - HOT_FROM)
            if h > 0:  # dull red, then red, then yellow at the end
                heat = 1.4 + 3.6 * h ** 1.3
                hot = flame(heat - 2.6) if ch == 'o' else scale(flame(heat), GLOW[ch])
                c = mix(c, hot, h * 3)
            im.putpixel((x, y), c + (255,))
    return im


# ---- models and blockstates ----

def models():
    out = {}
    for name, front, top in (('forge', 'forge_front', 'forge_top'), ('forge_on', 'forge_front_on', 'forge_top_on')):
        out[f'models/block/{name}.json'] = {
            'parent': 'minecraft:block/orientable_with_bottom',
            'textures': {'front': f'concord:block/{front}', 'side': 'concord:block/forge_side',
                         'top': f'concord:block/{top}', 'bottom': 'concord:block/forge_bottom'},
        }
    out['models/block/smiths_anvil.json'] = anvil_model()
    out['models/item/forge.json'] = {'parent': 'concord:block/forge'}
    out['models/item/smiths_anvil.json'] = {'parent': 'concord:block/smiths_anvil'}
    for name in list(BILLETS) + list(INGOTS):
        out[f'models/item/{name}.json'] = {'parent': 'minecraft:item/generated',
                                           'textures': {'layer0': f'concord:item/{name}'}}
    turns = (('north', 0), ('east', 90), ('south', 180), ('west', 270))

    def variant(model, y):
        v = {'model': model}
        if y:
            v['y'] = y
        return v

    out['blockstates/forge.json'] = {'variants': {
        f'facing={f},lit={str(lit).lower()}': variant('concord:block/forge_on' if lit else 'concord:block/forge', y)
        for f, y in turns for lit in (False, True)}}
    out['blockstates/smiths_anvil.json'] = {'variants': {
        f'facing={f}': variant('concord:block/smiths_anvil', y) for f, y in turns}}
    return out


def dump(obj):
    text = json.dumps(obj, indent=2)
    text = re.sub(r'(\d)\.0\b', r'\1', text)
    # lists of numbers and a face on one line, as the hand written models have them
    text = re.sub(r'\[\s*([-0-9.,\s]+?)\s*\]', lambda m: '[' + ', '.join(v.strip() for v in m.group(1).split(',')) + ']', text)
    return re.sub(r'\{\s*("uv": [^{}]*?)\s*\}', lambda m: '{' + re.sub(r'\s*\n\s*', ' ', m.group(1)) + '}', text) + '\n'


def check(block, item, written):
    """What can be asserted without the game."""
    for name, img in {**block, **item}.items():
        for c in img.getdata():
            assert not (c[3] and c[1] > c[0] + 12 and c[1] > c[2] + 12), f'{name} has green, the inlet colour'
    for name, img in block.items():
        assert all(c[3] == 255 for c in img.getdata()), f'{name} has a hole, so the model would want cutout'
    for name in ('forge_front', 'forge_top'):
        strip = block[name + '_on']
        assert strip.size == (N, N * FRAMES)
        frames = [strip.crop((0, i * N, N, i * N + N)) for i in range(FRAMES)]
        assert all(list(f.getdata()) != list(block[name].getdata()) for f in frames)
        assert len({tuple(f.getdata()) for f in frames}) > 1, f'{name}_on does not move'
    names = {'concord:block/' + n for n in block} | {'concord:item/' + n for n in item}
    for rel, obj in written.items():
        if rel.startswith('blockstates/'):
            for v in obj['variants'].values():
                assert 'models/' + v['model'].split(':')[1] + '.json' in written, v
        for ref in obj.get('textures', {}).values():
            assert ref in names, f'{rel} names {ref}, which is not written'
    forge = written['blockstates/forge.json']['variants']
    assert len(forge) == 8 and all(('_on' in v['model']) == ('lit=true' in k) for k, v in forge.items())
    # the anvil: inside Java's shape, long along x as built, every uv inside its texture
    model = written['models/block/smiths_anvil.json']
    assert len(model['elements']) <= 8
    for e in model['elements']:
        lo, hi = e['from'], e['to']
        if lo[1] < 8:
            assert (lo, hi) == ([3, 0, 3], [13, 8, 13])
        else:
            assert lo[1] >= 8 and hi[1] <= 14 and lo[2] >= 4 and hi[2] <= 12 and lo[0] >= 0 and hi[0] <= 16
        for f in e['faces'].values():
            assert all(0 <= v <= 16 for v in f['uv']) and f['texture'][1:] in model['textures']
    xs = [v for e in model['elements'] for v in (e['from'][0], e['to'][0])]
    assert (min(xs), max(xs)) == (0, 16)
    turned = {k: v.get('y', 0) for k, v in written['blockstates/smiths_anvil.json']['variants'].items()}
    assert turned == {'facing=north': 0, 'facing=east': 90, 'facing=south': 180, 'facing=west': 270}
    # the icons keep clear of the slot's edge; a billet's hot end is hotter than its cold one
    for name in list(BILLETS) + list(INGOTS):
        px = item[name].load()
        assert all(px[x, y][3] == 0 for x in range(N) for y in range(N) if x in (0, 15) or y in (0, 15)), name
    for name, ramp in BILLETS.items():
        px = item[name].load()
        assert sum(px[13, 8][:3]) > sum(ramp[TONE['D']]) + 100 and px[5, 9][:3] in (ramp[3], ramp[2]), name
    # the bronze billet is the copper one's shape, the ingots the lead ingot's
    alpha = lambda img: list(img.getchannel('A').getdata())  # noqa: E731
    assert alpha(item['bronze_billet']) == alpha(item['copper_billet'])
    assert alpha(item['tin_ingot']) == alpha(item['bronze_ingot']) == alpha(pipes.bar('lead', 0))


# ---- the sheet ----

def existing(kind, name):
    path = os.path.join(ASSETS, 'textures', kind, name + '.png')
    return Image.open(path).convert('RGBA').crop((0, 0, N, N)) if os.path.exists(path) else None


def stack(upper, lower, a):
    """One iso cube on another."""
    im = Image.new('RGBA', (upper.width, upper.height + 16 * a), (0, 0, 0, 0))
    im.alpha_composite(lower, (0, 16 * a))
    im.alpha_composite(upper, (0, 0))
    return im


def preview(path, block, item, model):
    k, pad = 8, 12
    bg = (46, 46, 52, 255)
    first = lambda name: block[name].crop((0, 0, N, N))  # noqa: E731
    cold = blocks.iso(block['forge_top'], block['forge_front'], block['forge_side'], 7)
    hot = blocks.iso(first('forge_top_on'), first('forge_front_on'), block['forge_side'], 7)
    rows = [
        ('forge: front, lit, side, top, lit, bottom; cold and lit',
         [block['forge_front'], first('forge_front_on'), block['forge_side'], block['forge_top'],
          first('forge_top_on'), block['forge_bottom']], [cold, hot]),
    ]
    fb = [existing('block', n) for n in ('firebox_top', 'firebox_front', 'firebox_front_on', 'firebox_side')]
    if all(fb):  # as it stands in the game, on a firebox
        rows.append(('on a firebox, cold and lit; the lit frames', [first('forge_front_on')] and [
            block[n].crop((0, i * N, N, i * N + N)) for n in ('forge_front_on', 'forge_top_on') for i in (0, 2, 4)],
            [stack(blocks.iso(block['forge_top'], block['forge_front'], block['forge_side'], 5),
                   blocks.iso(fb[0], fb[1], fb[3], 5), 5),
             stack(blocks.iso(first('forge_top_on'), first('forge_front_on'), block['forge_side'], 5),
                   blocks.iso(fb[0], fb[2], fb[3], 5), 5)]))
    tex = {'side': block['smiths_anvil_side'], 'end': block['smiths_anvil_end'], 'top': block['smiths_anvil_top'],
           'stump': block['smiths_anvil_stump'], 'iron': block['smiths_anvil_iron']}
    views = [blocks.render_model(model, tex, v, 9) for v in ((1, 1.1, -1), (-1.2, 0.7, 1), (-1, 0.9, -1.4), (0.3, 2.6, 0.8))]
    rows.append(('anvil: side, end, top, stump, iron; from the north east (the gui), south west, north west, above',
                 list(tex.values()), views))
    slot = (139, 139, 139, 255)
    beside = [i for i in (existing('item', 'lead_ingot'), item['copper_billet'], existing('item', 'wrought_iron'),
                          existing('item', 'copper_pick')) if i]
    line = Image.new('RGBA', (len(beside) * 70 + 8 + len(beside) * 20, 70), bg)
    for i, img in enumerate(beside):
        for size, x, y in ((4, i * 70, 0), (1, len(beside) * 70 + 8 + i * 20, 0), (2, len(beside) * 70 + 8 + i * 20, 24)):
            if size == 2 and i > 1:
                continue
            cell = Image.new('RGBA', (N * size + 2, N * size + 2), slot if (size, i % 2) != (2, 1) else (40, 40, 44, 255))
            up = img.resize((N * size, N * size), Image.NEAREST)
            cell.alpha_composite(up, (1, 1))
            line.paste(cell, (x, y))
    rows.append(('billet at 8x; beside the lead ingot, wrought iron and the copper pickaxe at 4x and 1x',
                 [item['copper_billet']], [line]))
    cell = N * k + pad
    widths = [pad + len(f) * cell + sum(v.width + pad for v in vs) for _, f, vs in rows]
    heights = [max([N * k] + [v.height for v in vs]) + pad + 14 for _, _, vs in rows]
    im = Image.new('RGBA', (max(widths) + pad, sum(heights) + pad), bg)
    d = ImageDraw.Draw(im)
    y = pad
    for (label, faces, vs), h in zip(rows, heights):
        d.text((pad, y), label, fill=(230, 230, 230))
        x = pad
        for f in faces:
            tile = Image.new('RGBA', (N * k, N * k), slot)
            tile.alpha_composite(f.resize((N * k, N * k), Image.NEAREST))
            im.paste(tile, (x, y + 14))
            x += cell
        for v in vs:
            im.alpha_composite(v, (x, y + 14))
            x += v.width + pad
        y += h
    im.save(path)


VANILLA_COPPER = (0xe7, 0x7c, 0x56)  # about vanilla's copper ingot, when its jar isn't there to read


def vanilla(name):
    """A vanilla item texture from the resources jar in build/moddev/artifacts, or None."""
    folder = os.path.join(HERE, '..', '..', 'build', 'moddev', 'artifacts')
    for jar in sorted(os.listdir(folder)) if os.path.isdir(folder) else ():
        if jar.endswith('minecraft-resources.jar'):
            with zipfile.ZipFile(os.path.join(folder, jar)) as z:
                with z.open(f'assets/minecraft/textures/item/{name}.png') as fh:
                    return Image.open(fh).convert('RGBA')
    return None


def metals_sheet(path, item):
    """The tin and bronze icons beside the copper ones: at 8x, then in slots at 2x and 1x on three grounds."""
    swatch = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    swatch.paste(VANILLA_COPPER + (255,), (3, 5, 13, 11))
    tool = {n: tools.tool(n) for n in tools.TOOLS}
    tools.check(tool)
    ingots = [vanilla('copper_ingot') or swatch, item['bronze_ingot'], vanilla('gold_ingot'), item['tin_ingot'],
              existing('item', 'lead_ingot'), existing('item', 'wrought_iron'), vanilla('iron_ingot')]
    worked = [item['copper_billet'], item['bronze_billet']] + [tool[n] for n in (
        'copper_pick', 'bronze_pick', 'copper_felling_axe', 'bronze_axe', 'copper_hoe', 'bronze_hoe')]
    rows = [('ingots: vanilla copper, bronze, vanilla gold, tin, lead, wrought iron, vanilla iron', [i for i in ingots if i]),
            ('billets and tools: copper, then bronze', worked)]
    k, pad = 8, 12
    bg = (46, 46, 52, 255)
    grounds = ((139, 139, 139, 255), (198, 198, 198, 255), (40, 40, 44, 255))
    width = pad + max(len(r) for _, r in rows) * (N * k + pad)
    height = pad + sum(14 + N * k + pad + len(grounds) * 38 + 22 + pad for _ in rows)
    im = Image.new('RGBA', (width, height), bg)
    d = ImageDraw.Draw(im)
    y = pad
    for label, imgs in rows:
        d.text((pad, y), label, fill=(230, 230, 230))
        y += 14
        for i, img in enumerate(imgs):
            tile = Image.new('RGBA', (N * k, N * k), grounds[0])
            tile.alpha_composite(img.resize((N * k, N * k), Image.NEAREST))
            im.paste(tile, (pad + i * (N * k + pad), y))
        y += N * k + pad
        for ground in grounds:  # in slots at 2x
            for i, img in enumerate(imgs):
                cell = Image.new('RGBA', (N * 2 + 2, N * 2 + 2), ground)
                cell.alpha_composite(img.resize((N * 2, N * 2), Image.NEAREST), (1, 1))
                im.paste(cell, (pad + i * 36, y))
            y += 38
        for g, ground in enumerate(grounds):  # and at 1x, a run a ground
            for i, img in enumerate(imgs):
                cell = Image.new('RGBA', (N + 2, N + 2), ground)
                cell.alpha_composite(img, (1, 1))
                im.paste(cell, (pad + g * (len(imgs) * 18 + pad) + i * 18, y))
        y += 22 + pad
    im.save(path)


def main(out):
    dirs = {k: os.path.join(out, *k.split('/')) for k in
            ('textures/block', 'textures/item', 'models/block', 'models/item', 'blockstates')}
    for d in dirs.values():
        os.makedirs(d, exist_ok=True)
    block = {
        'forge_front': forge_front(), 'forge_side': forge_side(), 'forge_top': forge_top(),
        'forge_bottom': forge_bottom(),
        'forge_front_on': blocks.strip([forge_front(i) for i in range(FRAMES)]),
        'forge_top_on': blocks.strip([forge_top(i) for i in range(FRAMES)]),
        'smiths_anvil_side': anvil_side(), 'smiths_anvil_end': anvil_end(), 'smiths_anvil_top': anvil_top(),
        'smiths_anvil_stump': stump_top(), 'smiths_anvil_iron': iron_field(160).image(),
    }
    item = {name: billet(ramp) for name, ramp in BILLETS.items()}
    item.update({name: ingot(name) for name in INGOTS})
    written = models()
    check(block, item, written)
    for name, img in block.items():
        img.save(os.path.join(dirs['textures/block'], name + '.png'))
        if name.endswith('_on'):  # the oven's pace
            with open(os.path.join(dirs['textures/block'], name + '.png.mcmeta'), 'w', newline='\n') as fh:
                fh.write('{"animation":{"frametime":3}}\n')
    for name, img in item.items():
        img.save(os.path.join(dirs['textures/item'], name + '.png'))
    for rel, obj in written.items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(dump(obj))
    preview(os.path.join(out, '_smithy.png'), block, item, written['models/block/smiths_anvil.json'])
    metals_sheet(os.path.join(out, '_bronze.png'), item)
    print('wrote', len(block) + len(item), 'textures,', len(written),
          'models and blockstates, _smithy.png and _bronze.png to', out)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
