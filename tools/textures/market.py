"""The market and its counter: the controller, and the shop counter goods are sold over.

python tools/textures/market.py <dir> writes a folder mirroring assets/concord (textures/block, models/block,
models/item, blockstates) and the sheet preview.png (needs numpy). Copy the four folders into
src/main/resources/assets/concord.

market: the controllers' signature (blocks.py's frame and plaque, its emblem a pair of scales) on oak
boards under a striped awning; it doesn't face. market_counter: a 14 px body and a 2 px top standing a
pixel proud of it, before and behind; faces north, to the customers. Its ends are flush and its front, back
and top carry on into the next one's, so counters stand in a row.
"""
import os
import random
import sys

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the signature, the uv rule
from blocks import BRASS, N, R, Tex  # noqa: E402
from coining import BACK_RIGHT, FRONT_LEFT, trace  # noqa: E402  the tracer
from smithy import dump, scale  # noqa: E402

# vanilla's oak and dark oak planks' tones (measured), dark to light
OAK = R('#67502c', '#7e6237', '#967441', '#9f844d', '#af8f55', '#b8945f', '#c29d62')
DARK = R('#291a0c', '#301e0e', '#3a2411', '#3e2912', '#492f17', '#4f3218', '#53381a')
EDGE = blocks.hexc('#6a461e')  # dark oak where the light catches it
RED = R('#6e1a1a', '#8c2222', '#a62a26', '#b8362e')  # madder, near vanilla's red wool
CREAM = R('#a89a7c', '#cfc4a6', '#e4dcc4', '#f1ebd8')  # undyed linen
GLOOM = R('#140d06', '#1e140a')  # inside the shelves

SCALES = [  # the post goes dim behind the pans, or they run into one bar
    '...##...',
    '.######.',
    '.#.##.#.',
    '.#.##.#.',
    '###++###',
    '...##...',
    '...##...',
    '..####..',
]


# ---- wood and cloth ----

def boards(t, ramp, seed, joints=(11, 3, 14, 6)):
    """Boards 4 px tall as vanilla's planks lie: a lit top row, long streaks, a dark seam, one joint each."""
    rnd = random.Random(seed)
    for y in range(N):
        x = 0
        shift = rnd.randrange(4)
        while x < N:
            run = rnd.choice((2, 3, 4, 5)) if x else 1 + shift
            k = {0: rnd.choice((5, 6, 6)), 1: rnd.choice((4, 5, 3)), 2: rnd.choice((3, 4, 4, 5)), 3: rnd.choice((0, 1, 0))}[y % 4]
            for i in range(x, min(N, x + run)):
                t.set(i, y, ramp[k])
            x += run
        j = joints[y // 4]
        if y % 4 != 3:
            t.set(j, y, ramp[2])
            t.set((j + 1) % N, y, ramp[6 if y % 4 == 0 else 5])


def stripe(x):
    """Stripes 4 px wide, a red one on the middle; they meet the next block's."""
    return RED if (x + 2) // 4 % 2 == 0 else CREAM


def awning(t, y0, y1, xs=range(N)):
    """Striped cloth hanging from row y0 to y1, each stripe's foot rounded off, its shadow under it."""
    for x in xs:
        ramp, k = stripe(x), (x + 2) % 4
        foot = y1 - 1 if k in (0, 3) else y1
        for y in range(y0, foot + 1):
            tone = 3 if k == 0 else 1 if k == 3 else 2
            if y == foot:
                tone = max(0, tone - 1)
            t.set(x, y, ramp[tone])
        for y in range(foot + 1, y1 + 2):
            t.set(x, y, scale(t.px[y][x], 0.62))


# ---- the controller ----

def market():
    out = {}
    for face in ('side', 'top', 'bottom'):
        t = Tex()
        boards(t, OAK, {'side': 301, 'top': 302, 'bottom': 303}[face])
        if face == 'side':
            awning(t, 1, 6)
        elif face == 'top':  # the awning from above
            for y in range(N):
                for x in range(N):
                    k = (x + 2) % 4
                    t.set(x, y, stripe(x)[3 if k == 0 else 1 if k == 3 else 2])
        blocks.frame(t)
        if face != 'bottom':
            blocks.plaque(t, SCALES)
        out[face] = t.image()
    return out


# ---- the counter ----

def lip(t, seed):
    """The top's edge, rows 0 and 1: one lit row, one in shade."""
    rnd = random.Random(seed)
    for x in range(N):
        t.set(x, 0, OAK[rnd.choice((5, 6, 6))])
        t.set(x, 1, OAK[rnd.choice((1, 2, 2))])


def panel(t, x0, x1, y0, y1):
    """An oak panel sunk in the dark oak frame: shaded along its top and left, lit at its foot."""
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if y == y0 or x == x0:
                t.set(x, y, OAK[0])
            elif y == y1 or x == x1:
                t.set(x, y, OAK[6])
    for x in range(x0 - 1, x1 + 2):  # the frame's edge under it catches the light
        t.set(x, y1 + 1, EDGE)


def framed(seed, panels, y0, y1):
    """Oak boards showing through a dark oak frame at the panels (x0, x1)."""
    wood, t = Tex(), Tex()
    boards(wood, OAK[2:4] + OAK[2:], seed)  # its seams fainter: a panel is planed, and small
    boards(t, DARK, seed + 1)
    for y in range(N):
        for x in range(N):
            if y0 <= y <= y1 and any(a <= x <= b for a, b in panels):
                t.set(x, y, wood.px[y][x])
            else:
                t.set(x, y, DARK[4 if (x * 5 + y // 3) % 4 else 5])
    for a, b in panels:
        panel(t, a, b, y0, y1)
    for x in range(N):
        t.set(x, 15, DARK[1])
    lip(t, seed + 2)
    return t


def counter_front():
    t = framed(311, ((1, 6), (9, 14)), 4, 13)
    awning(t, 2, 6)
    return t


def counter_side():
    t = framed(321, ((3, 12),), 4, 13)
    for y in range(2, N):  # the corner posts, on the body's edges
        t.set(1, y, EDGE)
        t.set(14, y, DARK[2])
    for x in range(1, 15):
        t.set(x, 2, DARK[1])  # in the top's shadow
    return t


def counter_back():
    """The shopkeeper's side: two drawers over two open shelves with goods on them."""
    t = framed(331, (), 0, 0)
    for x in range(N):
        t.set(x, 2, DARK[1])
    for x0 in (1, 9):
        for y in range(3, 7):
            for x in range(x0, x0 + 6):
                t.set(x, y, OAK[6 if y == 3 or x == x0 else 1 if y == 6 or x == x0 + 5 else 4])
        t.set(x0 + 2, 4, BRASS[4])
        t.set(x0 + 3, 4, BRASS[3])
        t.set(x0 + 2, 5, BRASS[0])
        t.set(x0 + 3, 5, BRASS[0])
    for y0, y1 in ((8, 10), (12, 14)):
        for y in range(y0, y1 + 1):
            for x in range(1, 15):
                t.set(x, y, GLOOM[0 if y == y0 else 1])
        for x in range(1, 15):
            t.set(x, y1 + 1, OAK[2 if y1 == 14 else 4])
    # upper shelf: folded cloth and a box; lower: a crock and a sack
    clay, sack = R('#5e3426', '#8a5040', '#a4685a'), CREAM
    for x in range(2, 6):
        t.set(x, 9, RED[3 if x == 2 else 2])
        t.set(x, 10, CREAM[2 if x < 5 else 1])
    for x in range(10, 14):
        t.set(x, 9, OAK[5])
        t.set(x, 10, OAK[2])
    for x, k in ((3, 2), (4, 1), (5, 0)):
        t.set(x, 13, clay[k])
        t.set(x, 14, clay[max(0, k - 1)])
    for x, k in ((9, 2), (10, 2), (11, 1), (12, 0)):
        t.set(x, 14, sack[k])
        if x in (10, 11):
            t.set(x, 13, sack[k])
    return t


def counter_top():
    """Boards along the counter, a dark oak edging before (row 0) and behind; the ends carry on."""
    t = Tex()
    boards(t, OAK, 341)
    for x in range(N):
        t.set(x, 0, EDGE)
        t.set(x, 1, DARK[4])
        t.set(x, 14, DARK[5])
        t.set(x, 15, DARK[3])
    return t


def counter_bottom():
    t = Tex()
    boards(t, DARK, 351)
    return t


def counter():
    return {'front': counter_front().image(), 'back': counter_back().image(), 'side': counter_side().image(),
            'top': counter_top().image(), 'bottom': counter_bottom().image()}


def counter_model():
    def box(name, lo, hi, culled):
        faces = {}
        for f, tex in (('north', 'front'), ('south', 'back'), ('west', 'side'), ('east', 'side'), ('up', 'top'), ('down', 'bottom')):
            if (name, f) == ('the body', 'up'):
                continue
            faces[f] = {'uv': [float(v) for v in blocks.default_uv(f, lo, hi)], 'texture': '#' + tex}
            if f in culled:
                faces[f]['cullface'] = f
        return {'__comment': name, 'from': list(lo), 'to': list(hi), 'faces': faces}

    names = {k: f'concord:block/market_counter_{k}' for k in ('front', 'back', 'side', 'top', 'bottom')}
    return {'parent': 'minecraft:block/block', 'textures': {'particle': names['side'], **names},
            'elements': [box('the body', (0, 0, 1), (16, 14, 15), ('west', 'east', 'down')),
                         box('the top', (0, 14, 0), (16, 16, 16), ('north', 'south', 'west', 'east', 'up'))]}


# ---- the sheet ----

def cube():
    """What cube_bottom_top makes, for the tracer."""
    faces = {f: {'uv': [0, 0, 16, 16], 'texture': '#' + {'up': 'top', 'down': 'bottom'}.get(f, 'side')}
             for f in ('north', 'south', 'west', 'east', 'up', 'down')}
    return {'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': faces}]}


def sheet(path, mk, ct, model):
    font, pad, k = ImageFont.load_default(size=18), 20, 16
    step = N * k + pad
    c, one = cube(), (0, 0)
    views = [('market', trace([(c, mk, one)], FRONT_LEFT, 12)),
             ('counter, from the front', trace([(model, ct, one)], FRONT_LEFT, 12)),
             ('counter, from behind', trace([(model, ct, one)], BACK_RIGHT, 12))]
    row = trace([(model, ct, (0, 0)), (model, ct, (-16, 0)), (model, ct, (-32, 0)), (c, mk, (-52, 0))], (0.35, 0.75, -1), 9)
    small = trace([(model, ct, (0, 0)), (c, mk, (-20, 0))], FRONT_LEFT, 2)
    vh = max(v.height for _, v in views)
    width = pad + 5 * step
    im = Image.new('RGBA', (width, pad + 2 * (step + 26) + vh + row.height + 90), (92, 98, 106, 255))
    d = ImageDraw.Draw(im)
    y = pad
    for label, tex in (('market', mk), ('market_counter', ct)):
        for i, (name, img) in enumerate(tex.items()):
            d.text((pad + i * step, y), f'{label}_{name}', fill='white', font=font)
            im.paste(img.resize((N * k,) * 2, Image.NEAREST), (pad + i * step, y + 26))
        y += step + 26
    x = pad
    for label, v in views:
        d.text((x, y), label, fill='white', font=font)
        im.alpha_composite(v, (x, y + 26))
        x += v.width + pad
    y += vh + 40
    d.text((pad, y), 'three counters in a row beside the market, and both small', fill='white', font=font)
    im.alpha_composite(row, (pad, y + 26))
    im.alpha_composite(small, (pad * 3 + row.width, y + 26))
    im.convert('RGB').save(path)


# ---- writing ----

def check(textures):
    """What can be asserted without the game."""
    for name, img in textures.items():
        for r, g, b, a in img.getdata():
            assert a == 255, f'{name} has a hole, so the model would want cutout'
            assert not (g > r + 12 and g > b + 12), f'{name} has green, the inlet colour'
            assert not (r > 190 and 90 < g < 150 and b < 70), f'{name} has orange, the outlet colour'


def main(out):
    mk, ct, model = market(), counter(), counter_model()
    textures = {**{f'market_{k}': v for k, v in mk.items()}, **{f'market_counter_{k}': v for k, v in ct.items()}}
    check(textures)
    files = {
        'models/block/market.json': {'parent': 'minecraft:block/cube_bottom_top',
                                     'textures': {k: f'concord:block/market_{k}' for k in mk}},
        'models/block/market_counter.json': model,
        'models/item/market.json': {'parent': 'concord:block/market'},
        'models/item/market_counter.json': {'parent': 'concord:block/market_counter'},
        'blockstates/market.json': {'variants': {'': {'model': 'concord:block/market'}}},
        'blockstates/market_counter.json': {'variants': {
            f'facing={f}': {'model': 'concord:block/market_counter', **({'y': y} if y else {})}
            for f, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270))}},
    }
    for folder in ('textures/block', 'models/block', 'models/item', 'blockstates'):
        os.makedirs(os.path.join(out, *folder.split('/')), exist_ok=True)
    for rel, obj in files.items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(dump(obj))
    for name, img in textures.items():
        img.save(os.path.join(out, 'textures', 'block', name + '.png'))
    sheet(os.path.join(out, 'preview.png'), mk, ct, model)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
