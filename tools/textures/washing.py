"""The washing table (an ore dresser's sloping table with riffles and a water launder), with its model,
blockstate and item model, and the tin concentrate it leaves.

python tools/textures/washing.py <dir>   writes
  washing_table_spill.png, washing_table_feed.png    (block: seen from the low end and from the high end)
  washing_table_east.png, washing_table_west.png     (block: seen from each side)
  washing_table_top.png, washing_table_bottom.png    (block: seen from above and from below)
  washing_table_frame.png, washing_table_wood.png, washing_table_iron.png
                                                     (block: plain dark oak, oak and iron, for faces under others)
  tin_concentrate.png                                (item)
  models/block/washing_table.json, models/item/washing_table.json, models/item/tin_concentrate.json,
  blockstates/washing_table.json                     (copy them too)
  _washing.png                                       (8x sheet, ray traced; needs numpy)

As the model is built the low (spill) end is north and the high (feed) end south; the blockstate turns
north to `facing`. From the floor up:
- two dark oak sills along the table, a cross sill between them carrying an iron boss in the middle of
  the floor (the shaft comes in under it) and a crank rod up to the deck;
- four dark oak legs, short at the low end and tall under the launder;
- an oak beam each side, stepped down in three, its top 2 px above the deck as the side rail;
- the deck in three steps of 4 px, each 1 px lower (y 9, 8, 7), a riffle across the low edge of the
  upper two;
- the launder across the high end: a trough brim-full of water, its lip toward the deck 1 px lower
  than its other walls, so the water runs over it. The table is 13 px tall there and 9 at the low end.
Model elements can't lie at a slope this shallow, so the slope is the steps.

Each of the six main textures is the table as seen from outside that face, drawn from the boxes below
(the nearest box at each texel, its edges lit top left) and then detailed: the deck wet under a thin
sheet of water, streams down it that carry on over the riffles' and the lip's faces, dark ore sand lying
against the upstream side of each riffle and pale tailings running off the low end. Every face reads
its view where it sits (the uv vanilla gives a face with none), so the textures and the model can't
disagree. A face that isn't the nearest thing in its view, with another material over it (a sill's top
under the deck), reads the plain texture of its own material instead.

Blue is water. Nothing here is green or orange, which mark inlets and outlets.

The tin concentrate is crushed.py's heap, smaller, in cassiterite's dark browns alone (no pale gangue),
with a few lustrous glints.
"""
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from blocks import DARKWOOD, WOOD, R, hexc  # noqa: E402  the shared dark oak and oak
from pump import IRON  # noqa: E402  the pump's cast iron
from barrel import LIQUIDS  # noqa: E402  water's blue
from check_valve import seen_uv, at_texel  # noqa: E402  a face's uv and where a texel is
from minerals import Canvas, P, mound  # noqa: E402  the item's heap
import engine as en  # noqa: E402  models, json, turns

N = 16
WATER = LIQUIDS['water']
FOAM = hexc('#b4d2ea')  # where water lands or runs over an edge
FILL = DARKWOOD[0]      # texels nothing shows
BORE = [hexc('#141416'), hexc('#202024')]


def mix(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


WET = [mix(c, WATER[0], 0.2) for c in WOOD]                           # the deck's wood, wet
SHEET = [mix(WOOD[2], WATER[1], 0.62), mix(WOOD[4], WATER[2], 0.8)]  # the water over it, thin and thicker
ORE = R('#17100c', '#261b14', '#382a1f', '#4b3a2c')                  # the heavy sand: cassiterite's browns
TAIL = R('#6f6456', '#8a7f70')                                       # the light waste, washed off the low end

STEPS = ((0, 4, 7), (4, 8, 8), (8, 12, 9))  # the deck's steps: z from, z to, the top's height
STREAMS = (4, 8, 11)                         # the columns (x) the water runs down
SEAMS = (5, 8, 11)                          # the deck's board joints (x)
TRAILS = (3, 6, 10)                         # the tailings' trails off the low end (x)

# The boxes as built (spill end north): name, from, to, kind.
BOXES = [
    ('west sill', (1, 0, 0), (3, 2, 16), 'sill'),
    ('east sill', (13, 0, 0), (15, 2, 16), 'sill'),
    ('cross sill west', (3, 0, 6), (6, 2, 10), 'sill'),
    ('cross sill east', (10, 0, 6), (13, 2, 10), 'sill'),
    ('boss', (6, 0, 6), (10, 3, 10), 'iron'),
    ('crank rod', (7, 3, 6), (9, 7, 8), 'iron'),
    ('north-west leg', (1, 2, 1), (3, 5, 3), 'leg'),
    ('north-east leg', (13, 2, 1), (15, 5, 3), 'leg'),
    ('south-west leg', (1, 2, 13), (3, 9, 15), 'leg'),
    ('south-east leg', (13, 2, 13), (15, 9, 15), 'leg'),
]
for _i, (_z0, _z1, _top) in enumerate(STEPS):
    _n = ('low', 'middle', 'high')[_i]
    BOXES += [
        (f'{_n} step', (2, _top - 1, _z0), (14, _top, _z1), 'deck'),
        (f'{_n} west beam', (1, _top - 2, _z0), (2, _top + 2, _z1), 'beam'),
        (f'{_n} east beam', (14, _top - 2, _z0), (15, _top + 2, _z1), 'beam'),
    ]
    if _i:
        BOXES.append((f'{_n} riffle', (2, _top, _z0), (14, _top + 1, _z0 + 1), 'riffle'))
BOXES += [
    ('launder back', (1, 9, 15), (15, 13, 16), 'launder'),
    ('launder west end', (1, 9, 12), (2, 13, 15), 'launder'),
    ('launder east end', (14, 9, 12), (15, 13, 15), 'launder'),
    ('launder lip', (2, 9, 12), (14, 12, 13), 'lip'),
    ('launder floor', (2, 9, 13), (14, 10, 15), 'launder'),
    ('launder water', (2, 10, 13), (14, 12, 15), 'water'),
]
FAMILY = {'sill': 'frame', 'leg': 'frame', 'beam': 'wood', 'deck': 'wood', 'riffle': 'wood', 'launder': 'wood',
          'lip': 'wood', 'iron': 'iron', 'water': 'water'}
RAMP = {'frame': DARKWOOD, 'wood': WOOD, 'iron': IRON, 'water': WATER}
VIEW_TEX = {'north': 'washing_table_spill', 'south': 'washing_table_feed', 'east': 'washing_table_east',
            'west': 'washing_table_west', 'up': 'washing_table_top', 'down': 'washing_table_bottom'}
PLAIN_TEX = {'frame': 'washing_table_frame', 'wood': 'washing_table_wood', 'iron': 'washing_table_iron'}


def frontmost(face):
    """For each texel of a view, the index of the box seen there (None for nothing) and its depth."""
    sign = 1 if face in ('up', 'south', 'east') else -1
    ids = [[None] * N for _ in range(N)]
    dep = [[-99] * N for _ in range(N)]
    for v in range(N):
        for u in range(N):
            p, axis = at_texel(face, u + 0.5, v + 0.5)
            for i, (_, lo, hi, _) in enumerate(BOXES):
                if all(lo[k] < p[k] < hi[k] for k in range(3) if k != axis):
                    d = hi[axis] if sign > 0 else -lo[axis]
                    if d > dep[v][u]:
                        ids[v][u], dep[v][u] = i, d
    return ids, dep


def texel_of(face, p):
    """The texel of a view that shows the block position p (the inverse of at_texel)."""
    x, y, z = p
    u, v = {'up': (x, z), 'down': (x, 16 - z), 'north': (16 - x, 16 - y), 'south': (x, 16 - y),
            'west': (z, 16 - y), 'east': (16 - z, 16 - y)}[face]
    return int(u), int(v)


# ---- drawing ----

def grain(seed, along_u=True):
    """Tones 1 to 3 in runs along the grain, mostly 2."""
    rnd = random.Random(seed)
    g = [[2] * N for _ in range(N)]
    for a in range(N):
        t = 2
        for b in range(N):
            if rnd.random() < 0.45:
                n = rnd.random()
                t = 1 if n < 0.16 else 3 if n > 0.82 else 2
            if along_u:
                g[a][b] = t
            else:
                g[b][a] = t
    return g


def view(face, seed):
    """A view's texels, and the kind of box at each (None for nothing)."""
    rnd = random.Random(seed)
    ids, dep = frontmost(face)
    flat = face in ('up', 'down')
    grains = {True: grain(seed * 7 + 1, True), False: grain(seed * 7 + 2, False)}
    px = [[FILL] * N for _ in range(N)]
    tone = [[2] * N for _ in range(N)]
    kinds = [[None] * N for _ in range(N)]

    def d(u, v):
        return dep[v][u] if 0 <= u < N and 0 <= v < N and ids[v][u] is not None else -99

    for v in range(N):
        for u in range(N):
            i = ids[v][u]
            if i is None:
                continue
            kind = BOXES[i][3]
            kinds[v][u] = kind
            fam = FAMILY[kind]
            here = dep[v][u]
            # From above and below the grain runs down the table, but across it on what lies across.
            along_u = not flat or kind in ('riffle', 'lip', 'launder') and 'end' not in BOXES[i][0]
            if BOXES[i][0].startswith('cross'):
                along_u = True
            if kind == 'leg':
                along_u = False
            t = grains[along_u][v][u]
            if fam in ('iron', 'water'):
                n = rnd.random()
                t = 2 + (-1 if n < 0.08 else 1 if n > 0.93 else 0)
            # Edges: lit where the box stops above or left of a texel, dark below and right; and a
            # texel right under or right of something standing nearer is in its shadow.
            up, left, down, right = d(u, v - 1), d(u - 1, v), d(u, v + 1), d(u + 1, v)
            if up < here or left < here:
                t += 1
            if down < here or right < here:
                t -= 1
            if up > here or left > here:
                t -= 1
            t = max(1 if fam == 'iron' else 0, min(len(RAMP[fam]) - 1, t))
            tone[v][u] = t
            px[v][u] = RAMP[fam][t]
    {'up': top_details, 'down': bottom_details, 'north': spill_details, 'south': feed_details,
     'east': side_details, 'west': side_details}[face](px, tone, kinds, rnd, face)
    return px


def top_details(px, tone, kinds, rnd, face):
    """From above (u = x, v = z, the spill end at the top): the wet deck, its water and sand, the launder."""
    lands = {z1 - 1 for _, z1, _ in STEPS}    # the row water drops onto, under a riffle or the lip
    heavy = {z0 + 1 for z0, _, _ in STEPS[1:]}  # the row against a riffle's upstream side
    for z in range(N):
        for x in range(N):
            k, t = kinds[z][x], tone[z][x]
            stream = x in STREAMS
            if k == 'deck':
                c = WET[max(0, t - 1) if x in SEAMS else t]
                if stream and rnd.random() < 0.9 or rnd.random() < 0.07:
                    c = SHEET[0]
                if z in lands:
                    c = FOAM if stream else SHEET[0] if rnd.random() < 0.45 else c
                if z in heavy and rnd.random() < (0.5 if stream else 0.92):
                    c = ORE[rnd.choice((0, 1, 1, 2))]
                    if rnd.random() < 0.08:
                        c = P['cassiterite'][4]  # a glint
                elif z - 1 in heavy and not stream and rnd.random() < 0.4:
                    c = ORE[rnd.choice((1, 2, 3))]
                elif z < 3 and x in TRAILS and rnd.random() < 0.75:
                    c = TAIL[0 if rnd.random() < 0.6 else 1]
                px[z][x] = c
            elif k == 'riffle':
                px[z][x] = SHEET[1] if stream else WOOD[4] if rnd.random() < 0.7 else WOOD[3]
            elif k == 'lip':
                px[z][x] = FOAM if stream else SHEET[1] if rnd.random() < 0.35 else WET[4]
            elif k == 'water':
                # Still and deeper than the deck's: dark along the far wall and the lit end's shadow.
                c = WATER[1]
                if x == 2 or z == 14 and rnd.random() < 0.6:
                    c = WATER[0]
                elif z == 13 and x % 5 in (1, 2):
                    c = WATER[2]
                px[z][x] = c
    # A nail in each end of the launder's walls.
    for x, z in ((1, 15), (14, 15)):
        if kinds[z][x] == 'launder':
            px[z][x] = IRON[3]


def spill_details(px, tone, kinds, rnd, face):
    """From the low end (u = 16 - x): the streams coming down the steps' and riffles' faces and over the lip."""
    for v in range(N):
        for u in range(N):
            k, t = kinds[v][u], tone[v][u]
            stream = (15 - u) in STREAMS
            if k == 'lip':
                px[v][u] = (FOAM if kinds[v - 1][u] != 'lip' else WATER[2]) if stream else WET[t]
            elif k == 'riffle':
                px[v][u] = SHEET[1] if stream else WOOD[t]
            elif k == 'deck':
                px[v][u] = SHEET[0] if stream else WET[t]
    bolts(px, kinds, ((2, 9), (13, 9)))


def feed_details(px, tone, kinds, rnd, face):
    """From the high end: the launder's back, a seam along it and two nails at each end."""
    for u in range(N):
        if kinds[5][u] == 'launder' and 1 < u < 14:
            px[5][u] = WOOD[1]
    bolts(px, kinds, ((2, 4), (2, 6), (13, 4), (13, 6)))


def side_details(px, tone, kinds, rnd, face):
    """From a side: a bolt through the beam over each leg and through the launder's end."""
    cells = ((13, 9), (9, 8), (5, 7), (2, 5)) if face == 'east' else ((2, 9), (6, 8), (10, 7), (13, 5))
    bolts(px, kinds, cells)


def bottom_details(px, tone, kinds, rnd, face):
    """From below: the socket in the boss the shaft comes up into."""
    for x, y in ((7, 7), (8, 7), (7, 8)):
        px[y][x] = BORE[0]
    px[8][8] = BORE[1]


def bolts(px, kinds, cells):
    """Iron bolt heads, each with its shadow below and right."""
    for u, v in cells:
        if kinds[v][u] is None or FAMILY[kinds[v][u]] != 'wood':
            continue
        px[v][u] = IRON[4]
        if kinds[v + 1][u + 1] == kinds[v][u]:
            px[v + 1][u + 1] = WOOD[0]


def plain(fam, seed):
    """A material with nothing on it, for a face under something else."""
    g = grain(seed, False)
    rnd = random.Random(seed)
    px = [[None] * N for _ in range(N)]
    for v in range(N):
        for u in range(N):
            t = g[v][u]
            if fam == 'iron':
                n = rnd.random()
                t = 2 + (-1 if n < 0.08 else 1 if n > 0.93 else 0)
            elif fam == 'wood' and u % 4 == 0:
                t -= 1  # board joints, for the deck's underside
            px[v][u] = RAMP[fam][max(0, t - 1)]  # a tone down: these faces sit in something's shade
    return px


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


def textures():
    tx = {VIEW_TEX[f]: image(view(f, 401 + i)) for i, f in enumerate(en.DIRS)}
    tx.update({PLAIN_TEX[f]: image(plain(f, 411 + i)) for i, f in enumerate(PLAIN_TEX)})
    return tx


# ---- the item ----

CONC = [P['cassiterite'][0]] + R('#1f150f', '#2e1f16', '#3f2c1e', '#513a27', '#664b33')
GLINT = R('#b09468', '#e6d6ac')


def tin_concentrate():
    """A small heap of heavy dark sand: finer and lower than the crushed ore's, with a few glints."""
    c = Canvas()
    rng = random.Random(121)
    s = mound(rng, 2, 13, 13, 6, 0.55)
    for p, g in (((5, 10), 0), ((9, 9), 1), ((11, 11), 0), ((7, 12), 0)):  # the glints
        assert p in s, p
        s[p] = GLINT[g]
    c.paint(s, CONC)
    return c.image()


# ---- the model, blockstate and items ----

def face_source(face, lo, hi, me, fronts):
    """What a face reads: None if other boxes cover all of it, 'view' if its view shows it (or its own
    material, nearer) wherever it can be seen, else 'plain'."""
    d = en.FACE_DIR[face]
    axis = next(i for i in range(3) if d[i])
    a, b = [i for i in range(3) if i != axis]
    plane = (hi if d[axis] > 0 else lo)[axis]
    fam = FAMILY[next(k for n, _, _, k in BOXES if n == me)]
    ids, _ = fronts[face]
    seen, own = False, True
    for i in range(lo[a], hi[a]):
        for j in range(lo[b], hi[b]):
            p = [0.0] * 3
            p[axis], p[a], p[b] = plane + 0.01 * d[axis], i + 0.5, j + 0.5
            if any(all(l[k] < p[k] < h[k] for k in range(3)) for n, l, h, _ in BOXES if n != me):
                continue
            seen = True
            u, v = texel_of(face, p)
            if FAMILY[BOXES[ids[v][u]][3]] != fam:
                own = False
    return None if not seen else 'view' if own else 'plain'


def model():
    m = en.Model(en.tex(*VIEW_TEX.values(), *PLAIN_TEX.values()), 'concord:block/washing_table_wood')
    fronts = {f: frontmost(f) for f in en.DIRS}
    plains = []
    for name, lo, hi, kind in BOXES:
        faces, skip = {}, []
        for f in en.DIRS:
            src = face_source(f, lo, hi, name, fronts)
            if src is None:
                skip.append(f)
                continue
            if src == 'plain':
                plains.append((name, f))
            faces[f] = (VIEW_TEX[f] if src == 'view' else PLAIN_TEX[FAMILY[kind]], seen_uv)
        cull = [f for f in en.DIRS if (lo if f in ('north', 'west', 'down') else hi)[
            {'east': 0, 'west': 0, 'up': 1, 'down': 1, 'north': 2, 'south': 2}[f]] in (0, 16)]
        m.box(name, lo, hi, faces, skip=tuple(skip), cull=tuple(cull))
    return m.json(), plains


# The spill end is north in the model.
TURN = {'north': {}, 'east': {'y': 90}, 'south': {'y': 180}, 'west': {'y': 270}}


def blockstate():
    return {'variants': {f'facing={f}': {'model': 'concord:block/washing_table', **t} for f, t in TURN.items()}}


def check(st, m, tx, icon):
    """The spill end meets `facing` and the launder is opposite, in all four states; every texture named
    is written and every uv inside it; nothing is green or orange; the icon keeps clear of the slot's edge."""
    import numpy as np
    by_name = {e['__comment']: e for e in m['elements']}
    low = np.array([8, 7, 0]) - 8      # the low step's spill edge
    high = np.array([8, 11, 16]) - 8   # the launder's back
    for facing in TURN:
        v = st['variants'][f'facing={facing}']
        assert v['model'] == 'concord:block/washing_table', facing
        M = en.turn(v)
        want = np.array(en.FACE_DIR[facing])
        assert (M @ low) @ want > 7.9 and (M @ high) @ want < -7.9, facing
    assert max(e['to'][1] for e in m['elements']) == 13
    assert by_name['launder water']['faces'].keys() == {'up'}
    for e in m['elements']:
        for name, f in e['faces'].items():
            assert m['textures'][f['texture'].lstrip('#')].split('/')[-1] in tx, (e['__comment'], name)
            assert all(0 <= c <= 16 for c in f['uv']), (e['__comment'], name)
    for name, im in list(tx.items()) + [('tin_concentrate', icon)]:
        for r, g, b, a in im.getdata():
            if not a:
                continue
            assert not (g > r + 12 and g > b + 12), (name, 'green', (r, g, b))
            assert not (r > 190 and 90 < g < 170 and b < 70), (name, 'orange', (r, g, b))
    for i in range(N):
        for p in ((i, 0), (i, N - 1), (0, i), (N - 1, i)):
            assert icon.getpixel(p)[3] == 0, p


# ---- main and the sheet ----

def main(out):
    for sub in ('models/block', 'models/item', 'blockstates'):
        os.makedirs(os.path.join(out, sub), exist_ok=True)
    tx = textures()
    for k, im in tx.items():
        im.save(os.path.join(out, k + '.png'))
    icon = tin_concentrate()
    icon.save(os.path.join(out, 'tin_concentrate.png'))
    m, plains = model()
    st = blockstate()
    en.write_json(os.path.join(out, 'models', 'block', 'washing_table.json'), m)
    en.write_json(os.path.join(out, 'models', 'item', 'washing_table.json'), {'parent': 'concord:block/washing_table'}, pretty=True)
    en.write_json(os.path.join(out, 'models', 'item', 'tin_concentrate.json'),
                  {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/tin_concentrate'}}, pretty=True)
    en.write_json(os.path.join(out, 'blockstates', 'washing_table.json'), st, pretty=True)
    check(st, m, tx, icon)
    print(len(m['elements']), 'boxes;', len(plains), 'faces read a plain texture:',
          ', '.join(f'{n} {f}' for n, f in plains))
    sheet(out, tx, icon, m, st)


def sheet(out, tx, icon, m, st):
    """The textures; the table from the spill end, from the feed end, from above and from below; all four
    facings; two side by side and one beside a cube for scale; the item, and the icon beside the crushed ore."""
    import numpy as np
    import joinery as jn
    T = jn.resolver(tx)
    k = 8

    def big(im, s=k):
        return im.resize((im.width * s, im.height * s), Image.NEAREST)

    def table(facing='north', at=(0, 0, 0)):
        return [(m, T, at, en.turn(st['variants'][f'facing={facing}']))]

    rows = [jn.labelled([big(tx[n]) for n in VIEW_TEX.values()]),
            jn.labelled([big(tx[n], 6) for n in PLAIN_TEX.values()])]
    rows.append(jn.labelled([jn.trace(table(), view=v, k=12) for v in
                             ((1, 0.9, -1.3), (-1.2, 0.9, 1.1), (0.25, 2.6, -1))]))
    rows.append(jn.labelled([jn.trace(table(), view=v, k=10) for v in
                             ((1, 0.25, -0.2), (0.15, 0.3, -1), (-0.1, 0.35, 1), (1, -0.8, -1.2))]))
    rows.append(jn.labelled([jn.trace(table(f), view=(1, 0.9, -1.3), k=8) for f in TURN]))
    cube = jn.cube('minecraft:block/stone', 'minecraft:block/stone')
    pair = table(at=(0, 0, 0)) + table(at=(16, 0, 0)) + [(cube, T, (-16, 0, 0), np.eye(3))]
    slot = Image.new('RGBA', (N * k + 16, N * k + 16), (0x8b, 0x8b, 0x8b, 255))
    slots = []
    crushed = os.path.join(jn.ASSETS, 'textures', 'item', 'crushed_cassiterite.png')
    for im in [icon] + ([Image.open(crushed).convert('RGBA')] if os.path.exists(crushed) else []):
        s = slot.copy()
        s.alpha_composite(big(im), (8, 8))
        small = Image.new('RGBA', (20, 20), (0x8b, 0x8b, 0x8b, 255))
        small.alpha_composite(im, (2, 2))
        slots += [s, small]
    rows.append(jn.labelled([jn.trace(pair, view=(0.8, 0.9, -1.3), k=6), jn.trace(table(), view=(-1, 0.8, -1), k=8)] + slots))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_washing.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
