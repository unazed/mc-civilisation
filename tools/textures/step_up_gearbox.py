"""The step-up gearbox (2:1), plain and joinery: the gearbox's casing with a shaft out of two ends only,
a small brass collar round the fast end and a large bolted bearing boss on the slow end.

python tools/textures/step_up_gearbox.py <dir>   (from the repo root) writes
  step_up_gearbox_fast.png, step_up_gearbox_slow.png,
  joinery_step_up_gearbox_fast.png, joinery_step_up_gearbox_slow.png   (block: the two ends' bosses)
  joinery_step_up_gearbox_side.png, _end.png                            (block: joinery_gearbox's with no bore)
  step_up_gearbox.json, joinery_step_up_gearbox.json                    (block models)
  blockstates/*.json, item/*.json                                       (blockstates and item models)
  _step_up_gearbox.png                                                  (8x sheet, needs numpy)
Copy the PNGs to textures/block, the models to models/block and models/item, the blockstates to
blockstates.

The model has its fast end north. Its casing is the gearbox's own (kinetics.py's `casing`, a stripped spruce
frame round spruce boards with no bore, or joinery.py's gearbox side and end drawn without their bore), its long sides turned so the grain runs along the shaft. Each
end is a 2 px frame flush with the block round a panel sunk 1 px, so the block keeps a cube's outline
and the bosses stand 1 px off the panel, flush with the frame. The fast end's collar is 6 px across,
the slow end's boss 10 px with four bolts. The bosses' textures are the end as seen from outside, lit
from the top left; their row 0 and column 0 are the bosses' edges. The blockstate turns north to the
`fast` face (x 90 is down, x 270 up); check() asserts every one lands there.
"""
import json
import math
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gears import WOOD  # noqa: E402  the plain kinetic parts' spruce
from blocks import BRASS, DARKWOOD, IRON  # noqa: E402  the shared ramps
import joinery as jn  # noqa: E402  circles, boxes, the cherry ramp and the tracer

N = 16
C = 8.0
# The plain shaft's end grain (it's stripped oak), dark to light.
OAK = [jn.hexc(c) for c in ('#6e5230', '#8e6c40', '#a8865a', '#c2a271')]
FAST = jn.circle(3)    # the collar: [3, 3, 2], 6 px across
SLOW = jn.circle(5.5)  # the bearing boss: [5, 5, 5, 4, 3], 10 px across
DIRS = ('down', 'up', 'north', 'south', 'west', 'east')
TURN = {'north': (0, 0), 'east': (0, 90), 'south': (0, 180), 'west': (0, 270), 'down': (90, 0), 'up': (270, 0)}


def lit(x, y):
    """How much a pixel at (x, y) on a round boss faces the top left light, -1 to 1."""
    dx, dy = x + 0.5 - C, y + 0.5 - C
    r = math.hypot(dx, dy) or 1
    return -(dx + dy) / (r * math.sqrt(2))


def edge(rows, x, y):
    return not all(jn.inside(rows, x + a, y + b) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))


def shaft_end(img, joinery):
    """The shaft's 4 x 4 end in the middle, lit on its top and left: end grain round a heart."""
    ramp = DARKWOOD[1:] if joinery else OAK
    for y in range(6, 10):
        for x in range(6, 10):
            c = ramp[2]
            if x == 6 or y == 6:
                c = ramp[3]
            if x == 9 or y == 9:
                c = ramp[1]
            if (x, y) in ((7, 7), (8, 8)):
                c = ramp[1]  # the heart's rings
            jn.px_set(img, x, y, c)


def strips(img, ramp, seed):
    """Row 0 and column 0: the boss's edge, for its sides to read."""
    rnd = random.Random(seed)
    for i in range(N):
        jn.px_set(img, i, 0, ramp[2] if rnd.random() < 0.7 else ramp[1])
        jn.px_set(img, 0, i, ramp[2] if rnd.random() < 0.7 else ramp[1])


def fast_tex(joinery):
    """The fast end: a brass collar, bright on its top left, round the shaft's end."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y in range(N):
        for x in range(N):
            if not jn.inside(FAST, x, y):
                continue
            k = lit(x, y)
            c = BRASS[4] if k > 0.4 else BRASS[3] if k > -0.3 else BRASS[2]
            if edge(FAST, x, y) and k < -0.3:
                c = BRASS[1]
            jn.px_set(img, x, y, c)
    shaft_end(img, joinery)
    strips(img, BRASS[1:4], 81)
    return img


def slow_tex(joinery):
    """The slow end: a round bearing block (spruce, or cherry with an iron band), the shaft's end and
    four iron bolts round it, above, below and either side, each casting a shadow down and right."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    rnd = random.Random(82 + joinery)
    wood = jn.CHERRY if joinery else WOOD
    for y in range(N):
        for x in range(N):
            if not jn.inside(SLOW, x, y):
                continue
            k = lit(x, y)
            if edge(SLOW, x, y):
                if joinery:
                    c = IRON[3] if k > 0.4 else IRON[2] if k > -0.3 else IRON[1]  # the band
                else:
                    c = wood[4] if k > 0.4 else wood[3] if k > -0.3 else wood[1]  # the block's arris
            else:
                c = wood[3] if rnd.random() < 0.7 else wood[2]
                if (x == 10 and 6 <= y <= 10) or (y == 10 and 6 <= x <= 10):
                    c = wood[0] if joinery else wood[1]  # the shaft's shadow
            jn.px_set(img, x, y, c)
    for (ax, ay), (bx, by), (sx, sy) in ((((7, 4), (8, 4), (0, 1))), (((7, 11), (8, 11), (0, 1))),
                                       (((4, 7), (4, 8), (1, 0))), (((11, 7), (11, 8), (1, 0)))):
        jn.px_set(img, ax, ay, IRON[3])  # a bolt's head, lit on its top left
        jn.px_set(img, bx, by, IRON[2])
        jn.px_set(img, bx + sx, by + sy, wood[1])  # and its shadow
        if sx:
            jn.px_set(img, ax + 1, ay + 1, IRON[1])
        else:
            jn.px_set(img, bx + 1, by, wood[1])
    shaft_end(img, joinery)
    strips(img, (IRON if joinery else wood)[1:4], 83)
    return img


# ---- the model ----

def num(v):
    v = round(v, 4)
    return int(v) if float(v).is_integer() else v


def pos_uv(face, lo, hi):
    """Vanilla's default uv: where the face sits in the block."""
    (x1, y1, z1), (x2, y2, z2) = lo, hi
    return [num(t) for t in {
        'up': [x1, z1, x2, z2], 'down': [x1, 16 - z2, x2, 16 - z1],
        'north': [16 - x2, 16 - y2, 16 - x1, 16 - y1], 'south': [x1, 16 - y2, x2, 16 - y1],
        'west': [z1, 16 - y2, z2, 16 - y1], 'east': [16 - z2, 16 - y2, 16 - z1, 16 - y1],
    }[face]]


def model(joinery):
    els = []
    whole = [0, 0, 16, 16]
    # The shell's four long sides, grain along z (east and west turned a quarter).
    els.append(jn.el((0, 0, 0), (16, 16, 16), {
        'up': {'uv': whole, 'texture': '#side', 'cullface': 'up'},
        'down': {'uv': whole, 'texture': '#side', 'cullface': 'down'},
        'east': {'uv': whole, 'texture': '#side', 'rotation': 90, 'cullface': 'east'},
        'west': {'uv': whole, 'texture': '#side', 'rotation': 90, 'cullface': 'west'},
    }))
    for z0, z1, out in ((0, 1, 'north'), (15, 16, 'south')):
        # The frame: four bars flush with the block, their inner faces the panel's reveal.
        for lo, hi, reveal in (((0, 14, z0), (16, 16, z1), 'down'), ((0, 0, z0), (16, 2, z1), 'up'),
                               ((0, 2, z0), (2, 14, z1), 'east'), ((14, 2, z0), (16, 14, z1), 'west')):
            els.append(jn.el(lo, hi, {out: {'uv': pos_uv(out, lo, hi), 'texture': '#end', 'cullface': out},
                                      reveal: {'uv': pos_uv(reveal, lo, hi), 'texture': '#end'}}))
    # The sunk panel at each end.
    lo, hi = (2, 2, 1), (14, 14, 15)
    els.append(jn.el(lo, hi, {f: {'uv': pos_uv(f, lo, hi), 'texture': '#end'} for f in ('north', 'south')}))
    # The bosses, flush with the frame: the fast collar north, the slow boss south.
    for rows, z0, z1, out, tex in ((FAST, 0, 1, 'north', 'fast'), (SLOW, 15, 16, 'south', 'slow')):
        for x1, y1, x2, y2 in jn.boxes(rows):
            lo, hi = (x1, y1, z0), (x2, y2, z1)
            faces = {out: {'uv': pos_uv(out, lo, hi), 'texture': '#' + tex}}
            for f in ('up', 'down'):
                faces[f] = {'uv': [num(x1), 0, num(x2), 1], 'texture': '#' + tex}
            for f in ('east', 'west'):
                faces[f] = {'uv': [0, num(16 - y2), 1, num(16 - y1)], 'texture': '#' + tex}
            els.append(jn.el(lo, hi, faces))
    pre = 'joinery_' if joinery else ''
    tex = {
        'side': 'concord:block/joinery_step_up_gearbox_side' if joinery else 'concord:block/casing',  # kinetics.py's
        'end': 'concord:block/joinery_step_up_gearbox_end' if joinery else 'concord:block/casing',
        'fast': f'concord:block/{pre}step_up_gearbox_fast',
        'slow': f'concord:block/{pre}step_up_gearbox_slow',
        'particle': 'minecraft:block/dark_oak_planks' if joinery else 'concord:block/casing',
    }
    return {'textures': tex, 'elements': els}


def blockstate(name):
    v = {}
    for d in DIRS:
        x, y = TURN[d]
        e = {'model': 'concord:block/' + name}
        if x:
            e['x'] = x
        if y:
            e['y'] = y
        v['fast=' + d] = e
    return {'variants': v}


# ---- checks ----

def turn(x, y):
    """The blockstate's turn as vanilla bakes it (rotateYXZ(-y, -x, 0)): model to world."""
    return jn.roty(math.radians(-y)) @ jn.rotx(math.radians(-x))


def check(models):
    """Every fast value puts the collar on that face and the slow boss opposite; the bosses stay in
    the block."""
    import numpy as np
    normal = {'down': (0, -1, 0), 'up': (0, 1, 0), 'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0)}
    for d in DIRS:
        R = turn(*TURN[d])
        fast = R @ np.array((0, 0, -1.0))
        slow = R @ np.array((0, 0, 1.0))
        assert np.allclose(fast, normal[d]), (d, fast)
        assert np.allclose(slow, -np.array(normal[d])), (d, slow)
    for m in models:
        for e in m['elements']:
            assert all(0 <= v <= 16 for v in e['from'] + e['to']), e


# ---- the sheet ----

def main(out):
    os.makedirs(os.path.join(out, 'item'), exist_ok=True)
    os.makedirs(os.path.join(out, 'blockstates'), exist_ok=True)
    tex = {}
    for j in (False, True):
        pre = 'joinery_' if j else ''
        tex[pre + 'step_up_gearbox_fast'] = fast_tex(j)
        tex[pre + 'step_up_gearbox_slow'] = slow_tex(j)
    tex['joinery_step_up_gearbox_side'] = jn.gearbox(False, bearing=False)
    tex['joinery_step_up_gearbox_end'] = jn.gearbox(True, bearing=False)
    for k, img in tex.items():
        img.save(os.path.join(out, k + '.png'))
    models = {'step_up_gearbox': model(False), 'joinery_step_up_gearbox': model(True)}
    check(models.values())
    for k, m in models.items():
        with open(os.path.join(out, k + '.json'), 'w', newline='\n') as fh:
            fh.write(jn.dump(m).replace('{\n', '{\n  "parent": "minecraft:block/block",\n', 1))  # the item's display turns
        with open(os.path.join(out, 'item', k + '.json'), 'w', newline='\n') as fh:
            fh.write(json.dumps({'parent': 'concord:block/' + k}, indent=2) + '\n')
        with open(os.path.join(out, 'blockstates', k + '.json'), 'w', newline='\n') as fh:
            fh.write(json.dumps(blockstate(k), indent=2) + '\n')
    sheet(out, tex, models)


def sheet(out, tex, models):
    k = 8
    rows = [jn.labelled([t.resize((N * k, N * k), Image.NEAREST) for t in tex.values()])]
    try:
        import numpy as np
    except ImportError:
        np = None
    if np is not None:
        T = jn.resolver(tex)
        I = np.eye(3)
        gb = {False: jn.cube('concord:block/gearbox_side', 'concord:block/gearbox_end'),
              True: jn.cube('concord:block/joinery_gearbox_side', 'concord:block/joinery_gearbox_end')}
        for j in (False, True):
            m = models['joinery_step_up_gearbox' if j else 'step_up_gearbox']
            # The fast end (north) and the slow end (south), close; the gearbox it's made like beside.
            one = [jn.trace([(m, T, (0, 0, 0), I)], view=v, k=14) for v in ((-0.8, 0.9, -1), (0.8, 0.9, 1))]
            one.append(jn.trace([(gb[j], T, (0, 0, 0), I)], view=(-0.8, 0.9, -1), k=14))
            one.append(jn.trace([(m, T, (0, 0, 0), I)], view=(0, 0, -1), k=10))
            one.append(jn.trace([(m, T, (0, 0, 0), I)], view=(0, 0, 1), k=10))
            rows.append(jn.labelled(one, gap=16))
        # Every blockstate, each seen from the same corner (above, north west) and from below (south east).
        for v in ((-1, 1.1, -0.8), (1, -1.1, 0.8)):
            turned = [jn.trace([(models['step_up_gearbox'], T, (0, 0, 0), turn(*TURN[d]))], view=v, k=7) for d in DIRS]
            rows.append(jn.labelled(turned, gap=16))
        # In a line along x: shaft, step-up (fast east), shaft, as KineticRenderer turns the shafts.
        ax = jn.rotz(-math.pi / 2)
        shaft = jn.plain_rotor('shaft_rotor')
        line = [(shaft, T, (0, 0, 0), ax), (models['step_up_gearbox'], T, (16, 0, 0), turn(*TURN['east'])), (shaft, T, (32, 0, 0), ax)]
        js = jn.plain_rotor('joinery_shaft_rotor')
        line += [(js, T, (0, 0, 24), ax), (models['joinery_step_up_gearbox'], T, (16, 0, 24), turn(*TURN['west'])), (js, T, (32, 0, 24), ax)]
        rows.append(jn.trace(line, view=(0.5, 0.8, -1), k=8))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_step_up_gearbox.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
