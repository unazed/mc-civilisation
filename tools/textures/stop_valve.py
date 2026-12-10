"""The stop valve: a cast iron globe valve set inline in a medium pipe run, a red handwheel on a brass
spindle on top, with its models, blockstate and item model.

python tools/textures/stop_valve.py <dir>   writes
  stop_valve_end.png, stop_valve_side.png   (block: seen along the pipe from either end, and across it)
  stop_valve_top.png, stop_valve_bottom.png (block: seen from above and below, without the wheel)
  stop_valve_wheel.png                      (block: the handwheel from above, for its top and underside)
  models/block/stop_valve_open.json, models/block/stop_valve_shut.json,
  models/item/stop_valve.json, blockstates/stop_valve.json   (copy them too)
  _stop_valve.png                           (8x sheet, ray traced; needs numpy)

In check_valve.py's style and scale (it reuses that script's way of drawing): pump.py's cast iron, the
boiler's red handwheel paint and brass, lit from the top left. As the models are built the pipe runs
along z through the middle of the block and the spindle stands up:
- a flange 6 px across and 1 px thick flush with each end, and a neck the pipe's size (6 to 10) to the body;
- the globe body, 8 px across, rounded by a box set in 1 px at each end and one under it;
- the bonnet: a square flange with a bolt at each corner and a gland on it;
- the handwheel, 10 px across: an eight-sided rim on a cross of two spokes, 1 px thick at y 13.
It is a rising stem valve, the real tell: open, the brass spindle stands 2 px up through the wheel's hub
(a brass dot from above, a post from the side); shut, it is down inside and the hub is red.
Each texture is the valve as seen from outside that face, drawn from the boxes (the nearest box at each
texel, its edges lit top left), and every face reads it where it sits, so textures and model agree. The
valve is alike from both ends and both sides, so those faces share a texture. The ends and sides are
drawn with the open spindle (the shut model has no box there to read it). The top and bottom are drawn
without the wheel, which reads its own texture, so nothing seen under the wheel shows red.

The blockstate turns the pipe to `axis`: z as built, x by y 90, y by x 90 (the spindle to the north, as
StopValveBlock's shapes have it). The item is the open valve lying along x: the model's boxes turned
by hand, their tops and bottoms turned by a face rotation. check() asserts the ends and the spindle
land where the shapes put them in all six states, and traces the item against the turned block model.
"""
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from pump import IRON, BORE  # noqa: E402  the pump's cast iron
from boiler import RED, BRASS  # noqa: E402  the boiler's handwheel paint and brass
from check_valve import seen_uv, at_texel  # noqa: E402  vanilla's default uv, a view's texel to the block
import engine as en  # noqa: E402  models, json, turns

N = 16
NAME = 'stop_valve'
BORE_LIP = (0x20, 0x20, 0x24)  # the bore's floor, a step up from its shadow
WHEEL_Y = 13  # the handwheel's underside

# The boxes as built (pipe along z, spindle up): name, from, to, kind.
BASE = [
    ('north flange', (5, 5, 0), (11, 11, 1), 'flange'),
    ('north neck', (6, 6, 1), (10, 10, 3), 'iron'),
    ('south flange', (5, 5, 15), (11, 11, 16), 'flange'),
    ('south neck', (6, 6, 13), (10, 10, 15), 'iron'),
    ('body', (4, 4, 4), (12, 11, 12), 'body'),
    ('body ends', (5, 5, 3), (11, 10, 13), 'body'),
    ('body under', (5, 3, 5), (11, 4, 11), 'body'),
    ('bonnet flange', (5, 11, 5), (11, 12, 11), 'iron'),
    ('gland', (6, 12, 6), (10, 13, 10), 'iron'),
]
Y0, Y1 = WHEEL_Y, WHEEL_Y + 1
WHEEL = [
    ('rim north', (5, Y0, 3), (11, Y1, 4), 'wheel'),
    ('rim south', (5, Y0, 12), (11, Y1, 13), 'wheel'),
    ('rim west', (3, Y0, 5), (4, Y1, 11), 'wheel'),
    ('rim east', (12, Y0, 5), (13, Y1, 11), 'wheel'),
    ('rim nw', (4, Y0, 4), (5, Y1, 5), 'wheel'),
    ('rim ne', (11, Y0, 4), (12, Y1, 5), 'wheel'),
    ('rim sw', (4, Y0, 11), (5, Y1, 12), 'wheel'),
    ('rim se', (11, Y0, 11), (12, Y1, 12), 'wheel'),
    ('spoke x', (4, Y0, 7), (12, Y1, 9), 'wheel'),
    ('spoke north', (7, Y0, 4), (9, Y1, 7), 'wheel'),
    ('spoke south', (7, Y0, 9), (9, Y1, 12), 'wheel'),
]
STEM = ('spindle', (7, Y1, 7), (9, 16, 9), 'stem')


def boxes(open_):
    return BASE + WHEEL + ([STEM] if open_ else [])


# Each view's texture; both ends and both sides are alike.
VIEW = {'north': 'end', 'south': 'end', 'east': 'side', 'west': 'side', 'up': 'top', 'down': 'bottom'}
RAMP = {'flange': IRON, 'iron': IRON, 'body': IRON, 'wheel': RED, 'stem': BRASS}


def frontmost(face, bx):
    """For each texel of a view, the index of the box seen there (None for nothing) and its depth."""
    sign = 1 if face in ('up', 'south', 'east') else -1
    ids = [[None] * N for _ in range(N)]
    dep = [[-99] * N for _ in range(N)]
    for v in range(N):
        for u in range(N):
            p, axis = at_texel(face, u + 0.5, v + 0.5)
            for i, (_, lo, hi, _) in enumerate(bx):
                if all(lo[k] < p[k] < hi[k] for k in range(3) if k != axis):
                    d = hi[axis] if sign > 0 else -lo[axis]
                    if d > dep[v][u]:
                        ids[v][u], dep[v][u] = i, d
    return ids, dep


def view(face, bx, seed):
    rnd = random.Random(seed)
    ids, dep = frontmost(face, bx)
    px = [[(0, 0, 0, 0)] * N for _ in range(N)]

    def d(u, v):
        return dep[v][u] if 0 <= u < N and 0 <= v < N and ids[v][u] is not None else -99

    for v in range(N):
        for u in range(N):
            i = ids[v][u]
            n = rnd.random()
            if i is None:
                continue
            kind = bx[i][3]
            ramp = RAMP[kind]
            t = {'wheel': 2, 'stem': 3}.get(kind, 2)
            # The round body is lighter high up seen across it; an end flange catches the light.
            if kind == 'body' and face in ('east', 'west', 'north', 'south') and v <= 6:
                t = 3
            if kind == 'flange' and face in ('north', 'south'):
                t = 3
            if kind in ('flange', 'iron', 'body'):
                t += -1 if n < 0.04 else 1 if n > 0.97 else 0
            here = dep[v][u]
            up, left, down, right = d(u, v - 1), d(u - 1, v), d(u, v + 1), d(u + 1, v)
            if up < here or left < here:
                t += 1
            if down < here or right < here:
                t -= 1
            if up > here or left > here:
                t -= 1
            px[v][u] = ramp[max(1 if ramp is IRON else 0, min(len(ramp) - 1, t))]
    if face == 'up':
        # A bolt at each corner of the bonnet's flange, seen between the spokes.
        for x, y in ((5, 5), (10, 5), (5, 10), (10, 10)):
            if ids[y][x] is not None and bx[ids[y][x]][0] == 'bonnet flange':
                px[y][x] = IRON[4]
                if ids[y + 1][x + 1] is not None and bx[ids[y + 1][x + 1]][0] == 'bonnet flange':
                    px[y + 1][x + 1] = IRON[1]
    if face == 'up' and ids[7][7] is not None and bx[ids[7][7]][3] == 'wheel':
        # The wheel's hub, a boss where the spokes cross.
        px[7][7], px[7][8], px[8][7], px[8][8] = RED[3], RED[2], RED[2], RED[0]
    if face in ('north', 'south'):
        # The bore, inside the flange's face: its top left wall in shadow, its bottom right lip lit.
        for x, y in ((7, 7), (8, 7), (7, 8)):
            px[y][x] = BORE
        px[8][8] = BORE_LIP
        px[9][8] = px[8][9] = IRON[3]
    return px


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            c = px[y][x]
            im.putpixel((x, y), c if len(c) == 4 else c + (255,))
    return im


def textures():
    """The textures by name. The ends and sides are drawn with the open spindle (the shut model has no
    box there to read it); the top and bottom without the wheel, which has its own, so nothing under
    the wheel reads it."""
    return {f'{NAME}_end': image(view('north', boxes(True), 401)),
            f'{NAME}_side': image(view('east', boxes(True), 402)),
            f'{NAME}_top': image(view('up', BASE, 403)),
            f'{NAME}_bottom': image(view('down', BASE, 404)),
            f'{NAME}_wheel': image(view('up', WHEEL, 405))}


def face_spec(kind, face):
    """What a box's face reads: its view where it sits; the wheel's top and underside the wheel seen
    from above (it is alike both ways up); the spindle's tip the brass of its side."""
    if kind == 'wheel' and face in ('up', 'down'):
        return (f'{NAME}_wheel', seen_uv)
    if kind == 'stem' and face == 'up':
        return (f'{NAME}_side', en.region(7, 0, 9, 2))
    return (f'{NAME}_{VIEW[face]}', seen_uv)


# ---- the models, blockstate and item ----

def buried(face, lo, hi, me, bx):
    """Whether other boxes cover the whole of a face, so it can never be seen."""
    d = en.FACE_DIR[face]
    axis = next(i for i in range(3) if d[i])
    a, b = [i for i in range(3) if i != axis]
    plane = (hi if d[axis] > 0 else lo)[axis] + 0.01 * d[axis]
    for i in range(lo[a], hi[a]):
        for j in range(lo[b], hi[b]):
            p = [0.0] * 3
            p[axis], p[a], p[b] = plane, i + 0.5, j + 0.5
            if not any(all(l[k] < p[k] < h[k] for k in range(3)) for k_, (n, l, h, _) in enumerate(bx) if k_ != me):
                return False
    return True


def model(open_):
    bx = boxes(open_)
    names = sorted({face_spec(kind, f)[0] for _, _, _, kind in bx for f in en.DIRS})
    m = en.Model(en.tex(*names), f'concord:block/{NAME}_side')
    for i, (name, lo, hi, kind) in enumerate(bx):
        spec = {f: face_spec(kind, f) for f in en.DIRS}
        skip = tuple(f for f in en.DIRS if buried(f, lo, hi, i, bx))
        cull = tuple(f for f, at in (('north', lo[2] == 0), ('south', hi[2] == 16), ('up', hi[1] == 16)) if at)
        m.box(name, lo, hi, spec, skip=skip, cull=cull)
    return m.json()


# The pipe along z as built; x turns it y 90; y turns it x 90, so the spindle goes to the north.
TURN = {'z': {}, 'x': {'y': 90}, 'y': {'x': 90}}


def blockstate():
    v = {}
    for axis in ('x', 'y', 'z'):
        for open_ in ('true', 'false'):
            m = f'concord:block/{NAME}_{"open" if open_ == "true" else "shut"}'
            v[f'axis={axis},open={open_}'] = {'model': m, **TURN[axis]}
    return {'variants': v}


SIDE_TURN = {'north': 'east', 'east': 'south', 'south': 'west', 'west': 'north'}


def item(m):
    """The open valve lying along x: each box turned a quarter as the blockstate's y 90 would turn it
    (x' = 16 - z, z' = x). Sides keep their uv; tops and bottoms get a face rotation of 90, a bottom
    its uv reversed, which is what the turn does to them."""
    out = []
    for e in m['elements']:
        (x1, y1, z1), (x2, y2, z2) = e['from'], e['to']
        faces = {}
        for f, spec in e['faces'].items():
            spec = {k: v for k, v in spec.items() if k != 'cullface'}
            if f in SIDE_TURN:
                faces[SIDE_TURN[f]] = spec
            elif f == 'up':
                faces['up'] = {**spec, 'rotation': 90}
            else:
                u1, v1, u2, v2 = spec['uv']
                faces['down'] = {**spec, 'uv': [u2, v2, u1, v1], 'rotation': 90}
        order = {d: faces[d] for d in en.DIRS if d in faces}
        out.append({'__comment': e['__comment'], 'from': [en.num(16 - z2), y1, x1],
                    'to': [en.num(16 - z1), y2, x2], 'faces': order})
    return {'parent': m['parent'], 'textures': m['textures'], 'elements': out}


def check(st, ms, it, tx):
    """In every state, from the written blockstate and models: the ends (the only boxes flush with two
    opposite faces) lie along `axis`, the spindle points up lying down and north standing, and nothing
    else is flush with the block but the open spindle's tip. The item traces as the open valve turned y 90."""
    import numpy as np
    import joinery as jn
    for axis in ('x', 'y', 'z'):
        want = np.array({'x': (1, 0, 0), 'y': (0, 1, 0), 'z': (0, 0, 1)}[axis])
        spin = np.array((0, 0, -1) if axis == 'y' else (0, 1, 0))
        for open_ in ('true', 'false'):
            v = st['variants'][f'axis={axis},open={open_}']
            m = ms[v['model'].split('/')[-1]]
            M = en.turn(v)
            for e in m['elements']:
                lo, hi = M @ (np.array(e['from'], float) - 8), M @ (np.array(e['to'], float) - 8)
                lo, hi = np.minimum(lo, hi), np.maximum(lo, hi)
                for k in range(3):
                    for at, sgn in ((lo[k], -1), (hi[k], 1)):
                        if abs(abs(at) - 8) < 1e-6 and np.sign(at) == sgn:
                            n = np.zeros(3)
                            n[k] = sgn
                            ok = abs(n @ want) == 1 or (open_ == 'true' and e['__comment'] == 'spindle' and n @ spin == 1)
                            assert ok, (axis, open_, e['__comment'], n)
                if e['__comment'] in ('spindle', 'rim north'):
                    mid = (lo + hi) / 2
                    assert mid @ spin > 4, (axis, open_, e['__comment'], mid)
            tip = max((M @ (np.array(e['to'], float) - 8)) @ spin if e['__comment'] == 'spindle' else -9
                      for e in m['elements'])
            assert (tip == 8) == (open_ == 'true'), (axis, open_, tip)
    T = jn.resolver(tx)
    block = [(ms[f'{NAME}_open'], T, (0, 0, 0), en.turn({'y': 90}))]
    held = [(it, T, (0, 0, 0), np.eye(3))]
    # The tracer shades by a face's name, not where it ends up, so compare unshaded.
    shade = dict(jn.SHADE)
    jn.SHADE.update({f: 1.0 for f in shade})
    try:
        for view in ((1, 0.9, -1.3), (-1.3, -0.7, 1), (0.2, 1, 0.3), (0.3, -1, -0.2)):
            a, b = np.array(jn.trace(block, view=view, k=4)), np.array(jn.trace(held, view=view, k=4))
            assert a.shape == b.shape and (np.abs(a.astype(int) - b.astype(int)) > 2).mean() < 0.002, view
    finally:
        jn.SHADE.update(shade)


# ---- main and the sheet ----

def main(out):
    for sub in ('models/block', 'models/item', 'blockstates'):
        os.makedirs(os.path.join(out, sub), exist_ok=True)
    tx = textures()
    for k, im in tx.items():
        im.save(os.path.join(out, k + '.png'))
    ms = {f'{NAME}_open': model(True), f'{NAME}_shut': model(False)}
    for k, m in ms.items():
        en.write_json(os.path.join(out, 'models', 'block', k + '.json'), m)
    it = item(ms[f'{NAME}_open'])
    en.write_json(os.path.join(out, 'models', 'item', NAME + '.json'), it)
    st = blockstate()
    en.write_json(os.path.join(out, 'blockstates', NAME + '.json'), st, pretty=True)
    check(st, ms, it, tx)
    sheet(out, tx, ms, st, it)


def sheet(out, tx, ms, st, it):
    """The textures; open and shut along each axis from above and from below; open and shut in a medium
    pipe run along x and up a vertical run; the item."""
    import json
    import numpy as np
    import joinery as jn
    T = jn.resolver(tx)
    k = 8
    rows = [jn.labelled([im.resize((N * k, N * k), Image.NEAREST) for im in tx.values()])]

    def valve(axis, open_, at=(0, 0, 0)):
        v = st['variants'][f'axis={axis},open={open_}']
        return [(ms[v['model'].split('/')[-1]], T, at, en.turn(v))]

    states = [(a, o) for a in ('x', 'z', 'y') for o in ('true', 'false')]
    rows.append(jn.labelled([jn.trace(valve(a, o), view=(1, 0.9, -1.3), k=10) for a, o in states]))
    rows.append(jn.labelled([jn.trace(valve(a, o), view=(-1.3, -0.7, 1), k=10) for a, o in states]))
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

    def run(open_):
        return pipe_at((-16, 0, 0), east=1) + valve('x', open_) + pipe_at((16, 0, 0), west=1)

    def up(open_):
        return pipe_at((0, -16, 0), up=1) + valve('y', open_) + pipe_at((0, 16, 0), down=1)

    gui = [(it, T, (0, 0, 0), np.eye(3))]
    rows.append(jn.labelled([jn.trace(run('true'), view=(0.5, 0.8, -1), k=8), jn.trace(run('false'), view=(0.5, 0.8, -1), k=8),
                             jn.trace(up('true'), view=(1.2, 0.3, -1), k=7), jn.trace(up('false'), view=(1.2, 0.3, -1), k=7),
                             jn.trace(gui, view=(-1, 0.8, -1), k=10)]))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_stop_valve.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
