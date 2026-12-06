"""The check valve: a cast iron swing check set inline in a medium pipe run, with its model, blockstate
and item model.

python tools/textures/check_valve.py <dir>   writes
  check_valve_outlet.png, check_valve_inlet.png     (block: the valve seen from its outlet and inlet ends)
  check_valve_right.png, check_valve_left.png       (block: seen from the sides, the outlet to the right or left)
  check_valve_top.png, check_valve_bottom.png       (block: seen from the bonnet's side and from under it)
  models/block/check_valve.json, models/item/check_valve.json, blockstates/check_valve.json  (copy them too)
  _check_valve.png                                  (8x sheet, ray traced; needs numpy)

Plain cast iron (pump.py's ramp), lit from the top left. As the model is built the water runs north
(the outlet) from the south (the inlet), along the middle of the block where a medium pipe's 4 px bore
runs, and the bonnet is on top:
- a flange 6 px across and 1 px thick flush with each end, and a neck the pipe's size (6 to 10) from it
  to the body;
- the body, 8 px across, rounded by a box set in 1 px at each end and one under it;
- the bonnet: a flange overhanging the body 1 px each side with three bolts a side, and a cover on it.
Each texture is the valve as seen from outside that face, drawn from the boxes below (the nearest box
at each texel, its edges lit top left), and every face reads it where it sits (the uv vanilla gives a
face when it has none), so the textures and the model can't disagree.

A cast arrow points to the outlet on both sides, on the cover and under the body, so it shows from
every side whatever way the valve faces. It is the brightest thing on it: raised, rubbed bright, lit
on its top and left edges with its shadow below and right. Not green or orange, which mark ports.

The blockstate turns north to `facing` (the outlet). Up and down are x 270 and x 90; up also turns
y 180, so on a vertical valve the bonnet is always to the north and one shape per axis fits both.
check() reads the arrows back out of the textures through the written model and blockstate, and
asserts they point to the outlet and show on all four sides in all six states, and the flanges sit on
the outlet and inlet faces only.
"""
import math
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from pump import IRON, hexc  # noqa: E402  the pump's cast iron
import engine as en  # noqa: E402  models, json, turns

N = 16
ARROW = hexc('#acacb6')      # the cast arrow's face, rubbed bright; nothing else uses it
ARROW_LIT = hexc('#d0d0da')  # its top and left edges
BORE = [hexc('#141416'), hexc('#202024')]

# The boxes as built (outlet north): name, from, to, kind.
BOXES = [
    ('outlet flange', (5, 5, 0), (11, 11, 1), 'flange'),
    ('outlet neck', (6, 6, 1), (10, 10, 3), 'neck'),
    ('inlet flange', (5, 5, 15), (11, 11, 16), 'flange'),
    ('inlet neck', (6, 6, 13), (10, 10, 15), 'neck'),
    ('body', (4, 4, 4), (12, 12, 12), 'body'),
    ('body ends', (5, 4, 3), (11, 12, 13), 'body'),
    ('body under', (5, 3, 4), (11, 4, 12), 'body'),
    ('bonnet flange', (3, 12, 4), (13, 13, 12), 'bonnet'),
    ('bonnet cover', (5, 13, 4), (11, 14, 12), 'cover'),
]
VIEW_TEX = {'north': 'check_valve_outlet', 'south': 'check_valve_inlet', 'east': 'check_valve_right',
            'west': 'check_valve_left', 'up': 'check_valve_top', 'down': 'check_valve_bottom'}


def seen_uv(face, lo, hi):
    """Vanilla's uv for a face given none (BlockElement.uvsByFace): the texture as seen from outside."""
    (x1, y1, z1), (x2, y2, z2) = lo, hi
    return [en.num(t) for t in {
        'down': [x1, 16 - z2, x2, 16 - z1], 'up': [x1, z1, x2, z2],
        'north': [16 - x2, 16 - y2, 16 - x1, 16 - y1], 'south': [x1, 16 - y2, x2, 16 - y1],
        'west': [z1, 16 - y2, z2, 16 - y1], 'east': [16 - z2, 16 - y2, 16 - z1, 16 - y1],
    }[face]]


def at_texel(face, u, v):
    """The block position (x, y, z) a face's texel (u, v) shows, and its depth toward the viewer."""
    return {
        'up': lambda: ((u, None, v), 1), 'down': lambda: ((u, None, 16 - v), 1),
        'north': lambda: ((16 - u, 16 - v, None), 2), 'south': lambda: ((u, 16 - v, None), 2),
        'west': lambda: ((None, 16 - v, u), 0), 'east': lambda: ((None, 16 - v, 16 - u), 0),
    }[face]()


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


# ---- drawing ----

def arrow_cells(face):
    """The arrow's texels on a view, pointing to the outlet (north) as that view shows it."""
    if face in ('east', 'west'):
        # On the body's side (8 x 8, columns and rows 4 to 11): a 2 px shaft on the pipe's line and a
        # head 6 px tall, pointing right.
        cells = {(x, y) for x in range(5, 9) for y in (7, 8)}
        cells |= {(8, y) for y in range(5, 11)} | {(9, y) for y in range(6, 10)} | {(10, 7), (10, 8)}
        if face == 'west':
            cells = {(15 - x, y) for x, y in cells}
        return cells
    # On the cover (6 x 8, rows 4 to 11) or under the body: its whole length, a short head and a long
    # shaft (a head in the middle reads as a cross), pointing up the texture, or down it from below.
    cells = {(7, 4), (8, 4)} | {(x, 5) for x in range(6, 10)} | {(x, 6) for x in range(5, 11)}
    cells |= {(x, y) for x in (7, 8) for y in range(7, 12)}
    if face == 'down':
        cells = {(x, 15 - y) for x, y in cells}
    return cells


def view(face, seed):
    rnd = random.Random(seed)
    ids, dep = frontmost(face)
    px = [[(0, 0, 0, 0)] * N for _ in range(N)]

    def d(u, v):
        return dep[v][u] if 0 <= u < N and 0 <= v < N and ids[v][u] is not None else -99

    for v in range(N):
        for u in range(N):
            i = ids[v][u]
            if i is None:
                continue
            kind = BOXES[i][3]
            here = dep[v][u]
            # The rounded body is lighter high up as seen from the sides; an end flange, the nearest
            # thing seen from its end, catches the light against the body behind it.
            t = 2
            if kind == 'body' and face in ('east', 'west') and v <= 5:
                t = 3
            if kind == 'flange' and face in ('north', 'south'):
                t = 3
            n = rnd.random()
            t += -1 if n < 0.04 else 1 if n > 0.97 else 0
            # Edges: lit where the box stops above or left of a texel, dark below and right; and a
            # texel right under or right of something standing nearer is in its shadow.
            up, left, down, right = d(u, v - 1), d(u - 1, v), d(u, v + 1), d(u + 1, v)
            if up < here or left < here:
                t += 1
            if down < here or right < here:
                t -= 1
            if up > here or left > here:
                t -= 1
            px[v][u] = IRON[max(1, min(4, t))]
    # Bolts: three a side on the bonnet's flange.
    bolts = {'up': [(x, y) for x in (3, 11) for y in (4, 7, 10)],
             'down': [(x, y) for x in (3, 11) for y in (5, 8, 11)]}.get(face, [])
    for x, y in bolts:
        px[y][x] = IRON[4]
        if ids[y + 1][x + 1] is not None and ids[y + 1][x + 1] == ids[y][x]:
            px[y + 1][x + 1] = IRON[0]
    if face in ('north', 'south'):
        # The bore, inside the spigot's face: its top left wall in shadow, its bottom right lip lit.
        for x, y in ((7, 7), (8, 7), (7, 8)):
            px[y][x] = BORE[0]
        px[8][8] = BORE[1]
        px[9][8] = px[8][9] = IRON[3]
    if face in ('east', 'west', 'up', 'down'):
        cells = arrow_cells(face)
        for x, y in cells:
            lit = (x - 1, y) not in cells or (x, y - 1) not in cells
            px[y][x] = ARROW_LIT if lit else ARROW
        for x, y in cells:
            for a, b in ((x + 1, y), (x, y + 1)):
                if (a, b) not in cells and ids[b][a] == ids[y][x]:
                    c = px[b][a]
                    j = IRON.index(c) if c in IRON else 2
                    px[b][a] = IRON[max(0, min(j - 1, 1))]
    return px


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            c = px[y][x]
            im.putpixel((x, y), c if len(c) == 4 else c + (255,))
    return im


def textures():
    return {VIEW_TEX[f]: image(view(f, 301 + i)) for i, f in enumerate(en.DIRS)}


# ---- the model, blockstate and item ----

def buried(face, lo, hi, me):
    """Whether another box covers the whole of a face, so it can never be seen."""
    d = en.FACE_DIR[face]
    axis = next(i for i in range(3) if d[i])
    a, b = [i for i in range(3) if i != axis]
    plane = (hi if d[axis] > 0 else lo)[axis] + 0.01 * d[axis]
    for i in range(lo[a], hi[a]):
        for j in range(lo[b], hi[b]):
            p = [0.0] * 3
            p[axis], p[a], p[b] = plane, i + 0.5, j + 0.5
            if not any(all(l[k] < p[k] < h[k] for k in range(3)) for n, l, h, _ in BOXES if n != me):
                return False
    return True


def model():
    m = en.Model(en.tex(*VIEW_TEX.values()), 'concord:block/check_valve_right')
    for name, lo, hi, _ in BOXES:
        faces = {f: (VIEW_TEX[f], seen_uv) for f in en.DIRS}
        skip = tuple(f for f in en.DIRS if buried(f, lo, hi, name))
        cull = tuple(f for f in ('north', 'south') if (f == 'north' and lo[2] == 0) or (f == 'south' and hi[2] == 16))
        m.box(name, lo, hi, faces, skip=skip, cull=cull)
    return m.json()


# The outlet is north in the model. Up turns y 180 as well, so a vertical valve's bonnet is north both ways.
TURN = {'north': {}, 'east': {'y': 90}, 'south': {'y': 180}, 'west': {'y': 270},
        'up': {'x': 270, 'y': 180}, 'down': {'x': 90}}


def blockstate():
    return {'variants': {f'facing={f}': {'model': 'concord:block/check_valve', **t} for f, t in TURN.items()}}


def item():
    return {'parent': 'concord:block/check_valve'}


def check(st, m, tx):
    """For each facing, from the written blockstate and model: the arrows on the faces that carry one
    all point to the outlet, every side across the flow shows one, and only the outlet and inlet faces
    have anything flush with them."""
    import numpy as np
    arrows = {ARROW, ARROW_LIT}
    for facing in en.DIRS:
        v = st['variants'][f'facing={facing}']
        assert v['model'] == 'concord:block/check_valve', facing
        M = en.turn(v)
        want = np.array(en.FACE_DIR[facing])
        shown = set()
        for e in m['elements']:
            lo, hi = np.array(e['from'], float), np.array(e['to'], float)
            for side in ('north', 'south', 'east', 'west', 'up', 'down'):
                # Flush with a face of the block: only the outlet and inlet may be.
                axis = {'east': 0, 'west': 0, 'up': 1, 'down': 1, 'north': 2, 'south': 2}[side]
                at = hi[axis] if side in ('east', 'up', 'south') else lo[axis]
                if at in (0, 16):
                    n = M @ np.array(en.FACE_DIR[side])
                    assert abs(abs(n @ want) - 1) < 1e-6, (facing, e['__comment'], side)
            for name, f in e['faces'].items():
                img = tx[m['textures'][f['texture'].lstrip('#')].split('/')[-1]]
                u1, v1, u2, v2 = f['uv']
                pts = []
                for tv in range(int(min(v1, v2)), int(max(v1, v2))):
                    for tu in range(int(min(u1, u2)), int(max(u1, u2))):
                        if img.getpixel((tu, tv))[:3] not in arrows:
                            continue
                        s = (tu + 0.5 - u1) / (u2 - u1)
                        w = (tv + 0.5 - v1) / (v2 - v1)
                        (x1, y1, z1), (x2, y2, z2) = lo, hi
                        p = {  # the inverse of joinery.trace's face mapping
                            'down': (x1 + s * (x2 - x1), y1, z2 - w * (z2 - z1)),
                            'up': (x1 + s * (x2 - x1), y2, z1 + w * (z2 - z1)),
                            'north': (x2 - s * (x2 - x1), y2 - w * (y2 - y1), z1),
                            'south': (x1 + s * (x2 - x1), y2 - w * (y2 - y1), z2),
                            'west': (x1, y2 - w * (y2 - y1), z1 + s * (z2 - z1)),
                            'east': (x2, y2 - w * (y2 - y1), z2 - s * (z2 - z1)),
                        }[name]
                        pts.append(M @ (np.array(p) - 8))
                if len(pts) < 8:
                    continue
                pts = np.array(pts)
                # Along the flow's axis the head is the wide end: compare the spread across it at each end.
                along = pts @ want
                across = pts - np.outer(along, want)
                spread = np.linalg.norm(across - across.mean(0), axis=1)
                lo_a, hi_a = along.min(), along.max()
                assert hi_a - lo_a >= 4, (facing, e['__comment'], name)
                mid = (lo_a + hi_a) / 2
                tail, head = spread[along < mid].max(), spread[along > mid].max()
                assert head > tail + 1, (facing, e['__comment'], name, head, tail)
                # The arrow lies flat on its face, across the flow's axis from nothing.
                normal = M @ np.array(en.FACE_DIR[name])
                assert abs(normal @ want) < 1e-6, (facing, name)
                shown.add(tuple(int(round(c)) for c in normal))
        sides = {tuple(en.FACE_DIR[s]) for s in en.DIRS if abs(np.array(en.FACE_DIR[s]) @ want) == 0}
        assert shown == sides, (facing, shown, sides)


# ---- main and the sheet ----

def main(out):
    for sub in ('models/block', 'models/item', 'blockstates'):
        os.makedirs(os.path.join(out, sub), exist_ok=True)
    tx = textures()
    for k, im in tx.items():
        im.save(os.path.join(out, k + '.png'))
    m = model()
    st = blockstate()
    en.write_json(os.path.join(out, 'models', 'block', 'check_valve.json'), m)
    en.write_json(os.path.join(out, 'models', 'item', 'check_valve.json'), item(), pretty=True)
    en.write_json(os.path.join(out, 'blockstates', 'check_valve.json'), st, pretty=True)
    check(st, m, tx)
    sheet(out, tx, m, st)


def sheet(out, tx, m, st):
    """The textures; the valve in all six facings from above and from below; one between two medium
    pipes along z and up a vertical run; the item as the inventory turns it."""
    import json
    import numpy as np
    import joinery as jn
    T = jn.resolver(tx)
    k = 8
    rows = [jn.labelled([im.resize((N * k, N * k), Image.NEAREST) for im in tx.values()])]

    def valve(facing, at=(0, 0, 0)):
        return [(m, T, at, en.turn(st['variants'][f'facing={facing}']))]

    rows.append(jn.labelled([jn.trace(valve(f), view=(1, 0.9, -1.3), k=10) for f in en.DIRS]))
    rows.append(jn.labelled([jn.trace(valve(f), view=(-1.3, -0.7, 1), k=10) for f in en.DIRS]))
    blocks = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord')
    pipe = json.load(open(os.path.join(blocks, 'blockstates', 'pipe_medium.json')))

    def pipe_at(at, **sides):
        props = dict({s: 'false' for s in ('north', 'south', 'east', 'west', 'up', 'down')}, valve='none', spout='none')
        props.update({s: 'true' for s in sides})
        out_ = []
        for part in pipe['multipart']:
            if all(props.get(a) in str(b).split('|') for a, b in part.get('when', {}).items()):
                name = part['apply']['model'].split('/')[-1]
                pm = json.load(open(os.path.join(blocks, 'models', 'block', name + '.json')))
                out_.append((pm, T, at, en.turn(part['apply'])))
        return out_

    run = pipe_at((0, 0, -16), south=1) + valve('north') + pipe_at((0, 0, 16), north=1)
    up = pipe_at((0, -16, 0), up=1) + valve('up') + pipe_at((0, 16, 0), down=1)
    gui = [(m, T, (0, 0, 0), np.eye(3))]
    rows.append(jn.labelled([jn.trace(run, view=(1, 0.8, 0.4), k=8), jn.trace(run, view=(-1, 0.6, -0.5), k=8),
                             jn.trace(up, view=(1, 0.3, 1.2), k=7), jn.trace(gui, view=(-1, 0.8, -1), k=10)]))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_check_valve.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
