"""The large rope pulley, plain and joinery: the rope pulley at twice the size (the rope runs 13 px out
rather than 6.5), filling the 3 x 3 in its plane as the large cogwheel does.

python tools/textures/large_pulley.py <dir>   (from the repo root) writes
  large_rope_pulley_face.png, _side.png, _groove.png                    (block: the plain rotor, 32 x 32)
  joinery_large_rope_pulley_face.png, _side.png, _groove.png            (block: the joinery rotor, 32 x 32)
  large_rope_pulley_rotor.json, joinery_large_rope_pulley_rotor.json    (the rotors' models)
  large_rope_pulley.json, joinery_large_rope_pulley.json                (block models: the rotor, for particles)
  blockstates/*.json, item/*.json                                       (blockstates and item models)
  large_rope_pulley_item.png, joinery_large_rope_pulley_item.png        (icons: copy without _item)
  _large_pulley.png                                                     (8x sheet, needs numpy)
Copy the block PNGs to textures/block, the icons to textures/item, the models to models/block and
models/item, the blockstates to blockstates.

Built along Y like the small pulley (rope_drive.py) and turned by KineticRenderer: a disc 28 px across
and 4 px thick (y 6 to 10), a V groove 2 px deep in its middle 2 px (so the rope, 1.6 px thick at 13 px
out, sits in it as on the small one), a round hub 8 px across standing 1 px proud of each face, and the
shaft through it. Its textures are 32 x 32 at one texel a pixel, covering x and z from -8 to 24: the
face is the wheel from above, and the side's rows are heights as the small one's (16 - y: rows 6 and 9
the flanges' rims, 7 and 8 the groove, 5 and 10 the hub), its columns where the face sits along x or z.
The plain wheel has eight spokes painted on, the joinery one dark oak with 2 px clasp arms 0.5 px proud
in a # round its iron-banded hub, eight arm ends to the rim. No light from one side on either.
"""
import json
import math
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gears import WOOD, EDGE  # noqa: E402  the plain kinetic parts' spruce
from blocks import DARKWOOD, IRON  # noqa: E402  the shared ramps
import joinery as jn  # noqa: E402  circles, boxes, the joinery shaft and the tracer
import rope_drive as rd  # noqa: E402  erode

N = 16
S = 32   # the textures' span
O = -8   # and where they start, in block pixels
C = 8.0
RIM = jn.circle(14)                     # the flanges, 28 px across
GROOVE = rd.erode(rd.erode(RIM))        # the groove's bottom, 2 px in
FELLOE = rd.erode(rd.erode(GROOVE))     # where the rim's face ends and the spokes start
HUB = jn.circle(4)                      # [4, 4, 3, 2], 8 px across
ARM = (2, 4)                            # the joinery clasp arms: 2 to 4 px either side of the middle
ROPE = 13                               # where the rope runs, px out


def inside(rows, x, z):
    return jn.inside(rows, x, z)


# ---- textures ----

def part(x, z, joinery):
    """What the face shows at block pixel (x, z), seen from above."""
    if not inside(RIM, x, z):
        return None
    if not inside(GROOVE, x, z):
        return 'lip'
    if not inside(FELLOE, x, z):
        return 'rim'
    dx, dz = x + 0.5 - C, z + 0.5 - C
    ax, az = abs(dx), abs(dz)
    if ax < 2 and az < 2:
        return 'shaft'
    if inside(HUB, x, z):
        return 'hub'
    if joinery:
        a0, a1 = ARM
        if a0 <= az < a1 or a0 <= ax < a1:
            return 'arm'
        return 'open'
    # Eight spokes, along the axes and the diagonals, about 2 px wide.
    if ax < 1 or az < 1 or abs(ax - az) < 1.5:  # a diagonal three pixels across is as wide as two square on
        return 'spoke'
    return 'open'


def face(joinery, seed):
    img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    rnd = random.Random(seed)
    wood = DARKWOOD if joinery else WOOD
    grid = {(x, z): part(x, z, joinery) for z in range(O, O + S) for x in range(O, O + S)}
    for (x, z), w in grid.items():
        if w is None:
            continue
        dx, dz = x + 0.5 - C, z + 0.5 - C
        n = [grid.get((x + a, z + b)) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))]
        if w == 'lip':
            c = wood[4] if rnd.random() < 0.55 else wood[3]
        elif w == 'rim':
            # Felloes: eight, their joints between the spokes (or the arms' ends).
            ang = math.atan2(dz, dx) / (2 * math.pi) * 8 + 0.5
            joint = abs(ang - round(ang)) * 2 * math.pi * math.hypot(dx, dz) / 8 < 0.55
            if joinery:
                c = wood[1] if joint else wood[2] if rnd.random() < 0.7 else wood[3]  # darker than the arms
            else:
                c = wood[1] if joint else wood[3] if rnd.random() < 0.7 else wood[2]
        elif w == 'shaft':
            c = wood[2]  # hidden under the shaft
        elif w == 'hub':
            out = 'hub' not in n or any(m not in ('hub', 'shaft') for m in n)
            if joinery:
                c = IRON[3] if (dx == 0.5 or dz == 0.5) and out else IRON[2] if not out else IRON[1]  # rivets on the axes
            else:
                c = IRON[1] if out else IRON[2]  # the band, its rim darker
        elif w == 'arm':
            c = DARKWOOD[4] if rnd.random() < 0.85 else DARKWOOD[3]
        elif w == 'spoke':
            c = wood[3] if rnd.random() < 0.6 else wood[2]
        else:
            c = wood[0]
            if any(m in ('rim',) for m in n) and not joinery:
                c = EDGE  # in the rim's shadow
            if joinery and any(m in ('arm', 'rim') for m in n):
                c = EDGE
        jn.px_set(img, x - O, z - O, c)
    return img


def side(joinery, seed):
    """Rows are heights (16 - y), columns run along the face: rows 6 and 9 the flanges, 7 and 8 the
    groove, 5 and 10 the hub's band; the rest never shows."""
    img = Image.new('RGBA', (S, S))
    rnd = random.Random(seed)
    wood = DARKWOOD if joinery else WOOD
    for v in range(S):
        for u in range(S):
            if v in (6, 9):
                c = wood[4] if rnd.random() < 0.6 else wood[3]
                if u % 8 == 5:
                    c = wood[2]  # a joint between felloes
            elif v == 7:
                c = (wood[0] if joinery else EDGE) if rnd.random() < 0.8 else (wood[1] if joinery else wood[0])  # deep in the V
            elif v == 8:
                c = wood[1] if rnd.random() < 0.75 else wood[2 if joinery else 0]
            elif v in (5, 10):
                if joinery:
                    c = IRON[3] if u % 5 == 2 else IRON[2]
                else:
                    c = IRON[1] if u % 4 else IRON[0]
            else:
                c = wood[2]
            jn.px_set(img, u, v, c)
    return img


def groove(joinery, seed):
    img = Image.new('RGBA', (S, S))
    rnd = random.Random(seed)
    wood = DARKWOOD if joinery else WOOD
    for v in range(S):
        for u in range(S):
            jn.px_set(img, u, v, wood[1] if rnd.random() < 0.7 else (wood[2] if joinery else wood[0]))
    return img


# ---- the model ----

def uv(face_name, lo, hi):
    """A face's uv in a 32 x 32 texture covering -8 to 24, one texel a pixel; on the sides v is 16 - y."""
    k = 16 / S
    U = lambda c: (c - O) * k
    F = lambda c: (O + S - c) * k
    (x1, y1, z1), (x2, y2, z2) = lo, hi
    vy = [(16 - y2) * k, (16 - y1) * k]
    return [jn.num(t) for t in {
        'up': [U(x1), U(z1), U(x2), U(z2)], 'down': [U(x1), F(z2), U(x2), F(z1)],
        'north': [F(x2), vy[0], F(x1), vy[1]], 'south': [U(x1), vy[0], U(x2), vy[1]],
        'west': [U(z1), vy[0], U(z2), vy[1]], 'east': [F(z2), vy[0], F(z1), vy[1]],
    }[face_name]]


def rotor(joinery):
    pre = 'joinery_' if joinery else ''
    if joinery:
        elements = jn.shaft_elements()
    else:
        sides4 = {s: {'uv': [0, 0, 16, 16], 'texture': '#axle'} for s in jn.SIDES}
        elements = [jn.el((6, 0, 6), (10, 16, 10), {**sides4, 'up': {'uv': [0, 0, 16, 16], 'texture': '#end'},
                                                     'down': {'uv': [0, 0, 16, 16], 'texture': '#end'}})]

    def box(lo, hi, faces, small=False):
        f = {}
        for name, t in faces.items():
            f[name] = {'uv': jn.box_uv(name, lo, hi) if small else uv(name, lo, hi), 'texture': '#' + t}
        elements.append(jn.el(lo, hi, f))
    sides = {s: 'side' for s in jn.SIDES}
    for y0, y1, outer, inner in ((6, 7, 'down', 'up'), (9, 10, 'up', 'down')):  # the two flanges
        for x1, z1, x2, z2 in jn.boxes(RIM):
            box((x1, y0, z1), (x2, y1, z2), {**sides, outer: 'face', inner: 'groove'})
    for x1, z1, x2, z2 in jn.boxes(GROOVE):  # the groove's bottom
        box((x1, 7, z1), (x2, 9, z2), sides)
    for x1, z1, x2, z2 in jn.boxes(HUB):  # the hub, 1 px proud of each face
        box((x1, 5, z1), (x2, 11, z2), {**sides, 'up': 'face', 'down': 'face'})
    if joinery:
        # The clasp arms, a row at a time from the hub out to the rim's inside, 0.5 px proud.
        a0, a1 = ARM
        for i in range(a0, a1):
            reach = FELLOE[i]
            hub = HUB[i] if i < len(HUB) else 0
            spans = [(C - reach, C - hub), (C + hub, C + reach)] if hub else [(C - reach, C + reach)]
            for s0, s1 in spans:
                for t0 in (C - i - 1, C + i):
                    for lo, hi in (((s0, 5.5, t0), (s1, 10.5, t0 + 1)), ((t0, 5.5, s0), (t0 + 1, 10.5, s1))):
                        f = {'up': {'uv': uv('up', lo, hi), 'texture': '#face'},
                             'down': {'uv': uv('down', lo, hi), 'texture': '#face'}}
                        for s in jn.SIDES:  # joinery_cog_side's rows 5 to 10, as long as the face
                            w = hi[0] - lo[0] if s in ('north', 'south') else hi[2] - lo[2]
                            f[s] = {'uv': [0, 5.5, jn.num(w), 10.5], 'texture': '#arm'}
                        elements.append(jn.el(lo, hi, f))
    tex = {
        'face': f'concord:block/{pre}large_rope_pulley_face',
        'side': f'concord:block/{pre}large_rope_pulley_side',
        'groove': f'concord:block/{pre}large_rope_pulley_groove',
    }
    if joinery:
        tex = {'axle': 'minecraft:block/stripped_dark_oak_log', 'end': 'minecraft:block/stripped_dark_oak_log_top',
               'hoop': 'concord:block/joinery_hoop', **tex, 'arm': 'concord:block/joinery_cog_side',
               'particle': 'minecraft:block/dark_oak_planks'}
    else:
        tex = {'axle': 'minecraft:block/stripped_oak_log', 'end': 'minecraft:block/stripped_oak_log_top', **tex,
               'particle': 'concord:block/large_rope_pulley_face'}
    return {'textures': tex, 'elements': elements}


def blockstate(name):
    """As rope_pulley's: every axis, rope end and joined to the one model (the rotor's drawn turning)."""
    v = {}
    for axis in ('x', 'y', 'z'):
        for joined in ('false', 'true'):
            for r in ('none', 'owner', 'far'):
                v[f'axis={axis},joined={joined},rope={r}'] = {'model': 'concord:block/' + name}
    return {'variants': v}


# ---- item icons ----

def icon(joinery):
    """The wheel face on, filling the slot (the small pulley's icon is 14 px): an outlined rim, eight
    spokes or the # of clasp arms, the hub and the shaft's end, lit from the top left."""
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    rim, groove_r, felloe, hub = jn.circle(8), jn.circle(7), jn.circle(5.6), jn.circle(2.6)
    wood = DARKWOOD if joinery else WOOD
    for y in range(N):
        for x in range(N):
            if not inside(rim, x, y):
                continue
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            lit = -(dx + dy) / (r * math.sqrt(2))
            ax, ay = abs(dx), abs(dy)
            if not inside(groove_r, x, y):
                col = EDGE
            elif not inside(felloe, x, y):
                col = wood[(2 if joinery else 3) + (lit > 0.3) - (lit < -0.4)]
            elif ax < 1 and ay < 1:
                col = wood[4] if dx < 0 and dy < 0 else wood[3] if dx < 0 or dy < 0 else wood[2]  # the shaft's end
            elif inside(hub, x, y):
                col = IRON[3] if lit > 0.3 else IRON[2] if lit > -0.4 else IRON[1]
            elif (1 <= ax < 2 or 1 <= ay < 2) if joinery else (ax < 1 or ay < 1 or abs(ax - ay) < 1):
                col = DARKWOOD[4] if joinery and lit > -0.2 else wood[3] if lit > -0.1 else wood[2]
            else:
                col = EDGE if lit > 0 else wood[0]
            img.putpixel((x, y), col + (255,))
    return img


# ---- main and the sheet ----

def main(out):
    os.makedirs(os.path.join(out, 'item'), exist_ok=True)
    os.makedirs(os.path.join(out, 'blockstates'), exist_ok=True)
    tex, models, icons = {}, {}, {}
    for j in (False, True):
        pre = 'joinery_' if j else ''
        tex[pre + 'large_rope_pulley_face'] = face(j, 91 + 10 * j)
        tex[pre + 'large_rope_pulley_side'] = side(j, 92 + 10 * j)
        tex[pre + 'large_rope_pulley_groove'] = groove(j, 93 + 10 * j)
        models[pre + 'large_rope_pulley_rotor'] = rotor(j)
        icons[pre + 'large_rope_pulley'] = icon(j)
    check(models)
    for k, img in tex.items():
        img.save(os.path.join(out, k + '.png'))
    for k, img in icons.items():
        img.save(os.path.join(out, k + '_item.png'))
    for k, m in models.items():
        with open(os.path.join(out, k + '.json'), 'w', newline='\n') as fh:
            fh.write(jn.dump(m))
    for k in icons:
        with open(os.path.join(out, k + '.json'), 'w', newline='\n') as fh:
            fh.write(json.dumps({'parent': f'concord:block/{k}_rotor'}, indent=2) + '\n')
        with open(os.path.join(out, 'item', k + '.json'), 'w', newline='\n') as fh:
            fh.write(json.dumps({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/' + k}}, indent=2) + '\n')
        with open(os.path.join(out, 'blockstates', k + '.json'), 'w', newline='\n') as fh:
            fh.write(json.dumps(blockstate(k), indent=2) + '\n')
    sheet(out, tex, icons, models)


def check(models):
    """The rope (1.6 px thick, 13 px out) lies between the groove's bottom and the rims, and every uv
    stays in its texture."""
    assert GROOVE[0] <= ROPE - 0.8 and ROPE + 0.8 <= RIM[0], (GROOVE[0], RIM[0])
    for m in models.values():
        for e in m['elements']:
            for f in e['faces'].values():
                assert all(0 <= t <= 16 for t in f['uv']), (e, f)
            assert all(-16 <= v <= 32 for v in e['from'] + e['to']), e


def sheet(out, tex, icons, models):
    k = 6
    flat = [t.resize((S * k, S * k), Image.NEAREST) for t in tex.values()]
    plain_icons = [Image.open(os.path.join(jn.ASSETS, 'textures', 'item', n + '.png')).convert('RGBA')
                   for n in ('rope_pulley', 'joinery_rope_pulley')]
    ic = [plain_icons[0], icons['large_rope_pulley'], plain_icons[1], icons['joinery_large_rope_pulley']]
    rows = [jn.labelled(flat[:3]), jn.labelled(flat[3:]), jn.labelled([i.resize((N * 8, N * 8), Image.NEAREST) for i in ic])]
    try:
        import numpy as np
    except ImportError:
        np = None
    if np is not None:
        T = jn.resolver(tex)
        I = np.eye(3)
        small = {False: jn.plain_rotor('rope_pulley_rotor'), True: jn.plain_rotor('joinery_rope_pulley_rotor')}
        for j in (False, True):
            m = models['joinery_large_rope_pulley_rotor' if j else 'large_rope_pulley_rotor']
            views = [jn.trace([(m, T, (0, 0, 0), I)], view=v, k=8) for v in ((1, 1.1, -1), (0.3, 3.0, -0.4), (1, 0.05, 0.02))]
            views.append(jn.trace([(small[j], T, (0, 0, 0), I)], view=(1, 1.1, -1), k=8))
            rows.append(jn.labelled([v.crop(v.getbbox()) for v in views], gap=16))
        # Turned along x as KineticRenderer does, with a stand-in rope 13 px out, beside a small pulley
        # and its rope 6.5 px out, to see each sit in its groove.
        ax = jn.rotz(-math.pi / 2)
        rope = {'textures': {'r': 'concord:entity/rope'}, 'elements': [jn.el((C + ROPE - 0.8, 7.2, -12), (C + ROPE + 0.8, 8.8, 28),
                {f: {'uv': [0, 0, 16, 16], 'texture': '#r'} for f in ('up', 'east', 'west', 'north', 'south')})]}
        srope = {'textures': {'r': 'concord:entity/rope'}, 'elements': [jn.el((C + 5.7, 7.2, -4), (C + 7.3, 8.8, 20),
                 {f: {'uv': [0, 0, 16, 16], 'texture': '#r'} for f in ('up', 'east', 'west', 'north', 'south')})]}
        both = []
        for j in (False, True):
            m = models['joinery_large_rope_pulley_rotor' if j else 'large_rope_pulley_rotor']
            scene = [(m, T, (0, 0, 0), ax), (rope, T, (0, 0, 0), ax), (small[j], T, (0, 0, 40), ax), (srope, T, (0, 0, 40), ax)]
            both.append(jn.trace(scene, view=(0.8, 0.7, -1), k=6))
            both.append(jn.trace(scene, view=(1, 0.02, 0.01), k=6))
        rows.append(jn.labelled([v.crop(v.getbbox()) for v in both], gap=16))
    W = max(r.width for r in rows) + 16
    H = sum(r.height for r in rows) + 8 * (len(rows) + 1)
    im = Image.new('RGBA', (W, H), (0x8b, 0x8b, 0x8b, 255))
    y = 8
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + 8
    im.save(os.path.join(out, '_large_pulley.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
