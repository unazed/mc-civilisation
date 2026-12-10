"""The tar still and its train: the pot (the controller), the worm tub, the receivers (one look per cut), the pitch
bay, and the pitch itself.

python tools/textures/still.py <dir>   writes
  tar_still_side.png, tar_still_top.png, tar_still_bottom.png                     (textures/block)
  still_worm_side.png, still_worm_top.png, still_worm_bottom.png                  (textures/block)
  still_receiver_side_<0..3>.png, still_receiver_top_<0..3>.png, still_receiver_bottom.png   (textures/block)
  pitch_bay_side.png, pitch_bay_top.png                                           (textures/block)
  pitch.png                                                                       (textures/item)
  models/block/tar_still.json, still_worm.json, still_receiver_<0..3>.json, pitch_bay.json
  models/item/tar_still.json, still_worm.json, still_receiver.json, pitch_bay.json, pitch.json
  blockstates/tar_still.json, still_worm.json, still_receiver.json, pitch_bay.json
  _still.png                                                                      (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

A 19th-century coal tar still: a cast iron pot set over a firebox, its swan neck into a copper worm in a tub of
water, the cuts run off into receivers, the pitch left in the pot drawn off into a brick bay to set.
- tar_still: a controller (blocks.py's frame, brackets and plaque, its emblem a pot still over a fire) on dark
  cast iron (firebox.py's ramp), a cube_bottom_top. The sides riveted along the top and bottom, a charging cock
  on the left and a thermometer in its brass pocket on the right, sooted toward the fire. The top the pot's
  domed lid in a bolted flange, the still head's stub in the middle; the bottom the pot's base, burnt nearly
  black.
- still_worm: a tub of oak staves in two iron hoops; the top water in the tub (condenser.py's blue), the
  copper worm's top turn under it, a deeper turn fainter, the neck coming in at the rim.
- still_receiver: a riveted cast iron tank with a band of paint in its cut's colour and a sight glass the cut
  shows in; its top a tundish the cut runs into. One side and top per cut (`cut` 0 to 3), the bottom shared.
- pitch_bay: coking.py's firebrick; the top a coping round set pitch, glossy, a crack or two across it; pitch
  run over the sides' top edge. Its bottom is `firebricks`.
- pitch (item): a broken lump, its breaks shell-like (each face a shallow scoop, so the light runs across it),
  glossy, a brown sheen in the mid tones. Coal is flat faced and banded; this is curved and shines.
Copper here is dull and red, so it stays clear of the orange that means an outlet; nothing is green.
"""
import math
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the controller signature
import coking  # noqa: E402  firebrick, its bond and soot
import forestry  # noqa: E402  the tracer, the vanilla texture reader, the json writer
import kiln  # noqa: E402  the preview helpers
from blocks import N, R, hexc  # noqa: E402
from firebox import IRON, BRASS  # noqa: E402  cast iron, as pump.py's
from kiln import HOLE, mix, scale, polar  # noqa: E402
from condenser import WATER, GLASS  # noqa: E402

# Copper, dull and red, darker than the outlet's orange.
COPPER = R('#3a1c14', '#63301f', '#8a4630', '#a85c40', '#c47c5c')
# The tub's oak, dark and damp: blocks.py's WOOD a step down.
OAK = R('#24180e', '#3a2818', '#4e3722', '#62462c', '#765637')
# Pitch, dark to light: brown black, a brown sheen in the mid tones, a near white glint.
PITCH = R('#060506', '#100d0c', '#1b1512', '#2a201a', '#45342a', '#7a6654', '#e2dccf')
SILVER = R('#9aa0a8', '#d8dce0')  # the thermometer's mercury

# Each cut's colour, by the receiver's `cut`: light oil, carbolic oil, creosote, anthracene oil.
CUTS = [hexc('#e8d890'), hexc('#c8a060'), hexc('#8a5a2a'), hexc('#5a4a2a')]

L = (-0.55, -0.65, 0.52)  # the light: from the top left and toward the viewer (x right, y down, z out)

EMBLEM = [  # a pot still: the head on its dome, the swan neck arching over and down, the fire under the pot
    '.##.....',
    '.#####..',
    '.###.##.',
    '####..#.',
    '#####.#.',
    '#####...',
    '.###....',
    '#.#.#...',
]

DOME = 5.4  # the lid's dome, as a radius; its bolted flange runs out to FLANGE
FLANGE = 6.6
HEAD = (1.2, 2.3)  # the still head's stub: its bore and its collar's outside
BAND = (3, 5)  # the receiver's paint band: top and bottom rows
GLASS_AT = (7, 7, 13, 10)  # the sight glass: left column, top row, bottom row, the liquid's top row


def norm(v):
    n = math.sqrt(sum(a * a for a in v)) or 1.0
    return tuple(a / n for a in v)


def shine(n, power=30):
    """A glint where the surface turns the light to the viewer."""
    h = norm((L[0], L[1], L[2] + 1))
    return max(0.0, sum(a * b for a, b in zip(norm(n), h))) ** power


def lit(n):
    return sum(a * b for a, b in zip(norm(n), norm(L)))


def grid(c=(0, 0, 0)):
    return [[c] * N for _ in range(N)]


def put(px, x, y, c):
    if 0 <= x < N and 0 <= y < N:
        px[y][x] = c


def cast(seed, lo=1, soot=None):
    """Cast iron: mostly IRON[lo], flecked a step either way, a faint unevenness across it; soot(x, y) from 0
    to 1 darkens it."""
    rnd = random.Random(seed)
    px = grid()
    for y in range(N):
        for x in range(N):
            r = rnd.random()
            c = IRON[lo] if r < 0.78 else IRON[lo - 1] if r < 0.88 else IRON[lo + 1]
            c = mix(c, IRON[lo - 1], 0.35 * coking.wave(seed, x, y))
            if soot:
                c = mix(c, coking.SOOT, max(0.0, min(1.0, soot(x, y) + rnd.uniform(-0.06, 0.06))))
            px[y][x] = c
    return px


def rivet(t, x, y):
    """A rivet head on a Tex: lit, its shadow below right."""
    t.set(x, y, IRON[4])
    t.set(x + 1, y + 1, IRON[0])


# ---- the still ----

def still_side():
    """Dark cast iron, sooted up from the fire, in the controller's frame round its plaque; rivets along the top
    and bottom; on the left a charging cock (a brass plug, its lever up), on the right a thermometer in a brass
    pocket, its mercury halfway."""
    px = cast(301, soot=lambda x, y: max(0.0, (y - 8) / 9) * 0.6)
    t = kiln.to_tex(px)
    blocks.frame(t)
    blocks.plaque(t, EMBLEM)
    for x in (4, 7, 10):
        rivet(t, x, 1)
        rivet(t, x, 13)
    # the charging cock: a brass plug on the left, its lever standing up from it
    t.set(1, 9, BRASS[3])
    t.set(2, 9, BRASS[2])
    t.set(1, 10, BRASS[2])
    t.set(2, 10, BRASS[1])
    t.set(1, 11, IRON[0])
    t.set(2, 11, IRON[0])
    for y in (5, 6, 7, 8):
        t.set(1, y, IRON[3] if y > 5 else IRON[4])
        t.set(2, y, IRON[0])
    # the thermometer: a glass stem up from a brass pocket on the right
    t.set(14, 3, BRASS[3])
    for y in (4, 5, 6, 7):
        t.set(14, y, SILVER[1] if y >= 6 else GLASS[3])
    t.set(14, 8, BRASS[3])
    t.set(14, 9, BRASS[2])
    t.set(14, 10, BRASS[1])
    t.set(14, 11, IRON[0])
    return t.image()


def still_top():
    """The pot's lid: a dome (lit top left, a glint high on its shoulder) in a bolted flange; the still head's
    stub in the middle, a collar round a dark bore; the casing's top plate in the corners; the frame round it."""
    px = cast(311, lo=2)
    rnd = random.Random(312)
    for y in range(N):
        for x in range(N):
            r, _, dx, dy = polar(x, y)
            if r < DOME:
                z = math.sqrt(max(0.0, DOME * DOME - r * r)) * 1.1
                n = (dx, dy, z)
                v = lit(n) + rnd.uniform(-0.03, 0.03)
                i = 0 if v < 0.05 else 1 if v < 0.35 else 2 if v < 0.65 else 3 if v < 0.93 else 4
                c = IRON[i]
                if shine(n, 60) > 0.7:
                    c = mix(IRON[4], (230, 230, 236), 0.4)
                px[y][x] = c
            elif r < FLANGE:
                facing = -(dx + dy) / (r * 1.414)
                if r < DOME + 0.6:  # the groove at the dome's foot
                    c = IRON[0]
                else:
                    c = IRON[3] if facing > 0.4 else IRON[1] if facing < -0.4 else IRON[2]
                px[y][x] = c
            elif r < FLANGE + 0.7 and dx + dy > 0:
                px[y][x] = scale(px[y][x], 0.7)  # the flange's shadow on the plate
    for a in range(8):  # the flange bolts, each with its shadow
        ang = math.radians(45 * a + 22.5)
        bx, by = round(7.5 + 6.0 * math.cos(ang)), round(7.5 + 6.0 * math.sin(ang))
        px[by][bx] = IRON[4]
        if polar(bx + 1, by + 1)[0] < FLANGE:
            px[by + 1][bx + 1] = IRON[0]
    lo, hi = HEAD
    for y in range(N):
        for x in range(N):
            r, _, dx, dy = polar(x, y)
            if r < lo:
                px[y][x] = HOLE[0] if dx + dy < 0.5 else HOLE[2]
            elif r < hi:
                facing = -(dx + dy) / (r * 1.414)
                px[y][x] = IRON[4] if facing > 0.3 else IRON[1] if facing < -0.3 else IRON[3]
            elif r < hi + 0.9 and dx + dy > 1.0:
                px[y][x] = IRON[0]  # the collar's shadow on the dome
    t = kiln.to_tex(px)
    blocks.frame(t)
    return t.image()


def still_bottom():
    """The pot's base over the fire: iron burnt nearly black, darkest in the middle, the pot's round foot
    showing as a dull ring; the frame round it."""
    def soot(x, y):
        r = polar(x, y)[0]
        return 0.45 + 0.35 * max(0.0, 1 - r / 6) + 0.1 * coking.wave(321, x, y)
    px = cast(321, soot=soot)
    for y in range(N):
        for x in range(N):
            r, _, dx, dy = polar(x, y)
            if 5.6 < r < 6.5:
                px[y][x] = mix(IRON[2] if dx + dy < 0 else IRON[0], coking.SOOT, 0.35)
    t = kiln.to_tex(px)
    blocks.frame(t)
    return t.image()


# ---- the worm tub ----

STAVES = [0, 4, 7, 11, 14]  # where each stave starts, as columns; the last runs on round the corner


def stave_at(x):
    i = max(k for k, s in enumerate(STAVES) if s <= x % N)
    return i, x % N - STAVES[i]


def worm_side():
    """Oak staves, each its own tone, lit down its left edge and dark at its joint; two iron hoops (lit along
    their tops, a rivet at the lap); damp darkening the foot."""
    rnd = random.Random(331)
    tones = [random.Random(f'stave {i}').choice((2, 2, 3, 1)) for i in range(len(STAVES))]
    px = grid()
    for y in range(N):
        for x in range(N):
            i, off = stave_at(x)
            k = tones[i]
            r = rnd.random()
            if r < 0.12:
                k -= 1
            elif r < 0.2:
                k += 1
            if off == 0:
                k = 0  # the joint
            elif off == 1:
                k += 1
            c = OAK[max(0, min(4, k))]
            if y > 10:
                c = mix(c, OAK[0], 0.12 * (y - 10))
            px[y][x] = c
    for top in (2, 11):
        for x in range(N):
            px[top][x] = IRON[3]
            px[top + 1][x] = IRON[1] if rnd.random() < 0.85 else IRON[2]
            px[top + 2][x] = mix(px[top + 2][x], OAK[0], 0.5)  # the hoop's shadow on the staves
        px[top][9] = IRON[4]
        px[top + 1][10] = IRON[0]
    return kiln.image(px)


def worm_top():
    """Looking into the tub: the staves' ends round the rim (end grain, a dark line at each joint), 1 px of the
    inside wall (in shadow on the north and west, lit on the south and east), water filling it. The worm's top
    turn just under the surface, copper lit on its outside top left; a deeper turn inside it, faint through the
    water; the neck coming in over the rim at the top right."""
    rnd = random.Random(341)
    px = grid()
    for y in range(N):
        for x in range(N):
            v = coking.wave(341, x, y)
            c = WATER[1] if v < 0.62 else WATER[2]
            if v < 0.28:
                c = WATER[0]
            px[y][x] = c
    # the turns: (radius, width, how much water lies over it)
    for rad, w, under in ((4.6, 1.0, 0.15), (2.4, 0.9, 0.55)):
        for y in range(N):
            for x in range(N):
                r, _, dx, dy = polar(x, y)
                if abs(r - rad) <= w:
                    out = (r - rad) / w  # -1 inside the pipe's edge, 1 outside
                    facing = -(dx + dy) / (max(r, 0.01) * 1.414)
                    k = 2 + (1 if facing * out > 0.2 else -1 if facing * out < -0.2 else 0)
                    if facing > 0.5 and abs(out) < 0.5 and under < 0.3:
                        k = 4
                    px[y][x] = mix(COPPER[k], WATER[1], under)
    # the neck: from the top turn out over the rim at the top right
    for i, (x, y) in enumerate(((11, 4), (12, 3), (13, 2))):
        px[y][x] = COPPER[3]
        px[y + 1][x] = COPPER[1]
        px[y][x - 1] = COPPER[2] if i else px[y][x - 1]
    for _ in range(5):  # ripples catching the light
        x, y = rnd.randrange(3, 13), rnd.randrange(3, 13)
        if px[y][x] in WATER:
            px[y][x] = mix(WATER[2], (200, 220, 236), 0.45)
    for i in range(1, 15):  # the inside wall
        px[1][i] = OAK[0]
        px[i][1] = OAK[0]
        px[14][i] = OAK[3]
        px[i][14] = OAK[3]
    px[1][14] = OAK[1]
    px[14][1] = OAK[1]
    joints = {3, 7, 12}  # the stave ends round the rim
    for i in range(N):
        for x, y in ((i, 0), (0, i), (i, 15), (15, i)):
            c = OAK[4] if (x == 0 or y == 0) else OAK[3]
            if i in joints:
                c = OAK[0]
            px[y][x] = c
    px[1][12] = COPPER[3]  # the neck over the rim
    px[0][13] = COPPER[3]
    px[1][13] = COPPER[2]
    return kiln.image(px)


def worm_bottom():
    """The tub's floor: boards across, a dark seam between each, the staves' ends round the edge."""
    rnd = random.Random(351)
    px = grid()
    for y in range(N):
        for x in range(N):
            k = 2 if rnd.random() < 0.75 else rnd.choice((1, 3))
            if y % 5 == 4:
                k = 0
            px[y][x] = OAK[k]
    for i in range(N):
        for x, y in ((i, 0), (0, i), (i, 15), (15, i)):
            px[y][x] = OAK[1] if i not in (3, 7, 12) else OAK[0]
    return kiln.image(px)


# ---- the receiver ----

def paint_ramp(c):
    """A cut's paint: in shadow, plain, lit."""
    return [scale(c, 0.68), c, tuple(min(255, int(v * 1.12 + 8)) for v in c)]


def plate(seed):
    """A riveted cast iron plate: lap seams round the edge (lit top and left, dark bottom and right), rivets
    along the top and bottom inside them."""
    px = cast(seed, lo=2)
    for i in range(N):
        px[0][i] = IRON[3]
        px[i][0] = IRON[3]
        px[15][i] = IRON[0]
        px[i][15] = IRON[0]
    px[0][15] = IRON[1]
    px[15][0] = IRON[1]
    for x in (2, 5, 8, 11, 13):
        for y in (1, 13):
            px[y][x] = IRON[4]
            px[y + 1][x + 1] = IRON[1]
    return px


def receiver_side(cut):
    """The plate with a band of paint across it in the cut's colour (lit along its top, dark along its foot),
    and a sight glass under it in an iron bezel, the cut standing in it two thirds up, a lit meniscus."""
    px = plate(361)
    dark, plain, light = paint_ramp(CUTS[cut])
    top, bottom = BAND
    for x in range(1, 15):
        px[top][x] = light
        for y in range(top + 1, bottom):
            px[y][x] = plain
        px[bottom][x] = dark
        px[bottom + 1][x] = mix(px[bottom + 1][x], IRON[0], 0.6)
    gx, gy0, gy1, wet = GLASS_AT
    for y in range(gy0 - 1, gy1 + 1):  # the bezel
        px[y][gx - 1] = IRON[3]
        px[y][gx + 2] = IRON[1]
    for x in range(gx - 1, gx + 3):
        px[gy0 - 1][x] = IRON[3] if x < gx + 2 else IRON[2]
        px[gy1][x] = IRON[1]
    px[gy0 - 1][gx + 3] = IRON[0]
    for y in range(gy0, gy1):
        if y < wet:
            px[y][gx] = GLASS[3] if y == gy0 else GLASS[2]
            px[y][gx + 1] = GLASS[1]
        else:
            px[y][gx] = light if y == wet else plain
            px[y][gx + 1] = plain if y == wet else dark
        px[y][gx + 3] = mix(px[y][gx + 3], IRON[0], 0.5)  # the bezel's shadow
    return kiln.image(px)


def receiver_top(cut):
    """The lid: the plate, and in its middle a tundish (a round iron rim, lit outside top left and in its throat
    bottom right) with the cut in it, dark under the rim, a glint where it runs in."""
    px = plate(371)
    dark, plain, light = paint_ramp(CUTS[cut])
    for y in range(N):
        for x in range(N):
            r, _, dx, dy = polar(x, y)
            facing = -(dx + dy) / (max(r, 0.01) * 1.414)
            if r < 3.2:
                c = dark if dx + dy < -0.5 or r > 2.4 and facing > 0 else plain
                px[y][x] = c
            elif r < 4.6:
                inner = r < 3.9
                if inner:
                    px[y][x] = IRON[3] if facing < -0.3 else IRON[0] if facing > 0.3 else IRON[1]
                else:
                    px[y][x] = IRON[4] if facing > 0.3 else IRON[1] if facing < -0.3 else IRON[3]
            elif r < 5.2 and dx + dy > 0.5:
                px[y][x] = IRON[1]
    px[8][8] = light
    px[8][9] = light
    px[9][8] = plain
    return kiln.image(px)


def receiver_bottom():
    return kiln.image(plate(381))


# ---- the pitch bay ----

def coping_names():
    """The bay's top: a ring of coping bricks 2 px wide (None at their head joints), 'pitch' inside."""
    names = [['pitch'] * N for _ in range(N)]
    for i in range(N):
        names[0][i] = names[1][i] = f't{(i + 1) // 6}'
        names[14][i] = names[15][i] = f'b{(i + 3) // 6}'
    for i in range(2, 14):
        names[i][0] = names[i][1] = f'l{i // 8}'
        names[i][14] = names[i][15] = f'r{(i + 3) // 8}'
    for x in (5, 11):
        names[0][x] = names[1][x] = None
    for x in (3, 9):
        names[14][x] = names[15][x] = None
    names[8][0] = names[8][1] = None
    names[5][14] = names[5][15] = None
    return names


CRACKS = [(9, 6), (9, 7), (10, 8), (10, 9), (11, 10), (9, 10), (8, 11), (12, 10)]
GLINTS = [(5, 5), (6, 5), (9, 3), (3, 9)]


def pitch_bay_top():
    """Firebrick coping round the bay, a little sooted; the pitch inside it nearly black, its north and west edge
    in the coping's shadow, a soft sheen across its top left where it mirrors the sky, wavering as the set
    surface does, a few hard glints, and fine cracks where it shrank setting, their far lip just catching."""
    names = coping_names()
    px = coking.lay([[None if n == 'pitch' else n for n in row] for row in names], 391,
                    soot=coking.grime(391, 0.1, 0.3))
    for y in range(2, 14):
        for x in range(2, 14):
            s = (x - 2) + (y - 2) + 3.0 * (coking.wave(392, x, y) - 0.5)  # along the diagonal from the lit corner
            k = 5 if abs(s - 8) < 0.6 else 4 if abs(s - 8) < 1.8 else 3 if abs(s - 8) < 3.2 else 2
            if s > 15 and coking.wave(393, x, y) > 0.75:
                k = 3  # a dull second sheen toward the far rim
            if x == 2 or y == 2:
                k = 1
            px[y][x] = PITCH[k]
    for x, y in CRACKS:
        px[y][x] = PITCH[0]
    for x, y in CRACKS:
        if (x, y + 1) not in CRACKS and y + 1 < 14:
            px[y + 1][x] = mix(px[y + 1][x], PITCH[4], 0.6)
    for x, y in GLINTS:
        px[y][x] = PITCH[6] if (x, y) in GLINTS[:2] else PITCH[5]
    return kiln.image(px)


RUNS = [(3, 1, 3), (8, 2, 5), (13, 1, 2)]  # pitch run over the top edge: column, width, how far down


def pitch_bay_side():
    """Firebrick in the kiln's bond, lightly sooted, more toward the top; pitch run over the top edge in a few
    short tongues, glossy, lit down their left."""
    px = coking.lay(coking.bond_names(), 395,
                    soot=lambda x, y: 0.05 + 0.2 * coking.wave(395, x, y) + (0.15 if y < 4 else 0.0))
    for x in range(N):
        px[0][x] = PITCH[2] if x % 5 else PITCH[3]
    for x0, w, n in RUNS:
        for y in range(1, n + 1):
            px[y][x0] = PITCH[4] if y < n else PITCH[3]
            for j in range(1, w):
                px[y][x0 + j] = PITCH[1]
            px[y][(x0 + w) % N] = scale(px[y][(x0 + w) % N], 0.7)
        px[1][x0] = PITCH[5]
        px[n + 1][x0] = scale(px[n + 1][x0], 0.7)
    return kiln.image(px)


# ---- the pitch item ----

OUTLINE = [(2.0, 10.0), (3.8, 5.0), (8.5, 2.2), (12.8, 3.0), (14.2, 7.2), (12.4, 8.6), (14.0, 11.5), (10.5, 14.2),
           (3.8, 13.8)]  # a lump with a chip out of its right side
RIDGES = (((2.0, 9.0), (14.0, 6.0)), ((9.5, 7.0), (11.5, 14.0)))  # the top break above the first, the right one right of the second
# Each break: its middle, the way it's turned (x right, y down, z out), how deep it scoops.
FACES = {'top': ((7.0, 4.5), (-0.15, -0.55, 1.0), 0.14),
         'right': ((12.0, 10.5), (0.7, 0.2, 1.0), 0.2),
         'front': ((5.0, 10.5), (-0.3, 0.2, 1.0), 0.2)}


def side(p, a, b):
    return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])


def break_at(x, y):
    p = (x + 0.5, y + 0.5)
    if side(p, *RIDGES[0]) < 0:
        return 'top'
    return 'right' if side(p, *RIDGES[1]) < 0 else 'front'


def pitch_icon():
    """A broken lump of three breaks, each a shallow shell-like scoop (its normal leaning in toward its middle,
    so it's dark under its top left edge and catches the light low on its far side): near black, a brown sheen
    in the mid tones, a hard glint high on the top break. The top break's edge along the others lit, the
    lump's top left rim a step up, a dark outline as minerals.py's have. Coal is flat faced and banded."""
    shape = {(x, y) for y in range(N) for x in range(N) if inside(OUTLINE, x + 0.5, y + 0.5)}
    which = {p: break_at(*p) for p in shape}
    px = {}
    for (x, y), f in which.items():
        (cx, cy), base, k = FACES[f]
        n = (base[0] + k * (cx - x), base[1] + k * (cy - y), base[2])
        v, g = lit(n), shine(n, 80)
        t = 1 if v < 0.55 else 2 if v < 0.75 else 3 if v < 0.9 else 4
        if g > 0.75:
            t = 6
        elif g > 0.4:
            t = 5
        px[(x, y)] = t
    for (x, y), f in which.items():
        for dx, dy in ((1, 0), (0, 1), (1, 1), (-1, 1)):
            q = (x + dx, y + dy)
            if f == 'top' and q in which and which[q] != f:
                px[(x, y)] = max(px[(x, y)], 4)
    for (x, y) in shape:
        if (x - 1, y) not in shape or (x, y - 1) not in shape:
            px[(x, y)] = max(px[(x, y)], 3)
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for (x, y) in shape:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            q = (x + dx, y + dy)
            if q not in shape and 0 <= q[0] < N and 0 <= q[1] < N:
                im.putpixel(q, PITCH[0] + (255,))
    for p, t in px.items():
        im.putpixel(p, PITCH[t] + (255,))
    return im


def inside(pts, x, y):
    c = False
    for i in range(len(pts)):
        x1, y1 = pts[i]
        x2, y2 = pts[(i + 1) % len(pts)]
        if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
            c = not c
    return c


# ---- models ----

def models():
    out = {}
    cbt = lambda side, top, bottom: {'parent': 'minecraft:block/cube_bottom_top', 'textures': {  # noqa: E731
        'side': f'concord:block/{side}', 'top': f'concord:block/{top}', 'bottom': bottom}}
    out['models/block/tar_still.json'] = cbt('tar_still_side', 'tar_still_top',
                                             'concord:block/tar_still_bottom')
    out['models/block/still_worm.json'] = cbt('still_worm_side', 'still_worm_top',
                                              'concord:block/still_worm_bottom')
    out['models/block/pitch_bay.json'] = cbt('pitch_bay_side', 'pitch_bay_top',
                                             'concord:block/firebricks')
    for c in range(len(CUTS)):
        out[f'models/block/still_receiver_{c}.json'] = cbt(
            f'still_receiver_side_{c}', f'still_receiver_top_{c}',
            'concord:block/still_receiver_bottom')
    for name in ('tar_still', 'still_worm', 'pitch_bay'):
        out[f'models/item/{name}.json'] = {'parent': f'concord:block/{name}'}
        out[f'blockstates/{name}.json'] = {'variants': {'': {'model': f'concord:block/{name}'}}}
    out['models/item/still_receiver.json'] = {'parent': 'concord:block/still_receiver_0'}
    out['blockstates/still_receiver.json'] = {'variants': {
        f'cut={c}': {'model': f'concord:block/still_receiver_{c}'} for c in range(len(CUTS))}}
    out['models/item/pitch.json'] = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/pitch'}}
    return out


def check(made, item, written):
    """Every blockstate names a written model and every model a written texture (or firebricks); each
    receiver's band is its cut's colour and the four differ; nothing is green; the item's edge is clear."""
    for rel, obj in written.items():
        if rel.startswith('blockstates/'):
            for v in obj['variants'].values():
                assert f"models/{v['model'].split(':')[1]}.json" in written, v
        if rel.startswith('models/block/'):
            for ref in obj['textures'].values():
                name = ref.split('/')[-1]
                assert name in made or name == 'firebricks', ref
    for c, colour in enumerate(CUTS):
        img = made[f'still_receiver_side_{c}']
        assert img.getpixel((8, BAND[0] + 1))[:3] == colour, c
    assert len(set(CUTS)) == len(CUTS)
    for name, img in list(made.items()) + [('pitch', item)]:
        assert img.size == (N, N), name
        for p in img.getdata():
            r, g, b = p[:3]
            assert not (p[3] and g > r + 12 and g > b + 12), ('green', name, p)
    for i in range(N):
        for p in ((i, 0), (0, i), (i, 15), (15, i)):
            assert item.getpixel(p)[3] == 0, ('item edge', p)


# ---- the preview ----

FACE_NAMES = ('north', 'south', 'east', 'west', 'up', 'down')


def assets(name):
    p = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'block',
                     name + '.png')
    return Image.open(p).convert('RGBA').crop((0, 0, N, N))


def item_asset(name):
    p = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'item',
                     name + '.png')
    return Image.open(p).convert('RGBA')


def preview(path, made, item):
    made = dict(made)
    for n in ('firebricks', 'firebox_side', 'firebox_top', 'firebox_front'):
        made.setdefault(n, assets(n))
    tex = forestry.textures(made)
    k = 8
    pad = 10
    one = lambda n: 'concord:block/' + n  # noqa: E731
    C = forestry.cube_model
    still = C(one('tar_still_side'), one('tar_still_top'), one('tar_still_bottom'))
    worm = C(one('still_worm_side'), one('still_worm_top'), one('still_worm_bottom'))
    recv = [C(one(f'still_receiver_side_{c}'), one(f'still_receiver_top_{c}'), one('still_receiver_bottom'))
            for c in range(len(CUTS))]
    bay = C(one('pitch_bay_side'), one('pitch_bay_top'), one('firebricks'))
    fb = C(one('firebricks'), one('firebricks'))
    firebox = {'textures': {'s': one('firebox_side'), 'f': one('firebox_front'), 't': one('firebox_top')},
               'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': {
                   'north': {'uv': [0, 0, 16, 16], 'texture': '#f'}, 'south': {'uv': [0, 0, 16, 16], 'texture': '#s'},
                   'east': {'uv': [0, 0, 16, 16], 'texture': '#s'}, 'west': {'uv': [0, 0, 16, 16], 'texture': '#s'},
                   'up': {'uv': [0, 0, 16, 16], 'texture': '#t'}, 'down': {'uv': [0, 0, 16, 16], 'texture': '#t'}}}]}
    big = lambda im: im.resize((N * k, N * k), Image.NEAREST)  # noqa: E731
    row1 = [big(made[n]) for n in ('tar_still_side', 'tar_still_top', 'tar_still_bottom',
                                   'still_worm_side', 'still_worm_top', 'still_worm_bottom')]
    row2 = [big(made[f'still_receiver_side_{c}']) for c in range(4)] + \
           [big(made[f'still_receiver_top_{c}']) for c in range(4)] + [big(made['still_receiver_bottom'])]
    jar = forestry.vanilla()

    def vanilla_item(name):
        import io
        if not jar:
            return Image.new('RGBA', (N, N), (0, 0, 0, 0))
        return Image.open(io.BytesIO(jar.read(f'assets/minecraft/textures/item/{name}.png'))).convert('RGBA')
    icons = [item, vanilla_item('coal'), vanilla_item('charcoal'), item_asset('coke')]
    slot = lambda im: Image.alpha_composite(Image.new('RGBA', (N, N), (139, 139, 139, 255)), im)  # noqa: E731
    row3 = [big(made['pitch_bay_side']), big(made['pitch_bay_top'])] + [big(i) for i in icons] + \
           [big(slot(i)) for i in icons[:2]]
    T = lambda m, v=(1, 1.0, -1.25), kk=k: forestry.trace([(m, tex, (0, 0, 0), None)], view=v, k=kk)  # noqa: E731
    row4 = [T(still, kk=6), T(still, (1, -1.0, -1.25), 6), T(worm, kk=6), T(worm, (-1, 1.0, 1.25), 6)] + \
           [T(m, kk=6) for m in recv] + [T(bay, kk=6)]
    # the train: a firebox with the still on it, the worm east of the still, the receivers in a line south of
    # the worm, the pitch bay west of the still, on a firebrick floor
    scene = [(fb, (x * 16, -16, z * 16)) for x in range(-1, 3) for z in range(-1, 4)]
    scene += [(firebox, (0, 0, 0)), (still, (0, 16, 0)), (worm, (16, 16, 0)), (bay, (-16, 0, 0))]
    scene += [(recv[c], (32, 0, 16 * c - 16)) for c in range(4)]
    a = forestry.trace([(m, tex, o, None) for m, o in scene], view=(-1, 0.9, -1.25), k=5)
    b = forestry.trace([(m, tex, o, None) for m, o in scene], view=(1, 1.1, 1.25), k=5)
    line = [(recv[c], (16 * c, 0, 0)) for c in range(4)] + [(recv[c], (16 * c, 16, 0)) for c in range(4)]
    c_ = forestry.trace([(m, tex, o, None) for m, o in line], view=(0.5, 0.6, -1.25), k=5)
    row5 = [a, b, c_]
    rows = [row1, row2, row3, row4, row5]
    names = ['tar still side, top, bottom; worm tub side, top, bottom',
             'receiver sides, cuts 0 to 3; tops, cuts 0 to 3; bottom',
             'pitch bay side, top | pitch, vanilla coal, charcoal, coke | pitch and coal in a slot',
             'still, from below | worm, from behind | receivers 0 to 3 | pitch bay',
             'the train on a firebrick floor: firebox, still, worm, receivers, pitch bay; from the other side | '
             'receivers in rows']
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
    for d in (tb, ti, os.path.join(out, 'models', 'block'), os.path.join(out, 'models', 'item'),
              os.path.join(out, 'blockstates')):
        os.makedirs(d, exist_ok=True)
    made = {'tar_still_side': still_side(), 'tar_still_top': still_top(), 'tar_still_bottom': still_bottom(),
            'still_worm_side': worm_side(), 'still_worm_top': worm_top(), 'still_worm_bottom': worm_bottom(),
            'still_receiver_bottom': receiver_bottom(),
            'pitch_bay_side': pitch_bay_side(), 'pitch_bay_top': pitch_bay_top()}
    for c in range(len(CUTS)):
        made[f'still_receiver_side_{c}'] = receiver_side(c)
        made[f'still_receiver_top_{c}'] = receiver_top(c)
    item = pitch_icon()
    written = models()
    check(made, item, written)
    for name, im in made.items():
        im.save(os.path.join(tb, f'{name}.png'))
    item.save(os.path.join(ti, 'pitch.png'))
    for rel, obj in written.items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    preview(os.path.join(out, '_still.png'), made, item)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
