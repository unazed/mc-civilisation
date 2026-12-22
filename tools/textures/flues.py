"""Flues, their dampers and the pipes' valves: sheet iron and fittings in the ports' iron.

python tools/textures/flues.py <dir>   writes
  textures/block/flue_<size>.png, flue_<size>_end.png, flue_<size>_damper.png, flue_<size>_pull.png
  models/block/flue_<size>_core.json, _arm.json, _damper_body.json, _damper_0.json to _damper_3.json
  models/item/flue_<size>.json, blockstates/flue_<size>.json
  _flues.png                             (8x sheet, ray traced; needs numpy and git: "before" is the last commit)
The folders under <dir> mirror assets/concord, so copy each into place. The valves' textures
(textures/block/valve) and models (models/block/pipes/valve_*) are drawn here too, but written by pipes.py,
which knows the pipes' widths: run it after changing a valve.

A flue is square sheet iron in ports.py's IRON (vanilla's hopper and cauldron), 4, 6 or 8 px across.
  - `flue_<size>` is the block seen face on with all four arms open, a cross: every face of the core, the
    arms and the collars reads it by where it sits, so a run's sheets, seams and collars line up whichever
    way a part is turned. The core is a riveted panel; an arm plain sheet, lighter down its middle; the
    collar a 1 px band at the block's edge, 1 px proud, so two sections meet in a 2 px collar.
  - `flue_<size>_end` is the collar end on: its rim round a sooty bore (ports.py's SOOTY), a little soot
    on the rim's top. It shows wherever an open side meets nothing.
  - A damper or valve not fully open is a body, a cube 2 px wider than the flue or pipe (ports.py's ring
    and bolts round a sunk plate), and a handle on the first side that isn't open (up, north, south,
    east, west, down; with all six open there is only the body). How far out the handle stands is how far
    open it is: 3 px at three quarters, 2 at a half, 1 at a quarter, and flat on the body when shut, with
    a red mark on it. A fully open one has no model, as before.
  - The damper's handle is a steel pull, a bar on a rod (`flue_<size>_pull`, an atlas). The valve's is a
    steel handwheel on a rising brass stem (`valve/wheel_<d>`, `valve/wheel_<d>_shut`, `valve/stem`).

Vanilla's textures are read from the resources jar in build/moddev/artifacts for the sheet only.
"""
import io
import math
import os
import random
import subprocess
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import forestry  # noqa: E402  default uv, the json writer, the vanilla jar
import ports  # noqa: E402  the family's iron, ring and bore
from blocks import BRASS, N, R, hexc  # noqa: E402
from ports import BARS, GLINT, IRON, SOOTY, mix  # noqa: E402

SIZES = {'small': 4, 'medium': 6, 'large': 8}  # a flue's outside in px, as the models had it
RED = R('#701c12', '#a02c1c', '#cc4a30')  # boiler.py's handwheel paint: the mark on a shut handle
SIDES = (('up', {}), ('north', {'x': 90}), ('south', {'x': 90, 'y': 180}), ('east', {'x': 90, 'y': 90}),
         ('west', {'x': 90, 'y': 270}), ('down', {'x': 180}))  # where a handle goes, in order, and its turn
ALL = ('north', 'south', 'east', 'west', 'up', 'down')


def blank(c=None):
    return [[c] * N for _ in range(N)]


def image(px):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y in range(N):
        for x in range(N):
            if px[y][x] is not None:
                im.putpixel((x, y), tuple(px[y][x]) + (255,))
    return im


# ---- the flue ----

ACROSS = {4: (2, 4, 4, 2), 6: (2, 3, 4, 4, 3, 2), 8: (2, 3, 4, 4, 4, 4, 3, 2)}  # an arm's tones, edge to edge


def cross(w, seed):
    """The flue face on, all four arms open: arms, the core's panel, a collar at each edge."""
    rnd = random.Random(seed)
    lo, hi = 8 - w // 2, 8 + w // 2
    px = blank(IRON[2])

    def sheet(across, along):
        t = ACROSS[w][across]
        r = rnd.random()
        if t >= 3 and r < 0.22:
            t += 1 if r < 0.11 else -1
        if along == 1:
            t = 1 if across in (0, w - 1) else 2  # under the collar's edge
        return IRON[t]
    for along in range(lo):
        for across in range(w):
            a = lo + across
            px[a][along] = sheet(across, along)  # west arm
            px[a][15 - along] = sheet(across, along)  # east
            px[along][a] = sheet(across, along)  # north
            px[15 - along][a] = sheet(across, along)  # south
    # the collar: a band at each edge, a texel wider each side than the arm
    for i in range(lo - 1, hi + 1):
        c = IRON[6] if i == lo - 1 else IRON[3] if i == hi else IRON[5] if (i - lo) % 2 == 0 else IRON[4]
        px[0][i] = px[15][i] = px[i][0] = px[i][15] = c
    # the core: a panel lapped over the arms, a dark seam round it, a rivet in each corner
    for y in range(lo, hi):
        for x in range(lo, hi):
            i, j = min(x - lo, hi - 1 - x), min(y - lo, hi - 1 - y)
            if min(i, j) == 0:
                c = IRON[2] if rnd.random() < 0.8 else IRON[1]
            else:
                c = IRON[4] if rnd.random() < 0.7 else IRON[3]
            px[y][x] = c
    inset = 1 if w >= 6 else 0
    for x, y in ((lo + inset, lo + inset), (hi - 1 - inset, lo + inset), (lo + inset, hi - 1 - inset), (hi - 1 - inset, hi - 1 - inset)):
        px[y][x] = IRON[6]
    return px


def end(w):
    """The collar end on: its rim, lit top and left, round the bore; soot on the rim's top."""
    lo, hi = 8 - w // 2 - 1, 8 + w // 2  # the rim's first and last texel
    px = blank(IRON[2])
    for y in range(lo, hi + 1):
        for x in range(lo, hi + 1):
            if y == lo or x == lo:
                c = IRON[5]
            elif y == hi or x == hi:
                c = IRON[1]
            elif y == hi - 1 and x > lo + 1 or x == hi - 1 and y > lo + 1:
                c = mix(SOOTY[2], IRON[2], 0.6)  # the far wall's lip, catching the light
            elif y == lo + 1 or x == lo + 1:
                c = SOOTY[0]
            else:
                c = SOOTY[1]
            px[y][x] = c
    px[lo][lo] = IRON[6]
    px[lo][hi] = px[hi][lo] = IRON[3]
    for x in range(lo + 2, hi - 1):  # soot licked up over the rim
        px[lo][x] = mix(IRON[5], SOOTY[1], 0.55 if (x - lo) % 2 else 0.8)
    return px


# ---- the body a damper and a valve share ----

def body(s, seed):
    """A cube's face s px across, centred: the ports' ring and bolts round a sunk plate. A size that
    isn't a whole even number of px shows part of its outer texels."""
    a = math.floor(8 - s / 2)
    b = 15 - a
    m = b - a + 1
    px = blank(IRON[2])
    rnd = random.Random(seed)
    if m >= 6:
        ports.ring(px, a, b, seed)
        lo, hi = a + 2, b - 2
    else:
        for i in range(a, b + 1):
            px[a][i] = px[i][a] = IRON[5]
        for i in range(a + 1, b + 1):
            px[b][i] = px[i][b] = IRON[0]
        px[a][a] = IRON[6]
        px[a][b] = px[b][a] = IRON[3]
        lo, hi = a + 1, b - 1
    for y in range(lo, hi + 1):
        for x in range(lo, hi + 1):
            if m >= 8 and (y == lo or x == lo):
                c = IRON[0]  # the plate sits a little in
            elif m >= 10 and (y == hi or x == hi):
                c = IRON[3]
            else:
                c = IRON[2] if rnd.random() < 0.75 else IRON[1]
            px[y][x] = c
    return px


# ---- the damper's pull ----

STEEL = BARS  # vanilla's iron bars: the handles stand off the dark iron


def pull(w):
    """An atlas. Rows 0-1 the bar from above, 2 its long side, 3 its end, 4-6 the rod; rows 8-10 the bar
    again with the shut mark."""
    px = blank()
    for base, shut in ((0, False), (8, True)):
        for x in range(w):
            px[base][x] = STEEL[4] if x == 0 else STEEL[3]
            px[base + 1][x] = STEEL[2] if x < w - 1 else STEEL[0]
            px[base + 2][x] = STEEL[2] if x < w - 1 else STEEL[0]
        if shut:
            for x in (w // 2 - 1, w // 2):
                px[base][x] = RED[2]
                px[base + 1][x] = RED[1]
                px[base + 2][x] = RED[1]
    px[3][0], px[3][1] = STEEL[2], STEEL[0]
    for y in range(4, 7):
        px[y][0], px[y][1] = STEEL[2], STEEL[0]
    return px


# ---- the valve's wheel ----

def wheel_size(w):
    """The handwheel's width for a pipe w px across: near its body's, even, 4 to 10."""
    return 4 if w < 4 else 6 if w < 6 else 8 if w < 8 else 10


def cut(d):
    return 1 if d <= 6 else 2  # how far the wheel's corners are cut back


def wheel(d, shut):
    """The handwheel from above, centred: an eight-sided rim, a cross of spokes, dark between them; the
    stem's brass end in the hub, or the red mark when shut. Row 0 is its edge, side on."""
    a, b = 8 - d // 2, 8 + d // 2 - 1
    k = cut(d)
    px = blank()

    def inside(x, y):
        i, j = min(x - a, b - x), min(y - a, b - y)
        return i >= 0 and j >= 0 and (i >= k or j >= k)
    for y in range(a, b + 1):
        for x in range(a, b + 1):
            if not inside(x, y):
                continue
            rim = not all(inside(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            spoke = x in (7, 8) or y in (7, 8)
            if rim:
                lit = (x - a) + (y - a) < d - 1
                c = STEEL[3] if lit else STEEL[0]
                if (x - a) + (y - a) <= k + 1:
                    c = STEEL[4]
            elif spoke and d >= 6:
                c = STEEL[2]
            else:
                c = IRON[0] if d >= 6 else STEEL[2]
            px[y][x] = c
    hub = RED if shut else (BRASS[2], BRASS[3], BRASS[4])
    px[7][7], px[7][8], px[8][7], px[8][8] = hub[2], hub[1], hub[1], hub[0]
    for x in range(d):
        px[0][x] = STEEL[3] if x == 0 else STEEL[0] if x == d - 1 else STEEL[2]
    return px


def stem():
    """The rising stem: brass, lit down its left."""
    px = blank()
    for y in range(N):
        px[y][0], px[y][1] = BRASS[3], BRASS[1]
        if y % 2:
            px[y][0] = BRASS[2]  # the thread
    return px


def valve_textures():
    """Every valve texture by its path under textures/block, for pipes.py to write."""
    out = {'valve/stem': image(stem())}
    for d in (4, 6, 8, 10):
        out[f'valve/wheel_{d}'] = image(wheel(d, False))
        out[f'valve/wheel_{d}_shut'] = image(wheel(d, True))
    return out


def valve_body(w):
    return image(body(w + 2, 'valve %s' % w))


# ---- models ----

def el(lo, hi, tex, faces=ALL, uv=None):
    """A box whose faces read their texture by where they sit, or the uv given for a face."""
    uv = uv or {}
    out = {}
    for f in faces:
        got = uv.get(f) or forestry.default_uv(f, lo, hi)
        assert 0 <= min(got) and max(got) <= 16, (lo, hi, f, got)
        out[f] = {'uv': [float(v) for v in got], 'texture': tex}
    return {'from': [float(v) for v in lo], 'to': [float(v) for v in hi], 'faces': out}


def model(textures, elements, gui=False):
    m = {'parent': 'minecraft:block/block', 'textures': textures}
    if gui:
        m['display'] = {'gui': {'rotation': [30, 225, 0], 'translation': [0, 0, 0], 'scale': [0.625, 0.625, 0.625]}}
    m['elements'] = elements
    return m


def flue_models(size):
    w = SIZES[size]
    lo, hi = 8 - w / 2, 8 + w / 2
    t = f'concord:block/flue_{size}'
    tex = {'particle': t, 't': t, 'end': t + '_end'}
    out = {}
    out[f'models/block/flue_{size}_core.json'] = model({'particle': t, 't': t}, [el([lo, lo, lo], [hi, hi, hi], '#t')])
    collar = el([lo - 1, lo - 1, 0], [hi + 1, hi + 1, 1], '#t')
    collar['faces']['north']['texture'] = collar['faces']['south']['texture'] = '#end'
    out[f'models/block/flue_{size}_arm.json'] = model(tex, [
        el([lo, lo, 0], [hi, hi, lo], '#t', ('east', 'west', 'up', 'down')), collar])
    # the item: a length standing up, a collar at each end
    ends = []
    for y in (0, 15):
        c = el([lo - 1, y, lo - 1], [hi + 1, y + 1, hi + 1], '#t')
        c['faces']['up']['texture'] = c['faces']['down']['texture'] = '#end'
        ends.append(c)
    out[f'models/item/flue_{size}.json'] = model(tex, [
        el([lo, 0, lo], [hi, 16, hi], '#t', ('north', 'south', 'east', 'west'))] + ends, gui=True)
    # the damper: its body, and the pull standing n px out of the body's top
    d = t + '_damper'
    out[f'models/block/flue_{size}_damper_body.json'] = model({'particle': d, 't': d}, [
        el([lo - 1, lo - 1, lo - 1], [hi + 1, hi + 1, hi + 1], '#t')])
    top = hi + 1
    p = t + '_pull'
    for n in range(4):
        v = 8 if n == 0 else 0
        bar = el([lo, top + n, 7], [hi, top + n + 1, 9], '#t', uv={
            'up': [0, v, w, v + 2], 'down': [0, v, w, v + 2], 'north': [0, v + 2, w, v + 3], 'south': [0, v + 2, w, v + 3],
            'east': [0, 3, 2, 4], 'west': [0, 3, 2, 4]})
        els = [bar]
        if n:
            side = [0, 4, 2, 4 + n]
            els.append(el([7, top, 7], [9, top + n, 9], '#t', ('north', 'south', 'east', 'west'),
                          uv={f: side for f in ALL}))
        out[f'models/block/flue_{size}_damper_{n}.json'] = model({'particle': p, 't': p}, els)
    return out


def valve_models(w):
    """The valve on a pipe w px across: {name: model} for models/block/pipes. `valve_<w>_body`, and
    `valve_<w>_<n>`, the wheel n px up its stem."""
    tag = str(w).replace('.', '_')
    s = w + 2
    lo, hi = 8 - s / 2, 8 + s / 2
    b = f'concord:block/valve/body_{tag}'
    out = {f'valve_{tag}_body': model({'particle': b, 't': b}, [el([lo, lo, lo], [hi, hi, hi], '#t')])}
    d = wheel_size(w)
    k = cut(d)
    a, z = 8 - d / 2, 8 + d / 2
    for n in range(4):
        y = hi + n
        t = f'concord:block/valve/wheel_{d}' + ('_shut' if n == 0 else '')
        long_, short = [0, 0, d - 2 * k, 1], [0, 0, k, 1]
        flat = lambda x1, z1, x2, z2: {'up': [x1, z1, x2, z2], 'down': [x1, 16 - z2, x2, 16 - z1]}  # noqa: E731
        rim = {'north': long_, 'south': long_, 'east': [0, 0, d, 1], 'west': [0, 0, d, 1]}
        els = [
            el([a + k, y, a], [z - k, y + 1, z], '#t', uv=dict(flat(a + k, a, z - k, z), **rim)),
            el([a, y, a + k], [a + k, y + 1, z - k], '#t', ('north', 'south', 'west', 'up', 'down'),
               uv=dict(flat(a, a + k, a + k, z - k), north=short, south=short, west=long_)),
            el([z - k, y, a + k], [z, y + 1, z - k], '#t', ('north', 'south', 'east', 'up', 'down'),
               uv=dict(flat(z - k, a + k, z, z - k), north=short, south=short, east=long_)),
        ]
        tex = {'particle': t, 't': t}
        if n:
            tex['stem'] = 'concord:block/valve/stem'
            els.append(el([7, hi, 7], [9, y, 9], '#stem', ('north', 'south', 'east', 'west'),
                          uv={f: [0, 0, 2, n] for f in ALL}))
        out[f'valve_{tag}_{n}'] = model(tex, els)
    return out


def handle_parts(prop, body, handle):
    """A multipart blockstate's entries for a damper or valve: the body whenever it isn't fully open, and
    the handle for each step on the first side that isn't open. handle(n) names the model."""
    out = [{'when': {prop: '0|1|2|3'}, 'apply': {'model': body}}]
    for n in (3, 2, 1, 0):
        taken = {}
        for side, turn in SIDES:
            out.append({'when': dict({prop: str(n)}, **taken, **{side: 'false'}), 'apply': dict(model=handle(n), **turn)})
            taken[side] = 'true'
    return out


ARMS = (('north', {}), ('south', {'y': 180}), ('east', {'y': 90}), ('west', {'y': 270}), ('up', {'x': 270}), ('down', {'x': 90}))


def blockstate(size):
    m = f'concord:block/flue_{size}'
    out = [{'apply': {'model': m + '_core'}}]
    for side, turn in ARMS:
        out.append({'when': {side: 'true'}, 'apply': dict(model=m + '_arm', **turn)})
    out += handle_parts('damper', m + '_damper_body', lambda n: f'{m}_damper_{n}')
    return {'multipart': out}


# ---- checks ----

def green(c):
    return c[1] > c[0] + 24 and c[1] > c[2] + 24


def orange(c):
    return c[0] > 180 and c[0] > c[1] + 40 and c[1] > c[2] + 40


def red(c):
    return c[0] > c[1] + 50 and c[0] > c[2] + 50


def shown(state, props):
    """The (model ref, apply) pairs a multipart blockstate draws for some properties."""
    out = []
    for p in state['multipart']:
        if all(str(props.get(k, 'false')) in str(v).split('|') for k, v in p.get('when', {}).items()):
            out.append((p['apply']['model'], p['apply']))
    return out


def check(made, models, states):
    for name, im in made.items():
        assert not any(p[3] and (green(p) or orange(p)) for p in im.getdata()), f'{name} wears an inlet or outlet colour'
        reds = sum(1 for p in im.getdata() if p[3] and red(p))
        assert reds <= 8, f'{name}: red is a mark, not a slab ({reds} texels)'
        if 'pull' not in name and 'wheel' not in name and 'stem' not in name:
            assert all(p[3] == 255 for p in im.getdata()), f'{name} has a hole'
    for size in SIZES:
        st = states[size]
        for mask in range(64):
            open_ = {s: 'true' if mask >> i & 1 else 'false' for i, s in enumerate(ALL)}
            for n in range(5):
                got = [m for m, _ in shown(st, dict(open_, damper=n))]
                handles = [m for m in got if m[-1].isdigit()]
                bodies = [m for m in got if m.endswith('_body')]
                assert len(bodies) == (n < 4), (size, mask, n)
                assert len(handles) == (1 if n < 4 and mask != 63 else 0), (size, mask, n, got)
                for m, apply in shown(st, dict(open_, damper=n)):
                    if m in handles:
                        side = next(s for s, t in SIDES if t == {k: v for k, v in apply.items() if k != 'model'})
                        assert open_[side] == 'false', 'a handle on an open side'
                assert all(f'models/block/{m.split("/")[-1]}.json' in models for m in got)
    # every model's faces read something drawn
    for rel, m in models.items():
        for e in m['elements']:
            for face in e['faces'].values():
                ref = m['textures'][face['texture'].lstrip('#')]
                im = made[ref.split('block/')[-1]]
                u1, v1, u2, v2 = face['uv']
                box = (math.floor(min(u1, u2)), math.floor(min(v1, v2)), math.ceil(max(u1, u2)), math.ceil(max(v1, v2)))
                assert all(p[3] for p in im.crop(box).getdata()), f'{rel} reads a clear texel of {ref} at {box}'
    assert all(sum(a) < sum(b) for a, b in zip(IRON, IRON[1:]))


# ---- the preview ----

BG = (46, 46, 52, 255)
K = 8


class Textures(dict):
    """Textures by ref: ours from what was made, vanilla's from the jar."""

    def __init__(self, made):
        super().__init__()
        self.made = made
        self.jar = forestry.vanilla()

    def __missing__(self, ref):
        ns, path = ref.split(':')
        if ns == 'concord':
            im = self.made[path.split('block/', 1)[1]]
        elif self.jar:
            im = Image.open(io.BytesIO(self.jar.read(f'assets/minecraft/textures/{path}.png'))).convert('RGBA').crop((0, 0, 16, 16))
        else:
            im = Image.new('RGBA', (N, N), (120, 120, 120, 255))
        self[ref] = im
        return im


def turn(apply):
    """A blockstate entry's x and y as a 3 x 3 turn, as engine.py has it: x first, then y."""
    import joinery as jn
    return jn.roty(-math.radians(apply.get('y', 0))) @ jn.rotx(-math.radians(apply.get('x', 0)))


def scene_of(state, models, tex, cells):
    """cells: [((x, y, z) in blocks, properties)]. Each drawn through the blockstate."""
    out = []
    for at, props in cells:
        for ref, apply in shown(state, props):
            out.append((models[ref], tex, tuple(16 * v for v in at), turn(apply)))
    return out


def cube(ref):
    return {'textures': {'t': ref}, 'elements': [el([0, 0, 0], [16, 16, 16], '#t')]}


def opened(*sides, **more):
    return dict({s: 'true' for s in sides}, **more)


def old_conduit(texture, w, marks):
    """The last commit's models and blockstate for a flue or pipe w px across: one texture on everything,
    a flat coloured cube for the damper or valve."""
    lo, hi = 8 - w / 2, 8 + w / 2
    ms = {'core': model({'t': texture}, [el([lo, lo, lo], [hi, hi, hi], '#t')]),
          'arm': model({'t': texture}, [el([lo, lo, 0], [hi, hi, lo], '#t', ('north', 'east', 'west', 'up', 'down'))])}
    st = [{'apply': {'model': 'core'}}] + [{'when': {s: 'true'}, 'apply': dict(model='arm', **t)} for s, t in ARMS]
    for n, colour in enumerate(('black', 'red', 'orange', 'yellow')):
        ms[f'mark{n}'] = model({'t': f'minecraft:block/{colour}_concrete'}, [el([lo - 1] * 3, [hi + 1] * 3, '#t')])
        st.append({'when': {marks: str(n)}, 'apply': {'model': f'mark{n}'}})
    return {'multipart': st}, ms


def last_commit(rel):
    """A file of the last commit, as an image."""
    try:
        data = subprocess.run(['git', 'show', 'HEAD:' + rel], cwd=os.path.join(HERE, '..', '..'), capture_output=True, check=True).stdout
        return Image.open(io.BytesIO(data)).convert('RGBA')
    except Exception:
        return None


def big(im, k=K):
    base = ports.chequer(im.width * k, k * 2)
    base.alpha_composite(im.convert('RGBA').resize((im.width * k, im.height * k), Image.NEAREST))
    return base


def preview(path, made, models, states):
    import joinery as jn
    tex = Textures(made)
    by_ref = {'concord:block/' + rel.split('/')[-1][:-5]: m for rel, m in models.items() if rel.startswith('models/block')}

    def tr(scene, view=(1, 0.9, -1.3), k=5):
        return jn.trace(scene, view=view, k=k)

    # a run with a bend and an open end: along x, up, and an end left open at the top
    def run(prop, extra=None):
        cells = [((0, 0, 0), opened('west', 'east')), ((1, 0, 0), opened('west', 'east')),
                 ((2, 0, 0), opened('west', 'up')), ((2, 1, 0), opened('down', 'up'))]
        return [(at, dict(p, **{prop: 4}, **(extra or {}))) for at, p in cells]
    rows, names = [], []
    flat = [big(tex['minecraft:block/' + n], 6) for n in ('hopper_outside', 'hopper_top', 'cauldron_side', 'iron_block', 'anvil')]
    rows.append(flat)
    names.append("vanilla's hopper side and top, cauldron side, iron block, and the anvil the flues wore")
    rows.append([big(made[n], 6) for n in sorted(made) if n.startswith('flue_')])
    names.append('the flue textures: for each size the damper body, the cross, its end, the pull')
    valve_w = (2, 4, 7.5, 11)
    vm, vtex = {}, {}
    for w in valve_w:
        vm.update({'concord:block/pipes/' + k: v for k, v in valve_models(w).items()})
        made['valve/body_' + str(w).replace('.', '_')] = valve_body(w)
    made.update(valve_textures())
    rows.append([big(made[n], 6) for n in sorted(made) if n.startswith('valve/')])
    names.append('the valve textures: bodies for pipes 11, 2, 4 and 7.5 px across, the stem, the wheels open and shut')

    row = []
    for size, w in SIZES.items():
        old_st, old_ms = old_conduit('minecraft:block/anvil', w, 'damper')
        row.append(tr(scene_of(old_st, old_ms, tex, run('damper'))))
        row.append(tr(scene_of(states[size], by_ref, tex, run('damper'))))
    rows.append(row)
    names.append('a run with a bend and an open end, before and after: small, medium, large')

    def dampers(st, ms, size, cells_of):
        return [tr(scene_of(st, ms, tex, cells_of(n)), k=5) for n in (4, 3, 2, 1, 0)]
    for size in ('medium', 'small', 'large'):
        w = SIZES[size]
        old_st, old_ms = old_conduit('minecraft:block/anvil', w, 'damper')
        level = lambda n: [((0, 0, 0), opened('west', 'east', damper=4)), ((1, 0, 0), opened('west', 'east', damper=n)),  # noqa: E731
                           ((2, 0, 0), opened('west', 'east', damper=4))]
        if size == 'medium':
            rows.append(dampers(old_st, old_ms, size, level))
            names.append('a medium damper before: open, three quarters (yellow), half (orange), a quarter (red), shut (black)')
        rows.append(dampers(states[size], by_ref, size, level))
        names.append(f'a {size} damper now: open, three quarters, half, a quarter, shut')
    stack = lambda n: [((0, 0, 0), opened('down', 'up', damper=4)), ((0, 1, 0), opened('down', 'up', damper=n))]  # noqa: E731
    rows.append([tr(scene_of(states['medium'], by_ref, tex, stack(n)), view=(0.6, 0.5, -1.3)) for n in (3, 2, 1, 0)]
                + [tr(scene_of(states['medium'], by_ref, tex, [((0, 0, 0), opened(*ALL, damper=1))]))])
    names.append('up a chimney the pull is on the north side: three quarters to shut | all six sides open: the body alone')

    # the valves, on pipes as pipes.py builds them
    def pipe(w, texture):
        lo, hi = 8 - w / 2, 8 + w / 2
        ms = dict(vm)
        ms['core'] = model({'t': texture}, [el([lo, lo, lo], [hi, hi, hi], '#t')])
        ms['arm'] = model({'t': texture}, [el([lo, lo, 0], [hi, hi, lo], '#t', ('north', 'east', 'west', 'up', 'down'))])
        tag = str(w).replace('.', '_')
        st = [{'apply': {'model': 'core'}}] + [{'when': {s: 'true'}, 'apply': dict(model='arm', **t)} for s, t in ARMS]
        st += handle_parts('valve', f'concord:block/pipes/valve_{tag}_body', lambda n: f'concord:block/pipes/valve_{tag}_{n}')
        return {'multipart': st}, ms
    repo = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'block')
    for key in ('wrought_iron', 'cast_iron', 'copper'):
        made['pipe_' + key] = Image.open(os.path.join(repo, f'pipe_{key}.png')).convert('RGBA')
    for w, key in ((4, 'wrought_iron'), (2, 'copper'), (7.5, 'cast_iron'), (11, 'cast_iron')):
        ref = 'concord:block/pipe_' + key
        line = lambda n: [((0, 0, 0), opened('west', 'east', valve=4)), ((1, 0, 0), opened('west', 'east', valve=n)),  # noqa: E731
                          ((2, 0, 0), opened('west', 'east', valve=4))]
        if w == 4:
            old_st, old_ms = old_conduit(ref, w, 'valve')
            rows.append([tr(scene_of(old_st, old_ms, tex, line(n))) for n in (4, 3, 2, 1, 0)])
            names.append('a valve on a 50 mm pipe before: open, three quarters (yellow), half (orange), a quarter (red), shut (black)')
        st, ms = pipe(w, ref)
        rows.append([tr(scene_of(st, ms, tex, line(n))) for n in (4, 3, 2, 1, 0)])
        names.append(f'a valve on a {key.replace("_", " ")} pipe {w} px across now: open, three quarters, half, a quarter, shut')
    st, ms = pipe(4, 'concord:block/pipe_wrought_iron')
    riser = lambda n: [((0, 0, 0), opened('down', 'up', valve=4)), ((0, 1, 0), opened('down', 'up', valve=n))]  # noqa: E731
    tee = lambda n: [((0, 0, 0), opened('west', 'east', 'up', valve=n)), ((0, 1, 0), opened('down', valve=4)),  # noqa: E731
                     ((1, 0, 0), opened('west', valve=4))]
    rows.append([tr(scene_of(st, ms, tex, riser(n)), view=(0.6, 0.5, -1.3)) for n in (3, 2, 1, 0)]
                + [tr(scene_of(st, ms, tex, tee(n)), view=(0.6, 0.5, -1.3)) for n in (3, 0)])
    names.append('up a riser the wheel is on the north side: three quarters to shut | on a tee with up open, three quarters and shut')

    # the ports, as ports.py lays its collar over vanilla's wall
    pm = {n: ports.image(f()) for n, f in (('flue_port', ports.flue_port), ('pipe_port', ports.pipe_port))}
    row = []
    for name, wall in (('flue_port', 'bricks'), ('pipe_port', 'stone_bricks')):
        base = tex['minecraft:block/' + wall]
        before = last_commit(f'src/main/resources/assets/concord/textures/block/{name}.png')
        after = base.copy()
        after.alpha_composite(pm[name])
        for mid in (before, after):
            if mid is None:
                continue
            im = Image.new('RGBA', (N * 3, N * 3))
            for gx in range(3):
                for gy in range(3):
                    im.paste(mid if (gx, gy) == (1, 1) else base, (gx * N, gy * N))
            row.append(im.resize((N * 3 * 5, N * 3 * 5), Image.NEAREST))
        row.append(big(pm[name], 6))
        made['_' + name] = after
    rows.append(row)
    names.append("each port in a 3 x 3 of vanilla's wall: our redrawn wall before, vanilla's own under the overlay now, the overlay alone")
    # a flue through a brick wall into its port, a pipe into its
    brick, sbrick = cube('minecraft:block/bricks'), cube('minecraft:block/stone_bricks')
    eye = turn({})

    def wall(block, port, lead):
        sc = [(block, tex, (x * 16, y * 16, 0), eye) for x in range(3) for y in range(3) if (x, y) != (1, 1)]
        sc.append((cube('concord:block/_' + port), tex, (16, 16, 0), eye))
        return sc + [(m, t, (o[0] + 16, o[1] + 16, o[2] - 16), M) for m, t, o, M in lead]
    row = [tr(wall(brick, 'flue_port', scene_of(states['medium'], by_ref, tex, [((0, 0, 0), opened('south', 'up', damper=2)),
                                                                                  ((0, 1, 0), opened('down', damper=4))])),
              view=(0.7, 0.6, -1), k=4),
           tr(wall(sbrick, 'pipe_port', scene_of(st, ms, tex, [((0, 0, 0), opened('south', 'west', valve=2)),
                                                                ((-1, 0, 0), opened('east', valve=4))])),
              view=(0.7, 0.6, -1), k=4)]
    # the items
    for size in SIZES:
        row.append(jn.trace([(models[f'models/item/flue_{size}.json'], tex, (0, 0, 0), eye)], view=(1, 0.8165, -1), k=5))
    rows.append(row)
    names.append('a medium flue with a half-open damper into its port, a 50 mm pipe with a half-open valve into its | the flue items')

    pad = 10
    W = max(pad + sum(i.width + pad for i in row) for row in rows)
    H = sum(14 + max(i.height for i in row) + pad for row in rows) + pad
    sheet = Image.new('RGBA', (W, H), BG)
    y = pad
    for row, name in zip(rows, names):
        ImageDraw.Draw(sheet).text((pad, y), name, fill=(230, 230, 230))
        y += 14
        x = pad
        for i in row:
            sheet.alpha_composite(i, (x, y))
            x += i.width + pad
        y += max(i.height for i in row) + pad
    sheet.save(path)


# ---- main ----

def build():
    made, models, states = {}, {}, {}
    for size, w in SIZES.items():
        made[f'flue_{size}'] = image(cross(w, 'flue ' + size))
        made[f'flue_{size}_end'] = image(end(w))
        made[f'flue_{size}_damper'] = image(body(w + 2, 'damper ' + size))
        made[f'flue_{size}_pull'] = image(pull(w))
        models.update(flue_models(size))
        states[size] = blockstate(size)
    return made, models, states


def main(out):
    made, models, states = build()
    check(made, models, states)
    tb = os.path.join(out, 'textures', 'block')
    for d in (tb, os.path.join(out, 'models', 'block'), os.path.join(out, 'models', 'item'), os.path.join(out, 'blockstates')):
        os.makedirs(d, exist_ok=True)
    for name, im in made.items():
        im.save(os.path.join(tb, name + '.png'))
    for rel, obj in models.items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    for size, st in states.items():
        with open(os.path.join(out, 'blockstates', f'flue_{size}.json'), 'w', newline='\n') as fh:
            fh.write(forestry.dump(st))
    preview(os.path.join(out, '_flues.png'), made, models, states)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
