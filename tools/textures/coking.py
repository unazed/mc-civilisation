"""The beehive coke oven: its controller (in the chamber's roof, a flue over it), its door, the coal and coke beds
on its floor, and the coke itself; and firebrick, the block and the item.

python tools/textures/coking.py <dir>   writes
  beehive_oven_side.png, beehive_oven_top.png, beehive_oven_bottom.png             (textures/block)
  beehive_door_front.png, beehive_door_front_open.png, beehive_door_back.png      (textures/block)
  firebricks.png                                                                  (textures/block)
  coal_bed_top.png, coal_bed_side.png, coke_bed_top.png, coke_bed_side.png        (textures/block)
  coke.png, firebrick.png                                                         (textures/item)
  models/block/beehive_oven.json, beehive_door.json, beehive_door_open.json, firebricks.json
  models/block/coal_bed/layers_<1..16>.json, models/block/coke_bed/layers_<1..16>.json
  models/item/beehive_oven.json, beehive_door.json, coke.json, firebricks.json, firebrick.json
  blockstates/beehive_oven.json, beehive_door.json, coal_bed.json, coke_bed.json, firebricks.json
  _coking.png                                                                     (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

Everything is sooty firebrick: paler and yellower than the kiln's red brick, laid in the kiln's bond (vanilla's)
so the courses run on into a wall of either. The controller is blocks.py's frame, brackets and plaque (its emblem a
beehive dome, gas burning off its top and the door aglow) on that brick; its top a round charging hole (the
trunnel head) in a cast iron ring, the size of the kiln crown's opening so the large flue sits on it; its bottom
the chamber's roof, blackened, the same hole through it. The door's model has the front north and the back south;
the blockstate turns north to facing (the outside) by y, as kiln_vent's does. Shut, the front is a cast iron door
under a soldier course, an air slot near its top; open, the door stands edge on at its hinges and the opening glows
from a bed of hot coke on the floor up to dark under the dome. The beds are layers as vanilla's snow is: layers n
is n px tall, its sides reading the bottom n rows of the side texture, so those textures work cut at any height
and tile every way. Coal is black lumps with bright glints; coke silver-grey, porous, split into upright fingers.
The firebricks block is the plain bond, lightly sooted; the firebrick item one buff brick, specked with iron.
"""
import math
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the controller signature
import forestry  # noqa: E402  the tracer, the vanilla texture reader, the json writer
import kiln  # noqa: E402  the bond, the hole's tones, the preview helpers
from blocks import N, R, hexc, FLAME  # noqa: E402
from firebox import IRON  # noqa: E402  cast iron, as pump.py's and boiler.py's
from kiln import HOLE, bond, mix, scale, polar  # noqa: E402

# Firebrick, dark to light: a pale buff, yellower and paler than the kiln's red brick.
FIREBRICK = R('#6a5232', '#8c7044', '#a88a56', '#bb9d66', '#ceb07a', '#dcc28f')
FB_MORTAR = R('#5a5248', '#6e665a', '#82796b')  # in shadow, plain, lit: grey, darkened by the soot in it
SOOT = hexc('#171412')
# Bituminous coal, as minerals.py's: near black, a cold grey sheen, a bright glint.
COAL = R('#050506', '#141416', '#222327', '#33353b', '#50535c', '#8d92a0')
# Coke: silver-grey, a touch cold, dark to light.
COKE = R('#26282c', '#3e4146', '#585c63', '#737880', '#9196a0', '#b4b9c2', '#d4d8de')

# A beehive dome on its footing: gas burning off the trunnel head, the door aglow.
EMBLEM = [
    '...+....',
    '....+...',
    '..#..#..',
    '.##..##.',
    '.######.',
    '###**###',
    '###**###',
    '########',
]

OPENING = 4.0  # the trunnel head, as a radius: 8 px across, as the kiln crown's opening
RING = 5.7  # the iron ring's outside

DOOR = (3, 4, 10, 12)  # the door's opening: column, row, width, height (down to the floor)
SLOT = (5, 6, 6)  # the air slot: column, row, width
HINGES = (9, 13)  # the hinge straps' rows (each lit on the row above)
LATCH = (11, 11)  # the latch's knob


def wave(seed, x, y, terms=4):
    """A smooth field from 0 to 1 that tiles every 16 px: a few waves of whole periods across the tile."""
    rnd = random.Random(seed)
    v, total = 0.0, 0.0
    for _ in range(terms):
        kx, ky = rnd.choice((0, 1, 1, 2)), rnd.choice((0, 1, 1, 2))
        if kx == ky == 0:
            kx = 1
        a, ph = rnd.uniform(0.5, 1.0), rnd.uniform(0, 2 * math.pi)
        v += a * math.sin(2 * math.pi * (kx * x + ky * y) / N + ph)
        total += a
    return 0.5 + 0.5 * v / total


# ---- firebrick ----

def lay(names, seed, soot=None):
    """Firebrick from a grid of names (None is mortar), as kiln.lay lays red brick: each brick its own tone,
    speckled, its top and left edges lit and its bottom and right darker against the mortar. soot(x, y) from 0
    to 1 darkens it. Edges look across the tile's edge, so it tiles."""
    rnd = random.Random(seed)
    tones = {}
    px = [[None] * N for _ in range(N)]

    def at(x, y):
        return names[y % N][x % N]
    for y in range(N):
        for x in range(N):
            name = at(x, y)
            if name is None:
                c = FB_MORTAR[1]
                if at(x, y - 1) is not None and rnd.random() < 0.6:
                    c = FB_MORTAR[0]
                elif at(x, y + 1) is not None and rnd.random() < 0.4:
                    c = FB_MORTAR[2]
            else:
                if name not in tones:
                    r = random.Random(f'{seed} {name}').random()
                    tones[name] = 2 if r < 0.45 else 3 if r < 0.8 else 1
                i = tones[name]
                r = rnd.random()
                if r < 0.15:
                    i -= 1
                elif r < 0.25:
                    i += 1
                if at(x, y - 1) is None and rnd.random() < 0.7:
                    i = 4 if rnd.random() < 0.6 else 5
                elif at(x - 1, y) is None and rnd.random() < 0.5:
                    i = 4
                elif at(x, y + 1) is None:
                    i -= 1
                elif at(x + 1, y) is None and rnd.random() < 0.5:
                    i -= 1
                c = FIREBRICK[max(0, min(5, i))]
            if soot:
                k = max(0.0, min(1.0, soot(x, y) + rnd.uniform(-0.07, 0.07)))
                c = mix(c, SOOT, 0.85 * k)
            px[y][x] = c
    return px


def bond_names():
    return [[bond(x, y) for x in range(N)] for y in range(N)]


def grime(seed, lo, hi):
    """Soot lying unevenly over the whole face, tiling."""
    return lambda x, y: lo + (hi - lo) * wave(seed, x, y)


def brick():
    """The firebricks block, also the door's sides, top and bottom: lightly sooted, tiling."""
    return lay(bond_names(), 91, soot=grime(91, 0.02, 0.22))


# ---- the controller ----

def top_names(ring):
    """The bond round the hole: 'hole' inside OPENING, 'iron' out to RING when ring, a mortar joint round
    that, the bond beyond."""
    names = bond_names()
    out = RING if ring else OPENING
    edge = set()
    for y in range(N):
        for x in range(N):
            r = polar(x, y)[0]
            if r < OPENING:
                names[y][x] = 'hole'
            elif r < out:
                names[y][x] = 'iron'
                edge.add((x, y))
    if not ring:
        edge = {(x, y) for y in range(N) for x in range(N) if names[y][x] == 'hole'}
    for x, y in edge:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            qx, qy = x + dx, y + dy
            if names[qy][qx] not in ('hole', 'iron'):
                names[qy][qx] = None
    return names


def hole(px, names, lip):
    """The hole: deepest in the middle, its top and left edges in the shadow of the rim, a dim lip bottom right."""
    h = lambda x, y: names[y][x] == 'hole'  # noqa: E731
    for y in range(N):
        for x in range(N):
            if not h(x, y):
                continue
            if not h(x, y - 1) or not h(x - 1, y):
                c = HOLE[0]
            elif not h(x, y + 1) or not h(x + 1, y):
                c = lip
            else:
                c = HOLE[0] if polar(x, y)[0] < 2 else HOLE[1]
            px[y][x] = c


def oven_top():
    """The trunnel head: the hole in a cast iron ring standing a little proud (its outside lit top left, its
    throat lit bottom right), brick round it, sooted where the gas burns off."""
    names = top_names(True)

    def soot(x, y):
        r = polar(x, y)[0]
        return 0.12 + max(0.0, 0.55 * (1 - (r - RING) / 3.5))
    px = lay([[None if n in ('hole', 'iron') else n for n in row] for row in names], 52, soot=soot)
    light = (-0.707, -0.707)
    for y in range(N):
        for x in range(N):
            if names[y][x] != 'iron':
                continue
            r, _, dx, dy = polar(x, y)
            facing = (dx * light[0] + dy * light[1]) / r  # 1 where the outward side faces the light
            outer = r > (OPENING + RING) / 2
            if outer:
                c = IRON[4] if facing > 0.35 else IRON[1] if facing < -0.35 else IRON[3]
            else:
                c = IRON[3] if facing < -0.35 else IRON[0] if facing > 0.35 else IRON[2]
            px[y][x] = c
    hole(px, names, mix(HOLE[2], IRON[1], 0.5))
    return px


def oven_bottom():
    """The chamber's roof: brick burnt nearly black, a little of the pale showing through, the hole through it."""
    names = top_names(False)

    def soot(x, y):
        r = polar(x, y)[0]
        return max(0.62 + 0.25 * wave(53, x, y), 1.0 - (r - OPENING) / 4)
    px = lay([[None if n == 'hole' else n for n in row] for row in names], 53, soot=soot)
    hole(px, names, HOLE[2])
    return px


def oven():
    """The controller's three faces: blocks.py's frame round each, the plaque on the sides only."""
    side = kiln.to_tex(lay(bond_names(), 51, soot=grime(51, 0.15, 0.45)))
    blocks.frame(side)
    blocks.plaque(side, EMBLEM)
    top = kiln.to_tex(oven_top())
    blocks.frame(top)
    bottom = kiln.to_tex(oven_bottom())
    blocks.frame(bottom)
    return {'side': side.image(), 'top': top.image(), 'bottom': bottom.image()}


# ---- the door ----

def door_names():
    """The bond with a soldier course over the door (bricks on end, 2 px wide, rows 0 to 2) and the opening
    marked 'door'."""
    names = bond_names()
    dx, dy, dw, dh = DOOR
    for y in range(dy, dy + dh):
        for x in range(dx, dx + dw):
            names[y][x] = 'door'
    for x in range(dx - 1, dx + dw + 1):  # the soldier course, a joint between each
        for y in range(0, dy - 1):
            i = x - (dx - 1)
            names[y][x] = None if i % 3 == 0 else f'soldier {i // 3}'
        names[dy - 1][x] = None
    for y in range(dy, dy + dh):  # the jambs' joints
        names[y][dx - 1] = None
        names[y][dx + dw] = None
    return names


def door_brick(seed):
    names = door_names()
    soot = grime(seed, 0.12, 0.4)
    dx, dy, dw, _ = DOOR

    def sooty(x, y):  # more soot up from the door, where smoke leaks round it
        near = dx - 1 <= x <= dx + dw and y < dy
        return soot(x, y) + (0.25 if near else 0.0)
    return names, lay([[None if n == 'door' else n for n in row] for row in names], seed, soot=sooty)


def door_front():
    """Shut: a cast iron door filling the opening, lit top and left, a narrow air slot near its top (its
    bottom reveal catching the light), two hinge straps from the left with knuckles on the jamb, a latch knob
    on the right."""
    names, px = door_brick(61)
    dx, dy, dw, dh = DOOR
    rnd = random.Random(62)
    for y in range(dy, dy + dh):
        for x in range(dx, dx + dw):
            i, j = x - dx, y - dy
            c = IRON[2] if rnd.random() < 0.8 else IRON[rnd.choice((1, 3))]
            if j == 0 or i == 0:
                c = IRON[3]
            if i == dw - 1 or j == dh - 1:
                c = IRON[1]
            px[y][x] = c
    sx, sy, sw = SLOT
    for x in range(sx, sx + sw):
        px[sy][x] = HOLE[0]
        px[sy + 1][x] = IRON[4] if x > sx else IRON[3]
        px[sy - 1][x] = IRON[1]  # the plate's lip over the slot, in shadow
    for row in HINGES:  # each strap 2 px tall, lit along its top, a rivet near each end
        for x in range(dx, dx + 5):
            px[row - 1][x] = IRON[4] if x < dx + 4 else IRON[3]
            px[row][x] = IRON[1]
        px[row][dx + 5] = IRON[1]
        px[row - 1][dx + 1] = px[row - 1][dx + 3] = IRON[3]
        px[row][dx + 1] = px[row][dx + 3] = IRON[0]
        px[row][dx - 1] = IRON[3]  # the knuckle, on the jamb
        px[row - 1][dx - 1] = IRON[4]
    kx, ky = LATCH
    px[ky][kx] = IRON[4]
    px[ky + 1][kx] = IRON[0]
    px[ky][kx - 1] = IRON[1]
    px[ky][dx + dw] = IRON[3]  # the keeper, on the jamb
    px[ky + 1][dx + dw] = IRON[1]
    return px


def door_open():
    """Open: the door swung out on its hinges, seen edge on over the left jamb; in the opening a bed of hot coke
    on the floor, bright where lumps catch the air, its glow fading up the far wall into the dark of the dome."""
    names, px = door_brick(61)
    dx, dy, dw, dh = DOOR
    rnd = random.Random(63)
    bed = [dy + dh - 4 + (0 if rnd.random() < 0.5 else 1) for _ in range(dw)]  # the bed's top, per column
    for y in range(dy, dy + dh):
        for x in range(dx, dx + dw):
            i, j = x - dx, y - dy
            top = bed[i]
            if y >= top:
                d = y - top
                c = FLAME[4] if d == 0 else FLAME[3] if rnd.random() < 0.7 else FLAME[4]
                if d >= 2 and rnd.random() < 0.3:
                    c = FLAME[2]  # a crack between lumps
                if d == 0 and rnd.random() < 0.25:
                    c = FLAME[5]
            else:
                up = (top - y) / (top - dy)  # 0 just over the bed, 1 at the top of the opening
                ramp = [FLAME[2], FLAME[1], mix(FLAME[1], FLAME[0], 0.5), FLAME[0], mix(FLAME[0], HOLE[1], 0.5),
                        HOLE[1], HOLE[0]]
                c = ramp[min(len(ramp) - 1, int(up * len(ramp) + rnd.uniform(-0.4, 0.4)))]
            if i == 0 or j == 0:  # the reveal's top and left, in shadow
                c = scale(c, 0.55)
            px[y][x] = c
    for y in range(dy, dy + dh):  # the door's edge, over the left jamb
        px[y][dx - 1] = IRON[3] if y != dy + dh - 1 else IRON[2]
        px[y][dx - 2] = IRON[1]
    for row in HINGES:
        px[row][dx - 1] = IRON[4]
    for y in range(dy + 1, dy + dh):  # a little of the glow on the right jamb's edge
        px[y][dx + dw] = mix(px[y][dx + dw], FLAME[2], 0.3 if y > dy + dh - 6 else 0.12)
    return px


def door_back():
    """From the chamber: firebrick burnt nearly black, glazed paler in places where the heat has run it."""
    def soot(x, y):
        return 0.55 + 0.3 * wave(64, x, y)
    return lay(bond_names(), 64, soot=soot)


# ---- the beds ----

def cells(seed, n):
    """Lump centres jittered on an n x n grid over the tile, each with a weight that grows or shrinks its lump,
    for a weighted Voronoi on the torus."""
    rnd = random.Random(seed)
    pts = []
    for gy in range(n):
        for gx in range(n):
            pts.append(((gx + rnd.uniform(0.0, 1.0)) * N / n, (gy + rnd.uniform(0.0, 1.0)) * N / n,
                        rnd.uniform(-0.9, 0.9)))
    return pts


def nearest(pts, squash, x, y):
    """The nearest two centres to a texel's middle by weighted distance, across the tile's edges:
    (index, offset x, offset y, distance, weighted d1, weighted d2)."""
    px, py = x + 0.5, y + 0.5
    best = []
    for i, (cx, cy, w) in enumerate(pts):
        ox = (px - cx + N / 2) % N - N / 2
        oy = (py - cy + N / 2) % N - N / 2
        d = math.hypot(ox, oy / squash)
        best.append((d - w, i, ox, oy, d))
    best.sort()
    e1, i, ox, oy, d = best[0]
    return i, ox, oy, d, e1, best[1][0]


def lumps(seed, n, ramp, base, glint, squash=1.0, gap=0.55, pores=0):
    """A heap of lumps: each lump a dome lit from the top left, a dark gap where two meet. base(rnd) picks a
    lump's middle tone (an index into ramp); glint is the chance of a bright point on its lit shoulder; pores
    how many pits (dark, their lower rim lit) to put in each lump at most."""
    pts = cells(seed, n)
    rnd = random.Random(seed + 1)
    tone = [base(random.Random(f'{seed} {i}')) for i in range(len(pts))]
    shine = [random.Random(f'{seed} g {i}').random() < glint for i in range(len(pts))]
    px = [[None] * N for _ in range(N)]
    lit, inner = {}, {}
    for y in range(N):
        for x in range(N):
            i, ox, oy, d, e1, e2 = nearest(pts, squash, x, y)
            if e2 - e1 < gap:
                px[y][x] = ramp[0]
                continue
            facing = (-ox - oy) / (max(d, 1e-6) * 1.414)  # 1 on the shoulder toward the light
            k = tone[i]
            if facing > 0.3 and d > 0.7:
                k += 1
            elif facing < -0.3 and e2 - e1 < gap + 1.2:
                k -= 1  # the shadowed flank, down to where it meets the next
            px[y][x] = ramp[max(1, min(len(ramp) - 1, k))]
            if facing > 0.5 and d > 0.8:
                lit.setdefault(i, []).append((facing * d, x, y))
            if e2 - e1 > gap + 1.0:
                inner.setdefault(i, []).append((x, y))
    for i, spots in lit.items():
        if shine[i]:
            _, x, y = max(spots)
            px[y][x] = ramp[-1]
    for i, spots in inner.items():
        rnd.shuffle(spots)
        for x, y in spots[:pores]:
            if rnd.random() < 0.7:
                px[y][x] = ramp[1]
                px[(y + 1) % N][(x + 1) % N] = ramp[min(len(ramp) - 2, tone[i] + 1)]
    return px


def coal_top():
    return lumps(71, 4, COAL, lambda r: 2 if r.random() < 0.55 else 3, glint=0.7)


def coal_side():
    """The heap cut through: lumps settled, a little wider than tall, fewer glints."""
    return lumps(72, 4, COAL, lambda r: 2 if r.random() < 0.6 else 3, glint=0.45, squash=0.8)


def coke_top():
    """The fingers' ends from above: small polygons split by dark fissures, each end swelling a little toward
    the light, pitted with pores."""
    return lumps(81, 4, COKE, lambda r: 3 if r.random() < 0.6 else 2, glint=0.35, gap=0.5, pores=2)


def coke_side(seed=82):
    """Upright fingers 3 to 5 px wide, split by wavering fissures, now and then cracked across; each lit down
    its left edge and darker down its right, a few pores. The fissures wander with whole periods, so it tiles
    both ways."""
    rnd = random.Random(seed)
    widths = []
    while sum(widths) < N:
        widths.append(rnd.choice((3, 4, 4, 5)))
    widths[-1] -= sum(widths) - N
    if widths[-1] < 3:
        widths[-2] += widths.pop()
    edges = [sum(widths[:i]) for i in range(len(widths))]
    phase = [rnd.uniform(0, 2 * math.pi) for _ in edges]
    amp = [rnd.choice((0.5, 0.8, 1.0)) for _ in edges]
    tone = [rnd.choice((2, 3, 3)) for _ in widths]
    cracks = [set(rnd.sample(range(N), rnd.choice((1, 1, 2)))) for _ in widths]
    px = [[None] * N for _ in range(N)]
    where = [[None] * N for _ in range(N)]
    for y in range(N):
        cuts = [round(edges[j] + amp[j] * math.sin(2 * math.pi * y / N + phase[j])) % N for j in range(len(widths))]
        for x in range(N):
            j = min(range(len(cuts)), key=lambda q: (x - cuts[q]) % N)  # the fissure at or before x
            off = (x - cuts[j]) % N
            w = (cuts[(j + 1) % len(cuts)] - cuts[j]) % N or N
            t = tone[j]
            if off == 0:
                c = COKE[0]
            elif y in cracks[j]:
                c = COKE[1]
            elif off == 1 or (y - 1) % N in cracks[j]:
                c = COKE[t + 1]  # the left edge, and the top of the piece under a crack, catch the light
            elif off == w - 1:
                c = COKE[t - 1]
            else:
                c = COKE[t] if rnd.random() < 0.88 else COKE[t + rnd.choice((-1, 1))]
            px[y][x] = c
            where[y][x] = (j, off, w)
    made = 0
    while made < 11:  # pores: a dark pit inside a finger, its lower rim lit
        x, y = rnd.randrange(N), rnd.randrange(N)
        j, off, w = where[y][x]
        if not 2 <= off <= w - 2 or y in cracks[j] or (y + 1) % N in cracks[j]:
            continue
        px[y][x] = COKE[1]
        px[(y + 1) % N][x] = COKE[tone[j] + 1]
        made += 1
    return px


# ---- the coke item ----

def coke_icon(seed=95):
    """A lump of coke: a knobbly outline (no flat faces, unlike coal's), shaded as a rounded mass lit from the
    top left in silver-grey, pitted with pores (dark, their lower right rim lit), a dark outline round it as
    minerals.py's have."""
    rnd = random.Random(seed)
    harm = [(k, rnd.uniform(0.5, 1.0) / k ** 0.5, rnd.uniform(0, 2 * math.pi)) for k in (2, 3, 5, 7)]
    cx, cy, rx, ry = 7.8, 8.6, 6.0, 5.0

    def inside(x, y):
        dx, dy = (x + 0.5 - cx) / rx, (y + 0.5 - cy) / ry
        a = math.atan2(dy, dx)
        r = 1 + sum(m * math.cos(k * a + p) for k, m, p in harm) * 0.14
        return math.hypot(dx, dy) < r, math.hypot(dx, dy) / r, dx, dy
    shape = {}
    L = (-0.55, -0.65, 0.52)
    for y in range(N):
        for x in range(N):
            ok, d, dx, dy = inside(x, y)
            if not ok:
                continue
            z = math.sqrt(max(0.0, 1 - min(d, 1) ** 2))
            n = (dx, dy, z * 1.3)
            ln = math.sqrt(sum(v * v for v in n)) or 1
            lit = sum(a * b for a, b in zip(n, L)) / ln
            k = 1 + int(max(0.0, min(0.999, (lit + 0.3) / 1.2)) * 4)  # 1 to 4
            if rnd.random() < 0.12:
                k += rnd.choice((-1, 1))
            shape[(x, y)] = max(1, min(4, k))
    tops = sorted(shape, key=lambda p: p[0] + p[1])[:40]  # a sheen on a few texels of the lit shoulder
    for p in rnd.sample(tops, 6):
        if shape[p] >= 3:
            shape[p] = 5
    spots = sorted(shape)
    rnd.shuffle(spots)
    made = []
    for (x, y) in spots:
        if len(made) >= 7:
            break
        ring = [(x + dx, y + dy) for dx in (-1, 0, 1) for dy in (-1, 0, 1)]
        if not all(p in shape for p in ring) or any(abs(x - q[0]) + abs(y - q[1]) < 3 for q in made):
            continue
        shape[(x, y)] = 0
        if rnd.random() < 0.4 and (x + 1, y) in shape:
            shape[(x + 1, y)] = 0  # a wider pit
        shape[(x + 1, y + 1)] = min(5, shape[(x + 1, y + 1)] + 1) or 2
        made.append((x, y))
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for (x, y) in shape:  # the outline
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            q = (x + dx, y + dy)
            if q not in shape and 0 <= q[0] < N and 0 <= q[1] < N:
                im.putpixel(q, COKE[0] + (255,))
    for (x, y), k in shape.items():
        im.putpixel((x, y), (COKE[0] if k == 0 else COKE[k]) + (255,))
    return im


# ---- the firebrick item ----

FB_LINE = hexc('#3a2b18')  # the outline, darker than the ramp
SPECK = R('#74502e', '#9a6c44')  # iron specks burnt out of the clay: on the faces in shade, on the top

BRICK = (1, 7, 11, 5, 3)  # the long face's left column, top row, width and height; how far back the brick runs


def firebrick_icon(seed=97):
    """One firebrick lying long face to the viewer, its top and right end running back on the diagonal: the top
    lightest (its near edge brightest), the long face mid (lit down its left, darker along its foot), the end in
    shade. A few brown specks of iron, as fired fireclay has, and a dark outline as minerals.py's have."""
    x0, y0, w, h, d = BRICK
    shape = {}
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            shape[(x, y)] = 'long'
    for k in range(1, d + 1):  # each row of the top, and each column of the end, k px back
        for x in range(x0 + k, x0 + w + k):
            shape[(x, y0 - k)] = 'top'
        for y in range(y0 + 1 - k, y0 + h - k):
            shape[(x0 + w - 1 + k, y)] = 'end'
    rnd = random.Random(seed)
    px = {}
    for (x, y), f in shape.items():
        if f == 'top':
            i = 5 if y == y0 - 1 else 4 if rnd.random() < 0.8 else 3
        elif f == 'long':
            i = 3 if x == x0 else 1 if y == y0 + h - 1 else 2 if rnd.random() < 0.93 else 3
        else:
            i = 2 if (x, y) == (x0 + w, y0) else 1
        px[(x, y)] = FIREBRICK[i]
    for f, n, c in (('top', 2, SPECK[1]), ('long', 2, SPECK[0])):
        spots = [p for p, g in shape.items() if g == f and all(shape.get((p[0] + dx, p[1] + dy)) == f
                                                                 for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))]
        rnd.shuffle(spots)
        made = []
        for p in spots:
            if len(made) < n and all(abs(p[0] - q[0]) + abs(p[1] - q[1]) >= 4 for q in made):
                px[p] = c
                made.append(p)
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for (x, y) in shape:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            q = (x + dx, y + dy)
            if q not in shape and 0 <= q[0] < N and 0 <= q[1] < N:
                im.putpixel(q, FB_LINE + (255,))
    for p, c in px.items():
        im.putpixel(p, c + (255,))
    return im


# ---- models ----

def bed_model(kind, n):
    """A bed n px tall: the top full, the sides reading the side texture's bottom n rows."""
    side = {'uv': [0, 16 - n, 16, 16], 'texture': '#side'}
    faces = {f: dict(side, cullface=f) for f in ('north', 'east', 'south', 'west')}
    faces['up'] = {'uv': [0, 0, 16, 16], 'texture': '#top'}
    if n == 16:
        faces['up']['cullface'] = 'up'
    faces['down'] = {'uv': [0, 0, 16, 16], 'texture': '#top', 'cullface': 'down'}
    return {'parent': 'minecraft:block/block',
            'textures': {'particle': f'concord:block/{kind}_bed_top', 'top': f'concord:block/{kind}_bed_top',
                         'side': f'concord:block/{kind}_bed_side'},
            'elements': [{'from': [0, 0, 0], 'to': [16, n, 16], 'faces': faces}]}


def door_model(front):
    return {'parent': 'minecraft:block/cube', 'textures': {
        'particle': 'concord:block/firebricks', 'north': f'concord:block/{front}',
        'south': 'concord:block/beehive_door_back', 'east': 'concord:block/firebricks',
        'west': 'concord:block/firebricks', 'up': 'concord:block/firebricks',
        'down': 'concord:block/firebricks'}}


TURNS = {'north': 0, 'east': 90, 'south': 180, 'west': 270}


def models():
    out = {}
    out['models/block/beehive_oven.json'] = {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
        'side': 'concord:block/beehive_oven_side', 'top': 'concord:block/beehive_oven_top',
        'bottom': 'concord:block/beehive_oven_bottom'}}
    out['models/item/beehive_oven.json'] = {'parent': 'concord:block/beehive_oven'}
    out['blockstates/beehive_oven.json'] = {'variants': {'': {'model': 'concord:block/beehive_oven'}}}
    # front north (the outside), back south (the chamber), firebrick the rest
    out['models/block/beehive_door.json'] = door_model('beehive_door_front')
    out['models/block/beehive_door_open.json'] = door_model('beehive_door_front_open')
    out['models/item/beehive_door.json'] = {'parent': 'concord:block/beehive_door'}
    variants = {}
    for f, y in TURNS.items():
        for shut in ('false', 'true'):
            for lit in ('false', 'true'):  # lit (the oven burning behind it) doesn't change the model
                v = {'model': 'concord:block/beehive_door' + ('_open' if shut == 'true' else '')}
                if y:
                    v['y'] = y
                variants[f'facing={f},lit={lit},open={shut}'] = v
    out['blockstates/beehive_door.json'] = {'variants': variants}
    for kind in ('coal', 'coke'):
        for n in range(1, 17):
            out[f'models/block/{kind}_bed/layers_{n}.json'] = bed_model(kind, n)
        out[f'blockstates/{kind}_bed.json'] = {'variants': {
            f'layers={n}': {'model': f'concord:block/{kind}_bed/layers_{n}'} for n in range(1, 17)}}
    out['models/item/coke.json'] = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/coke'}}
    out['models/block/firebricks.json'] = {'parent': 'minecraft:block/cube_all',
                                           'textures': {'all': 'concord:block/firebricks'}}
    out['models/item/firebricks.json'] = {'parent': 'concord:block/firebricks'}
    out['blockstates/firebricks.json'] = {'variants': {'': {'model': 'concord:block/firebricks'}}}
    out['models/item/firebrick.json'] = {'parent': 'minecraft:item/generated',
                                         'textures': {'layer0': 'concord:item/firebrick'}}
    return out


def check(made, written):
    """The door stays inside the brick and down to the floor, the hole is as wide as the kiln's opening, every
    bed height reads rows that are inside its side texture, every blockstate names a written model."""
    dx, dy, dw, dh = DOOR
    assert dx >= 2 and dx + dw <= N - 2 and dy + dh == N, 'door'
    names = top_names(True)
    assert all(names[y][x] == 'hole' for y in range(5, 11) for x in range(5, 11)), 'trunnel head under 6 px'
    for kind in ('coal', 'coke'):
        for n in range(1, 17):
            m = written[f'models/block/{kind}_bed/layers_{n}.json']
            e = m['elements'][0]
            assert e['to'][1] == n
            for f, face in e['faces'].items():
                u1, v1, u2, v2 = face['uv']
                assert 0 <= v1 < v2 <= 16 and (f in ('up', 'down') or v2 - v1 == n), (kind, n, f)
    for rel, obj in written.items():
        if rel.startswith('blockstates/'):
            for v in obj['variants'].values():
                path = v['model'].split(':')[1]
                assert f'models/{path}.json' in written, path
    assert len(written['blockstates/beehive_door.json']['variants']) == 16
    for name, img in made.items():
        assert img.size == (N, N), name


# ---- the preview ----

def door_trace(facing, open_):
    """The door's cube with its faces moved round as the blockstate's y turn does."""
    order = ['north', 'east', 'south', 'west']
    q = order.index(facing)
    src = {'north': 'concord:block/beehive_door_front' + ('_open' if open_ else ''),
           'south': 'concord:block/beehive_door_back', 'east': 'concord:block/firebricks',
           'west': 'concord:block/firebricks'}
    faces = {}
    for i, f in enumerate(order):
        faces[order[(i + q) % 4]] = {'uv': [0, 0, 16, 16], 'texture': '#' + f}
    faces['up'] = {'uv': [0, 0, 16, 16], 'texture': '#b'}
    faces['down'] = {'uv': [0, 0, 16, 16], 'texture': '#b'}
    return {'textures': dict(src, b='concord:block/firebricks'),
            'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': faces}]}


def preview(path, made, oven_faces, written):
    tex = forestry.textures(made)
    cube = forestry.cube_model
    oven_m = cube('concord:block/beehive_oven_side', 'concord:block/beehive_oven_top',
                  'concord:block/beehive_oven_bottom')
    fb = cube('concord:block/firebricks', 'concord:block/firebricks')
    bricks = cube('minecraft:block/bricks', 'minecraft:block/bricks')
    crown = cube('concord:block/kiln_crown_side', 'concord:block/kiln_crown_top', 'concord:block/kiln_crown_bottom')
    coal_block = cube('minecraft:block/coal_block', 'minecraft:block/coal_block')
    bed = {(k, n): written[f'models/block/{k}_bed/layers_{n}.json'] for k in ('coal', 'coke') for n in range(1, 17)}
    k = 8
    pad = 10
    flats = ['beehive_oven_side', 'beehive_oven_top', 'beehive_oven_bottom', 'beehive_door_front',
             'beehive_door_front_open', 'beehive_door_back', 'firebricks']
    beds = ['coal_bed_top', 'coal_bed_side', 'coke_bed_top', 'coke_bed_side']
    row1 = [made[n].resize((N * k, N * k), Image.NEAREST) for n in flats]
    row2 = [made[n].resize((N * k, N * k), Image.NEAREST) for n in beds]
    kc = kiln.crown()
    for n in ('kiln_crown_side', 'kiln_crown_top', 'kiln_crown_bottom'):
        made[n] = kc[n.split('_')[-1]]
    row3 = [blocks.iso(oven_faces['top'], oven_faces['side'], oven_faces['side'], 6),
            blocks.iso(kc['top'], kc['side'], kc['side'], 6),
            forestry.trace([(oven_m, tex, (0, 0, 0), None)], view=(1, -1.0, -1.25), k=k),
            forestry.trace([(door_trace('north', False), tex, (0, 0, 0), None)], k=k),
            forestry.trace([(door_trace('north', True), tex, (0, 0, 0), None)], k=k),
            forestry.trace([(door_trace('north', False), tex, (0, 0, 0), None)], view=(-1, 1.0, 1.25), k=k)]
    # a firebrick wall, a door shut and one open at its foot, beside vanilla bricks for the colour
    wall = [(fb, (x * 16, y * 16, 0)) for x in range(4) for y in range(2) if (x, y) not in ((0, 0), (2, 0))]
    wall += [(door_trace('north', False), (0, 0, 0)), (door_trace('north', True), (32, 0, 0)),
             (bricks, (64, 0, 0)), (bricks, (64, 16, 0))]
    outside = forestry.trace([(m, tex, o, None) for m, o in wall], view=(0.5, 0.45, -1), k=5)
    # doors turned every way round a pillar, two open
    ring = []
    for f, off, o in (('north', (16, 0, 0), False), ('east', (32, 0, 16), True), ('south', (16, 0, 32), False),
                      ('west', (0, 0, 16), True)):
        ring.append((door_trace(f, o), off))
    ring.append((fb, (16, 0, 16)))
    turned = forestry.trace([(m, tex, o, None) for m, o in ring], view=(1, 1.2, -0.8), k=4)
    turned_b = forestry.trace([(m, tex, o, None) for m, o in ring], view=(-1, 1.2, 0.8), k=4)
    row4 = [outside, turned, turned_b]
    # the oven's floor cut open: coal beds and coke beds stepping up 1, 2, 4, 6, 8, 11, 14, 16, a coal block
    # for scale
    floor = []
    steps = (1, 2, 4, 6, 8, 11, 14, 16)
    for i, n in enumerate(steps):
        floor.append((fb, (i * 16, 0, 0)))
        floor.append((fb, (i * 16, 0, 16)))
        floor.append((bed[('coal', n)], (i * 16, 16, 0)))
        floor.append((bed[('coke', n)], (i * 16, 16, 16)))
    floor.append((coal_block, (len(steps) * 16, 16, 0)))
    steps_img = forestry.trace([(m, tex, o, None) for m, o in floor], view=(0.7, 0.8, -1), k=4)
    # 3 x 3 of each at full and half height, to check the tiling
    tiles = []
    for kind, x0 in (('coal', 0), ('coke', 64)):
        for n, z0 in ((16, 0), (8, 64)):
            for x in range(3):
                for z in range(3):
                    tiles.append((bed[(kind, n)], (x0 + x * 16, 0, z0 + z * 16)))
    tiles_img = forestry.trace([(m, tex, o, None) for m, o in tiles], view=(1, 1.3, -0.9), k=3)
    row5 = [steps_img, tiles_img]
    # a dome's top in a firebrick roof, bare and with a stand-in large flue
    roof = [(fb, (x * 16, 0, z * 16)) for x in range(3) for z in range(3) if (x, z) != (1, 1)]
    roof.append((oven_m, (16, 0, 16)))
    roof_bare = forestry.trace([(m, tex, o, None) for m, o in roof], view=(1, 1.6, -1.25), k=5)
    flue = kiln.box([4, 0, 4], [12, 16, 12], 'minecraft:block/anvil')
    roof.append((flue, (16, 16, 16)))
    roof_flue = forestry.trace([(m, tex, o, None) for m, o in roof], view=(1, 1.0, -1.25), k=5)
    row6 = [roof_bare, roof_flue]
    # the coke beside vanilla's coal and charcoal and Concord's bituminous coal
    items = [made['coke']]
    for ref in ('minecraft:item/coal', 'minecraft:item/charcoal'):
        items.append(tex(ref))
    bit = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'item',
                       'bituminous_coal.png')
    if os.path.exists(bit):
        items.append(Image.open(bit).convert('RGBA'))
    row7 = [i.resize((N * k, N * k), Image.NEAREST) for i in items]
    small = Image.new('RGBA', (N * 4 + 3 * 8, N), (0, 0, 0, 0))
    for i, im in enumerate(items):
        small.alpha_composite(im, (i * (N + 8), 0))
    row7.append(small.resize((small.width * 2, small.height * 2), Image.NEAREST))
    # the firebrick beside vanilla's brick, Concord's fireclay and vanilla's clay ball; a firebricks wall
    # beside vanilla's bricks
    items = [made['firebrick'], tex('minecraft:item/brick')]
    clay = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'item',
                        'fireclay.png')
    if os.path.exists(clay):
        items.append(Image.open(clay).convert('RGBA'))
    items.append(tex('minecraft:item/clay_ball'))
    row8 = [i.resize((N * k, N * k), Image.NEAREST) for i in items]
    small = Image.new('RGBA', (N * 4 + 3 * 8, N), (0, 0, 0, 0))
    for i, im in enumerate(items):
        small.alpha_composite(im, (i * (N + 8), 0))
    row8.append(small.resize((small.width * 2, small.height * 2), Image.NEAREST))
    side = [(fb, (x * 16, y * 16, 0)) for x in range(3) for y in range(3)]
    side += [(bricks, (48 + x * 16, y * 16, 0)) for x in range(2) for y in range(3)]
    row8.append(forestry.trace([(m, tex, o, None) for m, o in side], view=(0.6, 0.5, -1), k=4))
    rows = [row1, row2, row3, row4, row5, row6, row7, row8]
    names = ['oven side, top, bottom; door front, open, back; firebricks',
             'coal bed top, side; coke bed top, side',
             'oven, kiln crown | oven traced from below | door shut, open, shut from behind',
             'a firebrick wall, door shut and open, vanilla bricks at the end | doors turned every way, front and back',
             'coal (back) and coke (front) beds at 1, 2, 4, 6, 8, 11, 14, 16, a coal block | 3 x 3 at 16 and 8',
             'the oven in a firebrick roof, bare and with a stand-in large flue',
             'coke, vanilla coal, charcoal, bituminous coal; the same at 2x',
             'firebrick, vanilla brick, fireclay, vanilla clay ball; the same at 2x | firebricks beside vanilla bricks']
    W = max(pad + sum(i.width + pad for i in row) for row in rows)
    H = sum(14 + max(i.height for i in row) + pad for row in rows) + pad
    im = Image.new('RGBA', (W, H), (46, 46, 52, 255))
    y = pad
    for row, name in zip(rows, names):
        kiln.label(im, name, (pad, y))
        y += 14
        x = pad
        for i in row:
            im.alpha_composite(i, (x, y))
            x += i.width + pad
        y += max(i.height for i in row) + pad
    im.save(path)


# ---- main ----

def main(out):
    tb, ti = os.path.join(out, 'textures', 'block'), os.path.join(out, 'textures', 'item')
    for d in (tb, ti, os.path.join(out, 'models', 'block', 'coal_bed'), os.path.join(out, 'models', 'block', 'coke_bed'),
              os.path.join(out, 'models', 'item'), os.path.join(out, 'blockstates')):
        os.makedirs(d, exist_ok=True)
    o = oven()
    img = kiln.image
    made = {'beehive_oven_side': o['side'], 'beehive_oven_top': o['top'], 'beehive_oven_bottom': o['bottom'],
            'beehive_door_front': img(door_front()), 'beehive_door_front_open': img(door_open()),
            'beehive_door_back': img(door_back()), 'firebricks': img(brick()),
            'coal_bed_top': img(coal_top()), 'coal_bed_side': img(coal_side()),
            'coke_bed_top': img(coke_top()), 'coke_bed_side': img(coke_side())}
    items = {'coke': coke_icon(), 'firebrick': firebrick_icon()}
    written = models()
    check(dict(made, **items), written)
    for name, im in made.items():
        im.save(os.path.join(tb, f'{name}.png'))
    for name, im in items.items():
        im.save(os.path.join(ti, f'{name}.png'))
    for rel, obj in written.items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    preview(os.path.join(out, '_coking.png'), dict(made, **items), o, written)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
