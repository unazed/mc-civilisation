"""Barrels: the empty barrel and one full of each liquid (item icons), and the barrel stand (a block).

python tools/textures/barrel.py <dir>   writes
  textures/item/barrel.png, textures/item/<liquid>_barrel.png       (one per line of LIQUIDS)
  textures/block/barrel_stand_head.png, _staves_side.png, _staves_top.png, _staves_bottom.png,
    _cradle.png, _cradle_end.png, _brass.png, _mark_in.png, _mark_out.png
  models/item/barrel.json, models/item/<liquid>_barrel.json         (item/generated)
  models/block/barrel_stand.json, barrel_stand_emptying.json, models/item/barrel_stand.json
  blockstates/barrel_stand.json
  _barrel.png                                                         (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

The icons are a 150 L oak barrel standing, seen a little from above, drawn by casting a ray per pixel at a
solid of revolution (bulged staves, a head sunk inside its chime) and putting each hit on a short ramp:
oak staves (blocks.py's WOOD), each its own tone, two dark iron hoops (pump.py's iron). The empty barrel's
bunghole is open; a full one is bunged and painted with a band round its bilge in its liquid's colour. A
new liquid is one line of LIQUIDS.

The stand is built facing north (the side its store is on): a barrel lying along z, its back head to the
north and a brass tap low on its front head, on two dark oak saddles (blocks.py's DARKWOOD) with chocks.
The barrel's round is stepped boxes; every face reads its texture by where it sits (engine.py's pos_uv),
so the textures are views of the block. The front saddle carries a painted arrow under the tap: green
pointing up into the barrel while filling (the pipes are its inlet), orange pointing down out of it while
emptying (its outlet), the pump's colours and meaning. barrel_stand_emptying is the same model with the
other mark. The blockstate turns north to `facing` by y: it faces only round (its store beside it, never
above or below; on end the stepped round showed gaps). The item is the block turned half round in the gui, so the tap shows.
check() asserts the back head meets `facing` in all eight states, the marks' colours, that every texture the
model names is written, and that the icons keep clear of the slot's edge and of green and orange.
"""
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from blocks import R, hexc, WOOD, DARKWOOD  # noqa: E402  the oak and dark oak ramps
from pump import IRON, BRASS, IN, IN_D, OUT, OUT_D  # noqa: E402  iron, brass, the inlet and outlet colours
import engine as en  # noqa: E402  models, uvs, json, turns

N = 16

# Each liquid that goes in a barrel, and its paint: shadow, mid, lit.
LIQUIDS = {
    'water': R('#24497a', '#3a6aa4', '#6a98c8'),
    'tar': R('#0e0c0c', '#1e1a1a', '#5a5a62'),            # near black, a cold grey sheen
    'light_oil': R('#a89850', '#dccc84', '#f4ecb8'),       # pale straw
    'carbolic_oil': R('#8a5a18', '#c08a30', '#dcb060'),    # amber
    'creosote': R('#3e1610', '#6a2a1c', '#8e4430'),        # dark brown-red
    'anthracene_oil': R('#363618', '#5a5828', '#7c7a42'),  # greenish brown
}

OAK = WOOD + [hexc('#a27c4a')]  # blocks.py's oak and a lit tone for the staves' bright side
HOLE = hexc('#120c08')
L = (-0.55, 0.65, 0.52)  # the light: from the top left and toward the viewer (x right, y up, z out)


def norm(v):
    n = math.sqrt(sum(a * a for a in v)) or 1.0
    return tuple(a / n for a in v)


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


# ---- the icons ----

H = 12.0      # the barrel's height
R_END = 4.1   # its radius at the heads
R_MID = 5.3   # and at the bilge
CHIME = 0.9   # the stave ends standing round the head
SINK = 0.7    # how far the head is sunk inside them
TILT = math.radians(30)  # how far the view looks down
STAVES = 12
HOOPS = ((2.2, 3.4), (8.6, 9.8))  # heights
BAND = (5.2, 6.8)                 # the paint round the bilge
BUNG = (1.3, -1.3, 0.75)          # on the head: x, z (toward the viewer) and radius
LIFT = 0.15                       # the barrel's middle above the slot's middle, in px


def radius(h):
    t = (h - H / 2) / (H / 2)
    return R_END + (R_MID - R_END) * (1 - t * t)


def slope(h):
    t = (h - H / 2) / (H / 2)
    return -(R_MID - R_END) * 2 * t / (H / 2)


def cast():
    """One ray per pixel: what it hits, its normal and where. A dict (x, y) -> (part, normal, point)."""
    import numpy as np
    d = np.array((0, -math.sin(TILT), -math.cos(TILT)))
    up = np.array((0, math.cos(TILT), -math.sin(TILT)))
    centre = np.array((0, H / 2, 0))
    ys, xs = np.mgrid[0:N, 0:N]
    sx = xs + 0.5 - 8
    sy = 8 - (ys + 0.5) - LIFT
    o = centre + sx[..., None] * np.array((1, 0, 0)) + sy[..., None] * up - 30 * d

    def solid(p):
        rho = np.hypot(p[..., 0], p[..., 2])
        h = p[..., 1]
        top = np.where(rho > R_END - CHIME, H, H - SINK)
        return (h >= 0) & (h <= top) & (rho <= radius(np.clip(h, 0, H)))

    step = 0.01
    hit = np.zeros((N, N), bool)
    at = np.zeros((N, N, 3))
    before = np.zeros((N, N, 3))
    for i in range(int(60 / step)):
        p = o + (i * step) * d
        new = solid(p) & ~hit
        at[new] = p[new]
        before[new] = (o + ((i - 1) * step) * d)[new]
        hit |= new
    out = {}
    for y in range(N):
        for x in range(N):
            if not hit[y, x]:
                continue
            p, q = at[y, x], before[y, x]
            rho = math.hypot(p[0], p[2])
            rq = math.hypot(q[0], q[2])
            if q[1] > H - SINK - 1e-3 and q[1] > p[1] and rho > R_END - CHIME and rq <= R_END - CHIME and p[1] < H:
                part, n = 'wall', (-p[0] / rho, 0, -p[2] / rho)  # the chime's inside, facing in
            elif q[1] > p[1] and q[1] >= (H if rq > R_END - CHIME else H - SINK) - 1e-3 and rq <= radius(min(H, q[1])):
                part, n = ('chime' if rho > R_END - CHIME else 'head'), (0, 1, 0)
            else:
                part, n = 'side', norm((p[0] / rho, -slope(p[1]), p[2] / rho))
            out[(x, y)] = (part, n, tuple(p))
    return out


def stave(p):
    a = math.atan2(p[0], p[2]) + math.pi / STAVES  # a stave straight on to the viewer
    return int(math.floor(a / (2 * math.pi / STAVES))) % STAVES


def icon(paint=None):
    """The barrel standing: paint None is the empty one (bunghole open), else the liquid's ramp (bunged,
    the band painted)."""
    hits = ICON_HITS
    tones = [random.Random(f'stave {i}').choice((0, 0, 1, -1)) for i in range(STAVES)]
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = {}
    for (x, y), (part, n, p) in hits.items():
        v = dot(n, norm(L))
        if part == 'side':
            h = p[1]
            k = 1 if v < -0.05 else 2 if v < 0.3 else 3 if v < 0.62 else 4
            hoop = next((b for a, b in HOOPS if a <= h < b), None)
            if hoop:
                kh = 1 if v < -0.05 else 2 if v < 0.45 else 3
                if hoop - h < 0.5:
                    kh += 1  # the hoop's top edge catches the light
                px[(x, y)] = IRON[kh]
                continue
            if paint and BAND[0] <= h < BAND[1]:
                px[(x, y)] = paint[0 if k <= 1 else 1 if k <= 3 else 2]
                continue
            k = max(1, min(5, k + tones[stave(p)]))
            px[(x, y)] = OAK[k]
        elif part == 'chime':
            px[(x, y)] = OAK[5]  # the stave ends, lit, ringing the head
        elif part == 'wall':
            px[(x, y)] = OAK[1]  # the chime's inside, in shadow
        else:
            bx, bz, br = BUNG
            if math.hypot(p[0] - bx, p[2] - bz) < br:
                px[(x, y)] = OAK[5] if paint else HOLE
            else:
                px[(x, y)] = OAK[2]  # the head, sunk inside the ring
    # the far rim is thinner than a pixel from here: the top pixel of each column of the wall stands for it
    for (x, y), (part, n, p) in hits.items():
        if part == 'wall' and (x, y - 1) not in hits:
            px[(x, y)] = OAK[5]
    # stave joints: where the stave changes along a row of the side, the right hand one starts dark
    for (x, y), (part, n, p) in hits.items():
        left = hits.get((x - 1, y))
        if part == 'side' and left and left[0] == 'side' and stave(left[2]) != stave(p) and px[(x, y)] in OAK:
            px[(x, y)] = OAK[max(0, OAK.index(px[(x, y)]) - 2)]
    # the head's boards: one seam across it
    for (x, y), (part, n, p) in hits.items():
        if part == 'head' and abs(p[0] + 0.6) < 0.5 and px[(x, y)] == OAK[2]:
            px[(x, y)] = OAK[1]
    # the outline: edge pixels two steps darker on the right and below, one on the left and above
    for (x, y) in list(px):
        for dx, dy, by in ((1, 0, 2), (0, 1, 2), (-1, 0, 1), (0, -1, 1)):
            if (x + dx, y + dy) not in px:
                c = px[(x, y)]
                ramp = next((r for r in (OAK, IRON, paint or []) if c in r), None)
                if ramp:
                    px[(x, y)] = ramp[max(0, ramp.index(c) - by)]
                break
    for (x, y), c in px.items():
        im.putpixel((x, y), c + (255,))
    return im


ICON_HITS = None


def icons():
    global ICON_HITS
    ICON_HITS = cast()
    out = {'barrel': icon()}
    for name, ramp in LIQUIDS.items():
        out[f'{name}_barrel'] = icon(ramp)
    return out


# ---- the stand: geometry, as built facing north (its store), the tap south ----

# The barrel's round, as stepped boxes in x and y that never overlap: the core and four strips.
ROUND = [((2, 8), (14, 12)), ((3, 6), (13, 8)), ((3, 12), (13, 14)), ((4, 5), (12, 6)), ((4, 14), (12, 15)),
         ((6, 4), (10, 5)), ((6, 15), (10, 16))]
BARREL_Z = (1, 15)
STAND_HOOPS = ((3, 5), (11, 13))  # z
STAND_BUNG = (7, 7)               # on the barrel's top: x, z of its top left texel
SADDLES = ((2, 4), (12, 14))      # z
SADDLE_TOP = 4
# The chocks on each saddle, in x and y, stepped up round the barrel's bottom quarter.
CHOCKS = [('chock', (1, 4), (4, 6)), ('chock', (1, 6), (3, 8)), ('chock foot', (4, 4), (6, 5)),
          ('chock', (12, 4), (15, 6)), ('chock', (13, 6), (15, 8)), ('chock foot', (10, 4), (12, 5))]
TAP = [('tap', (7, 5, 15), (9, 8, 16)), ('spout', (7.5, 4, 15), (8.5, 5, 16)),
       ('key', (6.5, 8.5, 15.25), (9.5, 9.5, 15.75)), ('key stem', (7.5, 8, 15.25), (8.5, 8.5, 15.75))]
ARROW = (4, 12)  # the mark's columns on the front saddle, rows 12 to 15


def in_round(x, y):
    return any(lo[0] <= x < hi[0] and lo[1] <= y < hi[1] for lo, hi in ROUND)


def grid(c=(0, 0, 0, 0)):
    return [[c] * N for _ in range(N)]


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            c = px[y][x]
            im.putpixel((x, y), c if len(c) == 4 else c + (255,))
    return im


def head():
    """The barrel's end seen from outside (u = x, v = 16 - y): a ring of stave ends round a head of three
    boards, sunk, so the ring shades it along the top and left and a lip catches the light bottom right;
    a damp stain round the tap."""
    rnd = random.Random(21)
    px = grid(OAK[2])
    for v in range(N):
        for u in range(N):
            x, y = u + 0.5, 16 - v - 0.5
            if not in_round(x, y):
                continue
            edge = [not in_round(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))]
            if any(edge):
                k = 4 if (edge[1] or edge[2]) else 3  # the ring of stave ends: lit on its top and left
                if rnd.random() < 0.15:
                    k -= 1
                px[v][u] = OAK[k]
                continue
            k = 2
            if rnd.random() < 0.15:
                k += rnd.choice((-1, 1))
            if u in (6, 10):
                k = 1  # a seam between boards
            inner = [not in_round(x + dx, y + dy) for dx, dy in ((-2, 0), (0, 2))]
            if any(inner):
                k = 0 if k == 1 else 1  # in the ring's shadow, top and left
            px[v][u] = OAK[k]
    return image(px)


def staves_side():
    """The barrel from the side (u = z, v = 16 - y): staves along it, each its own tone, the round lit at
    the top and dark below; a hoop near each end (lit on the edge toward the light)."""
    rnd = random.Random(33)
    joints = {2, 5, 8, 11}  # rows a stave starts on
    px = grid(OAK[2])
    for v in range(N):
        base = 4 if v < 2 else 3 if v < 6 else 2 if v < 9 else 1
        tone = random.Random(f'side {v // 3}').choice((0, 0, 1, -1))
        for u in range(N):
            k = base + tone
            r = rnd.random()
            if r < 0.12:
                k -= 1
            elif r < 0.18:
                k += 1
            if v in joints:
                k = base - 2
            k = max(k, base - 1, 1) if v not in joints else k
            if u in (BARREL_Z[0], BARREL_Z[1] - 1):
                k -= 1  # the chime, end on
            px[v][u] = OAK[max(0, min(5, k))]
            for a, b in STAND_HOOPS:
                if a <= u < b:
                    px[v][u] = IRON[max(0, min(3, base - 1 + (1 if u == a else 0)))]
    return image(px)


def staves_top(bung=True):
    """The barrel from above (u = x, v = z): staves along z, the middle ones lit, falling away to the sides;
    the hoops across; on top a bung in its hole (left out underneath)."""
    rnd = random.Random(44 if bung else 45)
    stave_cols = {2: 0, 3: 1, 4: 1, 5: 2, 6: 2, 7: 2, 8: 3, 9: 3, 10: 3, 11: 4, 12: 4, 13: 5}
    base_of = {2: 1, 3: 2, 4: 2, 5: 3, 6: 4, 7: 4, 8: 4, 9: 4, 10: 3, 11: 3, 12: 2, 13: 1}
    px = grid(OAK[2])
    for v in range(N):
        for u in range(N):
            s = stave_cols.get(u, 0)
            base = base_of.get(u, 2)
            k = base + random.Random(f'top {s}').choice((0, 0, 1, -1))
            r = rnd.random()
            if r < 0.12:
                k -= 1
            elif r < 0.18:
                k += 1
            k = max(k, base - 1, 1)
            if u in (5, 8, 11):
                k = base - 2  # a joint
            if v in (BARREL_Z[0], BARREL_Z[1] - 1):
                k -= 1
            px[v][u] = OAK[max(0, min(5, k))]
            for a, b in STAND_HOOPS:
                if a <= v < b:
                    px[v][u] = IRON[max(0, min(3, base - 1 + (1 if v == a else 0)))]
    if bung:
        bx, bz = STAND_BUNG
        for du in range(-1, 3):
            for dv in range(-1, 3):
                if du in (-1, 2) and dv in (-1, 2):
                    continue
                px[bz + dv][bx + du] = OAK[1] if du < 1 or dv < 1 else OAK[0]  # the hole round the plug
        for (du, dv), c in {(0, 0): OAK[5], (1, 0): OAK[5], (0, 1): OAK[4], (1, 1): OAK[3]}.items():
            px[bz + dv][bx + du] = c
    return image(px)


def cradle(seed=55):
    """Dark oak boards with the grain along x (u = x, v = 16 - y, or z from above): streaks of one tone
    running a few texels."""
    rnd = random.Random(seed)
    px = grid(DARKWOOD[2])
    for v in range(N):
        row = 2 + random.Random(f'cradle {v}').choice((0, 0, 1, -1))
        for u in range(N):
            px[v][u] = DARKWOOD[max(0, min(4, row))]
        for _ in range(2):
            u0 = rnd.randrange(N)
            c = DARKWOOD[max(0, min(4, row + rnd.choice((-1, 1))))]
            for u in range(u0, u0 + rnd.randint(2, 5)):
                px[v][u % N] = c
    return px


def cradle_end():
    """The saddles' ends: end grain, darker, a lit top edge."""
    rnd = random.Random(66)
    px = grid()
    for v in range(N):
        for u in range(N):
            px[v][u] = DARKWOOD[1] if rnd.random() < 0.7 else DARKWOOD[rnd.choice((0, 2))]
    return image(px)


def mark(filling):
    """The front saddle's face with the arrow under the tap: green and up into the barrel while filling,
    orange and down out of it while emptying."""
    px = cradle()
    c, d = (IN, IN_D) if filling else (OUT, OUT_D)
    a, b = ARROW
    m = (a + b) // 2  # the arrow's middle line, between two columns
    halves = [1, 2, 3, 4] if filling else [4, 3, 2, 1]  # a triangle, its point up or down
    for i, half in enumerate(halves):
        v = 12 + i
        for u in range(m - half, m + half):
            px[v][u] = c
        px[v][m + half - 1] = d  # the paint's right edge in shade
    if filling:
        for u in range(m - 4, m + 4):
            px[15][u] = d  # and its foot
    else:
        for u in range(m - 4, m + 4):
            px[12][u] = d if u >= m else c
    return image(px)


def brass():
    """A small atlas for the tap: lit (top left quarter), plain (top right), shaded (bottom left), the bore."""
    px = grid()
    for v in range(N):
        for u in range(N):
            if v < 8:
                px[v][u] = BRASS[3] if u < 8 else BRASS[2]
            else:
                px[v][u] = BRASS[1] if u < 8 else HOLE
    for u in range(8, 16):
        px[0][u] = BRASS[3]
    return image(px)


LIT, PLAIN, SHADED, BORE = en.region(0, 0, 8, 8), en.region(8, 0, 16, 8), en.region(0, 8, 8, 16), en.region(8, 8, 16, 16)


def stand_textures():
    tx = {'barrel_stand_head': head(), 'barrel_stand_staves_side': staves_side(),
          'barrel_stand_staves_top': staves_top(), 'barrel_stand_staves_bottom': staves_top(False),
          'barrel_stand_cradle': image(cradle()), 'barrel_stand_cradle_end': cradle_end(),
          'barrel_stand_brass': brass(), 'barrel_stand_mark_in': mark(True), 'barrel_stand_mark_out': mark(False)}
    return tx


def back_uv(face, lo, hi):
    """The back head read as vanilla reads a north face, so its light stays top left."""
    (x1, y1, z1), (x2, y2, z2) = lo, hi
    return [16 - x2, 16 - y2, 16 - x1, 16 - y1]


def touching(lo, hi):
    """The faces of a piece of the round wholly covered by another piece (never seen). A face only partly
    against a narrower piece is drawn: its ledge either side shows (skipping those left the barrel see-through)."""
    out = []
    for olo, ohi in ROUND:
        if (olo, ohi) == (lo[:2], hi[:2]):
            continue
        if hi[0] == olo[0] and olo[1] <= lo[1] and hi[1] <= ohi[1]:
            out.append('east')
        if lo[0] == ohi[0] and olo[1] <= lo[1] and hi[1] <= ohi[1]:
            out.append('west')
        if hi[1] == olo[1] and olo[0] <= lo[0] and hi[0] <= ohi[0]:
            out.append('up')
        if lo[1] == ohi[1] and olo[0] <= lo[0] and hi[0] <= ohi[0]:
            out.append('down')
    return out


def stand_model():
    names = ['head', 'staves_side', 'staves_top', 'staves_bottom', 'cradle', 'cradle_end', 'brass']
    t = {n: 'concord:block/barrel_stand_' + n for n in names}
    t['mark'] = 'concord:block/barrel_stand_mark_in'
    m = en.Model(t, 'concord:block/barrel_stand_cradle')
    for i, (lo, hi) in enumerate(ROUND):
        lo3, hi3 = (lo[0], lo[1], BARREL_Z[0]), (hi[0], hi[1], BARREL_Z[1])
        skip = touching(lo, hi)
        m.box(f'barrel {i}', lo3, hi3, {'north': ('head', back_uv), 'south': 'head', 'east': 'staves_side',
                                        'west': 'staves_side', 'up': 'staves_top', 'down': 'staves_bottom'},
              skip=skip, cull=('up',) if hi[1] == 16 else ())
    for z0, z1 in SADDLES:
        front = z0 == SADDLES[1][0]
        m.box('saddle front' if front else 'saddle back', (1, 0, z0), (15, SADDLE_TOP, z1),
              {'south': 'mark' if front else 'cradle', '*': 'cradle', 'east': 'cradle_end', 'west': 'cradle_end'},
              cull=('down',))
        for name, lo, hi in CHOCKS:
            lo, hi = (lo[0], lo[1], z0), (hi[0], hi[1], z1)
            m.box(name, lo, hi, {'*': 'cradle', 'east': 'cradle_end', 'west': 'cradle_end'}, skip=('down',))
    for name, lo, hi in TAP:
        faces = {'up': ('brass', LIT), 'west': ('brass', LIT), 'south': ('brass', PLAIN), 'north': ('brass', PLAIN),
                 'east': ('brass', SHADED), 'down': ('brass', BORE if name == 'spout' else SHADED)}
        skip = ('north',) if lo[2] == 15 else ()
        m.box(name, lo, hi, faces, skip=skip)
    return m.json()


TURN = {'north': {}, 'east': {'y': 90}, 'south': {'y': 180}, 'west': {'y': 270}}


def stand_blockstate():
    v = {}
    for f, t in TURN.items():
        for filling in ('true', 'false'):
            model = 'concord:block/barrel_stand' + ('' if filling == 'true' else '_emptying')
            v[f'facing={f},filling={filling}'] = {'model': model, **t}
    return {'variants': v}


def check(tx, model, state, icons_):
    """The back head meets `facing` in every state, the mark is green filling and orange emptying, every
    texture a model names is written, and the icons are clear of the slot's edge."""
    import numpy as np
    for key, apply in state['variants'].items():
        facing = key.split(',')[0].split('=')[1]
        M = en.turn(apply)
        back = M @ np.array((0, 0, -1.0))
        want = {'north': (0, 0, -1), 'south': (0, 0, 1), 'east': (1, 0, 0), 'west': (-1, 0, 0),
                'up': (0, 1, 0), 'down': (0, -1, 0)}[facing]
        assert np.allclose(back, want), (key, back)
    for ref in model['textures'].values():
        assert ref.split('/')[-1] in tx, ref
    a, b = ARROW
    for name, c in (('barrel_stand_mark_in', IN), ('barrel_stand_mark_out', OUT)):
        cols = {tx[name].getpixel((u, v))[:3] for u in range(a, b) for v in range(12, 16)}
        assert c in cols, name
    for name, im in icons_.items():
        for i in range(N):
            for p in ((0, i), (N - 1, i), (i, 0)):
                assert im.getpixel(p)[3] == 0, (name, p)
        assert not any(im.getpixel((x, y))[:3] in (IN, OUT) for x in range(N) for y in range(N)), name


# ---- the sheet ----

def sheet(path, tx, icons_, model, emptying, state):
    import numpy as np
    import joinery as jn
    T = jn.resolver(tx)
    k = 8
    big = lambda im, kk=k: im.resize((N * kk, N * kk), Image.NEAREST)  # noqa: E731
    slot = lambda im: Image.alpha_composite(Image.new('RGBA', (N, N), (139, 139, 139, 255)), im)  # noqa: E731
    jar = jn.vanilla()

    def vanilla_item(name):
        import io
        if not jar:
            return Image.new('RGBA', (N, N), (0, 0, 0, 0))
        return Image.open(io.BytesIO(jar.read(f'assets/minecraft/textures/item/{name}.png'))).convert('RGBA')

    rows, names = [], []
    rows.append([big(i) for i in icons_.values()])
    names.append('icons: ' + ', '.join(icons_))
    small = [slot(i) for i in icons_.values()] + [slot(vanilla_item(n)) for n in ('bucket', 'water_bucket', 'cauldron')]
    rows.append([big(i, 4) for i in small] + [big(i, 2) for i in small] + [i for i in small])
    names.append('in a slot at 4x, 2x and 1x, then vanilla bucket, water bucket, cauldron')
    rows.append([big(im) for im in tx.values()])
    names.append('block textures: ' + ', '.join(n.replace('barrel_stand_', '') for n in tx))
    models = {'concord:block/barrel_stand': model, 'concord:block/barrel_stand_emptying': emptying}

    def placed(key, at=(0, 0, 0)):
        a = state['variants'][key]
        return [(models[a['model']], T, at, en.turn(a))]

    def full(m):
        if 'elements' in m:
            return m
        return dict(model, textures={**model['textures'], **m['textures']})
    models = {k_: full(m) for k_, m in models.items()}
    for filling in ('true', 'false'):
        rows.append([jn.trace(placed(f'facing={f},filling={filling}'), view=(1, 0.9, 1.3), k=7) for f in TURN])
        names.append(f'filling={filling}: facing north, east, south, west (seen from the south east)')
    rows.append([jn.trace(placed(f'facing={f},filling=true'), view=(-1.2, -0.6, -1), k=7) for f in TURN])
    names.append('filling, the same from below and the north west')
    # in use: against a chest-sized stand-in on the north, the front from the south east; a row of them
    box = {'textures': {'s': 'minecraft:block/barrel_side', 't': 'minecraft:block/barrel_top'},
           'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': {
               **{s: {'uv': [0, 0, 16, 16], 'texture': '#s'} for s in ('north', 'south', 'east', 'west')},
               'up': {'uv': [0, 0, 16, 16], 'texture': '#t'}, 'down': {'uv': [0, 0, 16, 16], 'texture': '#t'}}}]}
    I3 = np.eye(3)
    scene = [(box, T, (16 * i, 0, -16), I3) for i in range(3)]
    scene += placed('facing=north,filling=true', (0, 0, 0)) + placed('facing=north,filling=false', (16, 0, 0)) + \
        placed('facing=north,filling=true', (32, 0, 0))
    gui = jn.trace([(model, T, (0, 0, 0), jn.roty(math.radians(180)))], view=(1, 0.8, -1), k=8)
    rows.append([jn.trace(scene, view=(1, 0.8, 1.4), k=5), jn.trace(scene, view=(-0.6, 1.4, 1.2), k=5), gui])
    names.append('three against barrels: filling, emptying, filling | from above | the item (gui turned half round)')
    pad = 10
    W = max(pad + sum(i.width + pad for i in row) for row in rows)
    Hh = sum(14 + max(i.height for i in row) + pad for row in rows) + pad
    im = Image.new('RGBA', (W, Hh), (46, 46, 52, 255))
    y = pad
    for row, name in zip(rows, names):
        ImageDraw.Draw(im).text((pad, y), name, fill=(230, 230, 230))
        y += 14
        x = pad
        for i in row:
            im.alpha_composite(i, (x, y + max(r.height for r in row) - i.height))
            x += i.width + pad
        y += max(i.height for i in row) + pad
    im.save(path)


# ---- main ----

def main(out):
    tb, ti = os.path.join(out, 'textures', 'block'), os.path.join(out, 'textures', 'item')
    mb, mi, bs = os.path.join(out, 'models', 'block'), os.path.join(out, 'models', 'item'), os.path.join(out, 'blockstates')
    for d in (tb, ti, mb, mi, bs):
        os.makedirs(d, exist_ok=True)
    ic = icons()
    tx = stand_textures()
    model = stand_model()
    emptying = {'parent': 'concord:block/barrel_stand', 'textures': {'mark': 'concord:block/barrel_stand_mark_out'}}
    state = stand_blockstate()
    check(tx, model, state, ic)
    for name, im in ic.items():
        im.save(os.path.join(ti, name + '.png'))
        en.write_json(os.path.join(mi, name + '.json'),
                      {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/' + name}}, pretty=True)
    for name, im in tx.items():
        im.save(os.path.join(tb, name + '.png'))
    en.write_json(os.path.join(mb, 'barrel_stand.json'), model)
    en.write_json(os.path.join(mb, 'barrel_stand_emptying.json'), emptying, pretty=True)
    # the item turned half round, so the tap and its mark face the slot
    en.write_json(os.path.join(mi, 'barrel_stand.json'), {
        'parent': 'concord:block/barrel_stand',
        'display': {'gui': {'rotation': [30, 45, 0], 'translation': [0, 0, 0], 'scale': [0.625, 0.625, 0.625]}}},
        pretty=True)
    en.write_json(os.path.join(bs, 'barrel_stand.json'), state, pretty=True)
    sheet(os.path.join(out, '_barrel.png'), tx, ic, model, emptying, state)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
