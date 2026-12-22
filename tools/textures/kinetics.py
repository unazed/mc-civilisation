"""The plain kinetic parts as one family, in vanilla's timber: the gearbox, clutch, freewheel, wall
bearing, the plain cogwheels' faces, the water wheel's paddles and spokes, the windmill's hub, sails
and fantail, the baffle, and the tachometer's icon.

python tools/textures/kinetics.py <dir>   writes a folder that mirrors assets/concord
  textures/block/  casing, gearbox_side, gearbox_end                      (the shared casing; the gearbox)
                   clutch_side, clutch_side_off, freewheel_side           (the couplings)
                   wall_bearing_end                                       (its sides stay vanilla's stone bricks)
                   cog_face, large_cog_face, cog_side, cog_teeth          (the plain cogwheels)
                   paddle_side, wheel_spoke, wheel_hub_side,
                   wheel_hub_end                                          (the water wheel; the paddle's ends are vanilla's spruce planks)
                   windmill_front, sail_side, sail_end, windmill_sail,
                   fantail_side                                           (the windmill)
                   baffle
  textures/item/   tachometer
  models/block/    shaft_rotor, gearbox, clutch, clutch_off, freewheel, wall_bearing, cogwheel_rotor,
                   large_cogwheel_rotor, paddle, wheel_paddle, wheel_spoke, wheel_hub, windmill,
                   sail, windmill_sail, fantail, baffle
  models/item/     tachometer
  _kinetics.png    before and after of every block, beside vanilla's materials (needs numpy and git)
  _wheel_hubs.png  the water wheel's hub as written, in whole wheels, beside the old one and the two not picked
Copy the textures and models in; the sheets stay out.

One timber: what turns on the axle's line is oak (vanilla's stripped oak log for every axle, a strip
of it 4 px wide on each long face and the middle of its end grain on the ends, a texel a pixel; oak
boards for a cogwheel's disc), what holds or frames it spruce (casings, teeth, paddles, stocks, sail
frames). One iron (blocks.py's, the joinery straps' too) for jaws, ratchets, nails and the wall
bearing's plate. The palettes are vanilla's own tones, measured from the client jar, and the wood is
laid out by vanilla's rules (a plank is three rows going darker and a dark seam, a butt joint a
board), drawn afresh here: no vanilla pixel map is in this file.

A casing is joinery.py's gearbox in spruce: a 2 px frame of stripped spruce (posts through, rails
butting, a peg in each corner where joinery has an iron strap) round a sunk panel of boards. A
bearing is the same everywhere: a round block, a 1 px bush, a dark bore the shaft's 4 x 4.

The couplings' sides are drawn with the input at the top of the texture and turned on each face
so the top is always toward `facing`. The clutch shows its dog clutch through a window: the jaws
meshed and the lever level with them, or (`clutch_side_off`) the sliding jaw drawn back 2 px. The
freewheel shows a ratchet drum whose chevrons point from the input to the output, and its pawl.

The plain cogwheels keep their boxes (joinery.py copies the tooth bars) but read their textures by
where they sit, as the joinery ones do: `cog_face` is the block from above, `large_cog_face` 32 x 32
over -8 to 24, `cog_side`'s rows heights, `cog_teeth` joinery's atlas in spruce.

The water wheel's hub is a built-up drum: spruce staves in two iron hoops round the oak axle, 12 px
across and 14 long (y 1 to 15), round by stepped boxes. `wheel_hub_side`'s rows are heights and
`wheel_hub_end` is the drum from above; every face reads them by where it sits. The spokes start on
the axle's line, so they come out through the staves between the hoops.

The spoke (the windmill's stock too) is stretched along its length by the renderers, so its rows
are one tone each and the stretch doesn't show. `windmill_sail` is laid out for the sail model's
own uv: rows 0 to 6 the cloth (row 0 against the stock), row 7 its edge.
"""
import glob
import io
import json
import math
import os
import random
import subprocess
import sys
import zipfile

from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from blocks import BRASS, IRON, hexc  # noqa: E402  the shared iron and brass
import joinery as jn  # noqa: E402  the casing's layout, the tooth bars, the tracer

N = 16
C = 8.0
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, '..', '..'))
ASSETS = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'concord')


def R(*cs):
    return [hexc(c) for c in cs]


# Vanilla's tones, dark to light, measured from the client jar (check() compares them when it's there).
OAKP = R('#67502c', '#7e6237', '#967441', '#9f844d', '#af8f55', '#b8945f', '#c29d62')  # oak_planks
SPRP = R('#553a1f', '#5a4424', '#614b2e', '#70522e', '#7a5a34', '#82613a', '#886539')  # spruce_planks
SOAK = R('#937544', '#a2804b', '#ae8e52', '#b39358', '#b99558', '#c09d62')  # stripped_oak_log, its six commonest
SSPR = R('#61512d', '#675631', '#705934', '#795b37', '#826038', '#866238')  # stripped_spruce_log
STONE = R('#5a595a', '#636363', '#6a6d6a', '#787678', '#7f7f7f', '#8b898b', '#9c999c')  # stone_bricks
WOOL = R('#d1d7d8', '#dbe0e1', '#e6e9ea', '#f3f4f5', '#fefefe')  # white_wool, five steps of its forty
MEASURED = {'oak_planks': OAKP, 'spruce_planks': SPRP, 'stripped_oak_log': SOAK, 'stripped_spruce_log': SSPR,
            'stone_bricks': STONE, 'white_wool': WOOL}
BORE = jn.BORE
DARK = hexc('#2a1c10')    # inside a casing, behind a window
RECESS = hexc('#3c2a16')  # a panel in its frame's shadow
RED = hexc('#b8402c')     # the tachometer's top of the scale

P = jn.px_set


def new(w=N, h=N):
    return Image.new('RGBA', (w, h), (0, 0, 0, 0))


def pick(rnd, weights):
    r = rnd.random()
    for v, w in weights:
        r -= w
        if r < 0:
            return v
    return weights[-1][0]


# ---- materials ----

# A plank's four rows as vanilla lays them: a light top, two going darker, a dark seam.
ROWS = (((6, .6), (5, .3), (4, .1)), ((5, .35), (4, .4), (3, .25)), ((4, .35), (3, .45), (5, .2)),
        ((0, .45), (1, .4), (2, .15)))


def planks(pal, seed, w=N, h=N, off=0, upright=False):
    """Boards 4 px tall, their seams on rows where (y - off) % 4 is 3, a butt joint on each. Tones
    run 1 to 4 px along the grain."""
    if upright:
        return planks(pal, seed, h, w, off).transpose(Image.TRANSPOSE)
    rnd = random.Random(seed)
    img = new(w, h)
    for b in range(-1, h // 4 + 1):
        joint = rnd.randrange(w)
        for k in range(4):
            y, x = b * 4 + k + off, 0
            while x < w:
                t = pick(rnd, ROWS[k])
                for _ in range(rnd.randint(1, 4)):
                    P(img, x, y, pal[(3 if k == 0 else 2) if x == joint and k < 3 else t])
                    x += 1
    return img


def stripped(pal, seed, w=N, h=N, along_x=False):
    """A stripped log's side: streaks along the grain, each column a tone that wanders a step."""
    if along_x:
        return stripped(pal, seed, h, w).transpose(Image.TRANSPOSE)
    rnd = random.Random(seed)
    img = new(w, h)
    base = 3
    for x in range(w):
        base = max(1, min(4, base + rnd.choice((-1, -1, 0, 1, 1))))
        y = -rnd.randrange(6)
        while y < h:
            t = max(0, min(5, base + rnd.choice((-1, 0, 0, 0, 1))))
            for _ in range(rnd.randint(3, 9)):
                P(img, x, y, pal[t])
                y += 1
    return img


def cloth(seed, w=N, h=N):
    """White wool: soft rows of weave, a shade apart, broken up along them."""
    rnd = random.Random(seed)
    img = new(w, h)
    for y in range(h):
        x = 0
        while x < w:
            t = (3 if y % 2 else 2) + pick(rnd, ((0, .55), (1, .25), (-1, .2)))
            for _ in range(rnd.randint(1, 3)):
                P(img, x, y, WOOL[max(0, min(4, t))])
                x += 1
    return img


def ashlar(seed):
    """One dressed stone the block's size in vanilla's stone brick tones, shaded as its bricks are:
    a light top and left edge, darker down the face, a dark foot over a mortar row."""
    rnd = random.Random(seed)
    img = new()
    for y in range(N):
        for x in range(N):
            if y == 15:
                t = rnd.choice((0, 1, 1))
            elif x == 15:
                t = 0
            elif y == 14:
                t = 2
            elif y == 0 or x == 0:
                t = 6 if rnd.random() < 0.75 else 5
            else:
                t = pick(rnd, ((5, .3), (4, .4), (3, .3))) - (1 if y > 9 and rnd.random() < 0.5 else 0)
            P(img, x, y, STONE[t])
    return img


def bearing(img, block=SSPR, bush=SOAK):
    """A round bearing block in the middle, a bush 1 px round the bore, the bore the shaft's square."""
    for y in range(3, 13):
        for x in range(3, 13):
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            if r > 4.6:
                continue
            lit = -(dx + dy) / (r * math.sqrt(2))
            if 6 <= x <= 9 and 6 <= y <= 9:
                c = DARK if x == 9 or y == 9 else BORE  # the bore's far wall catches a little light
            elif 5 <= x <= 10 and 5 <= y <= 10:
                c = bush[5] if x == 5 or y == 5 else bush[0] if x == 10 or y == 10 else bush[3]
            elif r > 3.7:
                c = block[5] if lit > 0.3 else block[0] if lit < -0.3 else block[2]  # its edge
            else:
                c = block[4]
            P(img, x, y, c)


def casing(seed, with_bearing=False, across=False):
    """A stripped spruce frame round a sunk panel of spruce boards (upright, or across), a peg in
    each corner. Lit from the top left. joinery.py's gearbox, in the plain tier's timber."""
    img = new()
    grain = stripped(SSPR, seed + 1)
    rail = stripped(SSPR, seed + 2, along_x=True)
    boards = planks(SPRP, seed + 3, off=1, upright=not across)
    for y in range(N):
        for x in range(N):
            if x < 2 or x > 13 or y < 2 or y > 13:
                post = x < 2 or x > 13  # the posts run through, the rails butt into them
                c = (grain if post else rail).getpixel((x, y))[:3]
                if x == 0 or y == 0:
                    c = SSPR[5]  # the lit outer arris
                elif x == 15 or y == 15:
                    c = SSPR[0]
                if not post and x in (2, 13):
                    c = SSPR[0]  # the rail's end against the post
                if x in (1, 14) and 2 <= y <= 13 or y in (1, 14) and 2 <= x <= 13:
                    # the inner arris: lit on the bottom and right, where it faces the light
                    c = SSPR[5] if x == 14 or y == 14 else SSPR[1]
            else:
                c = boards.getpixel((x, y))[:3]
                c = SPRP[max(0, SPRP.index(c) - 2)]  # the panel is sunk: two tones down
                if x == 2 or y == 2:
                    c = RECESS  # in the frame's shadow
            P(img, x, y, c)
    for x, y in ((1, 1), (14, 1), (1, 14), (14, 14)):
        P(img, x, y, OAKP[5])  # an oak peg through each joint
    if with_bearing:
        bearing(img)
    return img


# ---- the couplings ----

WIN = (5, 3, 10, 12)  # the window in a coupling's side: columns and rows, both ends in


def window(img):
    """A dark opening with the shaft down its middle, shadowed under its top and left edges."""
    x1, y1, x2, y2 = WIN
    for y in range(y1, y2 + 1):
        for x in range(x1, x2 + 1):
            P(img, x, y, BORE if x == x1 or y == y1 else DARK)
    for y in range(y1, y2 + 1):
        P(img, 7, y, SOAK[4] if y > y1 else SOAK[0])
        P(img, 8, y, SOAK[1] if y > y1 else SOAK[0])
    # the opening's lip, lit where it faces the light
    for x in range(x1 - 1, x2 + 2):
        P(img, x, y2 + 1, SSPR[5])
        P(img, x, y1 - 1, SSPR[0])
    for y in range(y1 - 1, y2 + 2):
        P(img, x2 + 1, y, SSPR[5])
        P(img, x1 - 1, y, SSPR[0])


def jaw(img, top, teeth_row, teeth):
    """Half a dog clutch: an iron collar three rows tall from `top`, its teeth in `teeth_row`."""
    for y in range(top, top + 3):
        for x in range(5, 11):
            c = IRON[2]
            if x == 5:
                c = IRON[3]
            if x == 10:
                c = IRON[1]
            if y == top:
                c = IRON[3]
            if y == top + 2:
                c = IRON[1]
            P(img, x, y, c)
    for x in teeth:
        P(img, x, teeth_row, IRON[2] if x < 8 else IRON[1])


def clutch_side(engaged):
    """The clutch from its side, the input at the top: the fixed jaw on the input's shaft, the
    sliding jaw below it, meshed or drawn back 2 px, and the lever that throws it on the right."""
    img = casing(31)
    window(img)
    jaw(img, 4, 7, (5, 6, 9, 10))
    low = 8 if engaged else 10
    jaw(img, low, low - 1, (7, 8))
    if engaged:
        for x in (7, 8):
            P(img, x, 7, IRON[3])  # the teeth in mesh, bright where they rub
    g = low + 1  # the fork's groove in the sliding jaw
    for x in range(5, 11):
        P(img, x, g, IRON[0])
    for x in (11, 12):
        P(img, x, g, IRON[2])  # the lever, out over the panel
        P(img, x, g + 1, RECESS)
    P(img, 13, g, BRASS[3])  # and its knob
    P(img, 13, g + 1, BRASS[1])
    return img


def freewheel_side():
    """The freewheel from its side, the input at the top: a ratchet drum whose chevrons point the
    way power may go, and the pawl that drops into them, pivoted on the right."""
    img = casing(32)
    window(img)
    for y in range(4, 12):
        for x in range(5, 11):
            P(img, x, y, IRON[2] if x == 5 else IRON[0] if x == 10 else IRON[1])
    for t in (4, 8):
        for i, x in enumerate(range(5, 11)):
            d = min(i, 5 - i)
            P(img, x, t + d, IRON[3])
            P(img, x, t + d + 1, IRON[0])
    for x, y, c in ((13, 5, IRON[3]), (12, 6, IRON[2]), (11, 7, IRON[2]), (13, 6, RECESS), (12, 7, RECESS)):
        P(img, x, y, c)  # the pawl
    return img


# ---- the wall bearing ----

def wall_bearing_end():
    """A dressed stone with a round iron plate bolted on, an oak bush and the bore in its middle."""
    img = ashlar(41)
    for y in range(N):
        for x in range(N):
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            if r > 5.7:
                if math.hypot(dx - 1, dy - 1) <= 5.7:
                    P(img, x, y, STONE[1])  # the plate's shadow, down and right
                continue
            lit = -(dx + dy) / (r * math.sqrt(2))
            c = IRON[2]
            if r > 4.7:
                c = IRON[3] if lit > 0.3 else IRON[0] if lit < -0.3 else IRON[1]
            P(img, x, y, c)
    for x, y in ((4, 4), (11, 4), (4, 11), (11, 11)):
        P(img, x, y, IRON[3])  # a bolt in each quarter
        P(img, x + 1, y + 1, IRON[0])
    for y in range(5, 11):
        for x in range(5, 11):
            if 6 <= x <= 9 and 6 <= y <= 9:
                c = DARK if x == 9 or y == 9 else BORE
            else:
                c = SOAK[5] if x == 5 or y == 5 else SOAK[0] if x == 10 or y == 10 else SOAK[3]
            P(img, x, y, c)
    return img


# ---- the plain cogwheels ----

SMALL = {'lo': 2, 'hi': 14, 'o': 0, 'S': 16, 'arm': (2, 4)}
LARGE = {'lo': -4, 'hi': 20, 'o': -8, 'S': 32, 'arm': (3, 6)}


def cog_face(g, seed):
    """The disc from above: oak boards, a darker arris all round (nothing that turns is lit from one
    side), and four spruce battens pegged on in a # round the shaft."""
    S, o, lo, hi = g['S'], g['o'], g['lo'], g['hi']
    a0, a1 = g['arm']
    boards = planks(OAKP, seed, S, S, off=(lo - o) % 4)
    img = new(S, S)
    for z in range(S):
        for x in range(S):
            X, Z = x + o, z + o
            if not (lo <= X < hi and lo <= Z < hi):
                continue
            ax, az = abs(X + 0.5 - C), abs(Z + 0.5 - C)
            c = boards.getpixel((x, z))[:3]
            if X in (lo, hi - 1) or Z in (lo, hi - 1):
                c = OAKP[1]
            if a0 <= ax < a1:
                c = SPRP[6 - int(ax - a0) * 2]  # grain along the batten, lighter toward the shaft
            if a0 <= az < a1:
                c = SPRP[6 - int(az - a0) * 2]  # the battens along x lie on top
            if (a0 <= ax < a1 or a0 <= az < a1) and (X in (lo, hi - 1) or Z in (lo, hi - 1)):
                c = SPRP[0]
            if ax < a0 and az < a0:
                c = SOAK[1]  # under the shaft
            P(img, x, z, c)
    # pegs: where the battens cross, and a pixel in from each end
    n = int(C - a0 - 0.5)  # the batten's light row, the one nearest the shaft
    f = int(C + a0 - 0.5) + 1
    for a in (n, f):
        for b in (n, f, lo + 1, hi - 2):
            P(img, a - o, b - o, OAKP[6])
            P(img, b - o, a - o, OAKP[6])
    return img


def cog_side():
    """The disc's edge by height: rows 6 and 9 its arrises, 7 and 8 the boards' ends."""
    rnd = random.Random(52)
    img = new()
    for v in range(N):
        u = 0
        while u < N:
            t = 5 if v in (6, 9) else rnd.choice((3, 3, 4, 2))
            for _ in range(rnd.randint(1, 3)):
                P(img, u, v, OAKP[t])
                u += 1
    return img


def cog_teeth():
    """Spruce teeth, joinery.py's atlas: rows 0-1 a bar's top (the tips at either end), rows 2-4 its
    sides, its end grain at (0..1, 5..7)."""
    rnd = random.Random(53)
    img = new()
    for v in range(N):
        for u in range(N):
            tip = u in (0, 15)
            if v < 2:
                c = SPRP[6] if tip else (SPRP[5] if rnd.random() < 0.7 else SPRP[6])
            elif v < 5:
                c = (SPRP[5], SPRP[4], SPRP[3])[v - 2]
                if tip:
                    c = SPRP[5]
                elif rnd.random() < 0.2:
                    c = SPRP[2] if v == 4 else SPRP[4]
            else:
                c = SPRP[3]
            P(img, u, v, c)
    for u, v, t in ((0, 5, 3), (1, 5, 5), (0, 6, 1), (1, 6, 3), (0, 7, 1), (1, 7, 1)):
        P(img, u, v, SPRP[t])  # end grain: darker than the faces
    return img


# ---- the water wheel ----

def paddle_side():
    """A float: spruce boards along the axle (upright here), two battens nailed across them."""
    img = planks(SPRP, 61, upright=True)
    grain = stripped(SSPR, 62, along_x=True)
    for top in (3, 11):
        for x in range(N):
            P(img, x, top, SSPR[5])
            P(img, x, top + 1, grain.getpixel((x, top + 1))[:3])
            P(img, x, top + 2, SPRP[0])  # the batten's shadow
            if x % 4 == 1:
                P(img, x, top + 1, IRON[2])  # a nail a board
    return img


def spoke():
    """A squared spruce pole. The renderers stretch it along x, so each row is one tone: rows 0-1
    its sides, 2-3 its top and underside, and its end at (0..1, 4..5)."""
    img = stripped(SSPR, 64, along_x=True)
    for v, t in ((0, 4), (1, 2), (2, 5), (3, 3)):
        for u in range(N):
            P(img, u, v, SSPR[t])
    for u, v, t in ((0, 4, 3), (1, 4, 1), (0, 5, 1), (1, 5, 0)):
        P(img, u, v, SSPR[t])
    return img


HUB = jn.circle(6)   # the drum's round, 12 px across
HUB_Y = (1, 15)      # and its length along the axle
HOOPS = (3, 11)      # the rows a hoop starts on in the side: 2 px of iron and a row of shadow


def hub_end():
    """The drum from above: eight staves round a boss, a dark arris all round (it turns, so no light
    from one side), the staves' inner edge in shadow, the axle's place in the middle. Outside the
    round, which no face reads, is the arris's tone, so a mipmap has nothing clear to blend in."""
    img = new()
    for y in range(N):
        for x in range(N):
            if not jn.inside(HUB, x, y):
                P(img, x, y, SPRP[1])
                continue
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            a = math.atan2(dy, dx) / (2 * math.pi) * 8 + 0.5
            edge = not all(jn.inside(HUB, x + i, y + j) for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            c = SPRP[1] if edge else SPRP[5] if r > 3.6 else SPRP[3]
            if r > 4.2 and abs(a - round(a)) * 2 * math.pi * r / 8 < 0.5 and not edge:
                c = SPRP[1]  # a joint between staves
            if 2.9 < r <= 3.6:
                c = SPRP[0]  # the staves' inner edge, in shadow
            if max(abs(dx), abs(dy)) < 2:
                c = SOAK[1]  # under the axle
            P(img, x, y, c)
    return img


def hub_side():
    """The drum's side by height: spruce staves along the axle, two iron hoops with a rivet a stave."""
    img = planks(SPRP, 91, upright=True)
    for top in HOOPS:
        for x in range(N):
            P(img, x, top, IRON[3] if x % 4 == 1 else IRON[2])
            P(img, x, top + 1, IRON[1])
            P(img, x, top + 2, SPRP[0])  # the hoop's shadow
    return img


# ---- the windmill ----

def lattice(seed, upright):
    """Sailcloth laced into a spruce frame, a lath across its middle (or down it)."""
    img = cloth(seed)
    grain = stripped(SSPR, seed + 1)
    rail = stripped(SSPR, seed + 2, along_x=True)
    for y in range(N):
        for x in range(N):
            frame = x < 2 or x > 13 or y < 2 or y > 13
            lath = (x in (7, 8)) if upright else (y in (7, 8))
            if frame:
                c = (grain if x < 2 or x > 13 else rail).getpixel((x, y))[:3]
                if x == 0 or y == 0:
                    c = SSPR[5]
                elif x == 15 or y == 15:
                    c = SSPR[0]
            elif lath:
                c = SSPR[4] if (x == 7 if upright else y == 7) else SSPR[1]
            elif x == 2 or y == 2 or (x == 9 if upright else y == 9):
                c = WOOL[0]  # the frame's and the lath's shadow on the cloth
            else:
                continue
            P(img, x, y, c)
    for i in range(3, 13, 3):
        for x, y in ((i, 2), (2, i), (i, 13), (13, i)):
            if not ((x in (7, 8)) if upright else (y in (7, 8))):
                P(img, x, y, SSPR[2])  # the lacing, a stitch every 3 px
    return img


def windmill_sail():
    """The sail as the model reads it: rows 0-6 the cloth, row 0 against the stock and row 6 its
    hem, a lath every 8 px; row 7 the cloth's edge. The rest is cloth."""
    img = cloth(73)
    for x in range(N):
        P(img, x, 0, WOOL[0])
        P(img, x, 6, WOOL[1])
        P(img, x, 7, WOOL[1])
    for x in (4, 12):
        for y in range(7):
            P(img, x, y, SSPR[4] if y % 3 else SSPR[2])
            P(img, x + 1, y, WOOL[0])
    return img


def windmill_front():
    """The hub's nose in its casing: the windshaft's end, oak rings round a heart, bound in an iron
    band with a pin through its middle."""
    img = casing(74)
    for y in range(N):
        for x in range(N):
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            if r > 5.7:
                if math.hypot(dx - 1, dy - 1) <= 5.7 and 2 <= x <= 13 and 2 <= y <= 13:
                    P(img, x, y, BORE)  # its shadow on the panel
                continue
            lit = -(dx + dy) / (r * math.sqrt(2))
            if r > 4.7:
                c = IRON[3] if lit > 0.3 else IRON[0] if lit < -0.3 else IRON[2]  # the band
            else:
                ring = max(abs(dx), abs(dy))  # square rings, as a log's top has
                c = OAKP[(5, 2, 6, 4, 5)[min(4, int(ring))]]
            P(img, x, y, c)
    for x, y, t in ((7, 7, 3), (8, 7, 2), (7, 8, 2), (8, 8, 1)):
        P(img, x, y, IRON[t])
    return img


def fantail_side():
    """The fantail in its casing: eight vanes round an iron boss, in a round opening."""
    img = casing(75)
    for y in range(N):
        for x in range(N):
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            if r > 5.6:
                continue
            a = (math.atan2(dy, dx) / (2 * math.pi) * 8 + 0.2) % 1
            lit = -(dx + dy) / (r * math.sqrt(2))
            if r < 1.2:
                c = IRON[2]
            elif r > 4.7 and lit > 0.3:
                c = BORE  # the opening's edge in shadow
            elif a < 0.6 and r < 5.2:
                c = OAKP[6] if a < 0.2 else OAKP[4] if a < 0.4 else OAKP[2]  # a vane, its leading edge lit
            else:
                c = DARK
            P(img, x, y, c)
    P(img, 7, 7, IRON[3])
    return img


def baffle():
    """A spruce hurdle: the casing's frame and a stile, louvre boards with a gap under each."""
    img = casing(76)
    board = planks(SPRP, 77)
    for y in range(2, 14):
        for x in range(2, 14):
            if x in (7, 8):
                c = SSPR[4] if x == 7 else SSPR[1]
            elif (y - 2) % 3 == 2:
                c = (0, 0, 0, 0)
            else:
                c = SPRP[5] if (y - 2) % 3 == 0 else board.getpixel((x, y))[:3]
                if x in (2, 9):
                    c = SPRP[1]
            img.putpixel((x, y), c if len(c) == 4 else c + (255,))
    return img


# ---- the tachometer ----

# Vanilla's clock's outline, in brass, with a dial: o and s the lit and shaded rim, B and A the bezel,
# d the dial, t a tick, r the top of the scale, n the needle, h its boss.
TACHO = (
    '......oooo......',
    '....ooBBBBoo....',
    '...oBBddtdBBo...',
    '..oBdtddddtdBo..',
    '..oBddddddddrs..',
    '.oBddddddddnrBs.',
    '.oBtddddddnddrs.',
    '.oBddddddndddAs.',
    '.oBddddhhdddtAs.',
    '.oBddddhhddddAs.',
    '.osBddddddddAAs.',
    '..sABddddddAAs..',
    '..sAABBBBAAAAs..',
    '...sAAAAAAAss...',
    '....ssAAAAss....',
    '......ssss......',
)
DIAL = hexc('#efe6cc')


def tachometer():
    tones = {'o': BRASS[1], 's': BRASS[0], 'B': BRASS[4], 'A': BRASS[2], 'd': DIAL, 't': hexc('#8a7c5c'),
             'r': RED, 'n': hexc('#2a1a0c'), 'h': IRON[1]}
    img = new()
    for y, row in enumerate(TACHO):
        assert len(row) == N, (y, row)
        for x, ch in enumerate(row):
            if ch != '.':
                P(img, x, y, tones[ch])
    P(img, 7, 4, BRASS[3])
    return img


# ---- models ----

WHOLE = [0, 0, 16, 16]
SOLIDS = {
    'minecraft:block/cube_column': {'up': 'end', 'down': 'end', 'north': 'side', 'south': 'side', 'east': 'side', 'west': 'side'},
    'minecraft:block/cube_all': {f: 'all' for f in ('up', 'down', 'north', 'south', 'east', 'west')},
    'minecraft:block/cube': {f: f for f in ('up', 'down', 'north', 'south', 'east', 'west')},
    'minecraft:block/orientable': {'up': 'top', 'down': 'top', 'north': 'front', 'south': 'side', 'east': 'side', 'west': 'side'},
}


def tex(name):
    return 'concord:block/' + name


# The plain shaft's timber: vanilla's stripped oak log, by name. joinery.py's `axle` is the box that reads it.
AXLE = {'axle': 'minecraft:block/stripped_oak_log', 'end': 'minecraft:block/stripped_oak_log_top'}


def coupling(side):
    """A cube whose sides read `side` with its top turned toward north (the input) on every face."""
    faces = {'north': {'uv': WHOLE, 'texture': '#end', 'cullface': 'north'},
             'south': {'uv': WHOLE, 'texture': '#end', 'cullface': 'south'}}
    for f, turn in (('up', 0), ('down', 180), ('east', 90), ('west', 270)):
        faces[f] = {'uv': WHOLE, 'texture': '#side', 'cullface': f}
        if turn:
            faces[f]['rotation'] = turn
    return {'parent': 'minecraft:block/block',
            'textures': {'side': tex(side), 'end': tex('gearbox_end'), 'particle': tex('casing')},
            'elements': [jn.el((0, 0, 0), (16, 16, 16), faces)]}


def cog_model(g, plain, face):
    """The plain rotor's own boxes: the shaft, its disc and teeth reading by where they sit."""
    o, S = g['o'], g['S']
    lo, hi = (g['lo'], 6, g['lo']), (g['hi'], 10, g['hi'])
    faces = {f: {'uv': jn.box_uv(f, lo, hi, o, S), 'texture': '#face'} for f in ('up', 'down')}
    faces.update({s: {'uv': jn.box_uv(s, lo, hi, o, S), 'texture': '#side'} for s in jn.SIDES})
    return {'textures': {**AXLE, 'face': tex(face), 'side': tex('cog_side'), 'teeth': tex('cog_teeth'),
                         'particle': 'minecraft:block/oak_planks'},
            'elements': [jn.axle(), jn.el(lo, hi, faces)] + jn.teeth_from(plain)}


def by_place(lo, hi, texture, sides=None):
    """A box whose faces read one texture by where they sit in the block."""
    return jn.el(lo, hi, {f: {'uv': jn.box_uv(f, lo, hi), 'texture': texture}
                          for f in ('north', 'south', 'east', 'west', 'up', 'down')})


def hub_model():
    """The water wheel's hub, along Y as the renderer turns it: the shaft's own box in oak, so shafts
    meet it, through a drum of stepped boxes. block/block gives the item its turn in a slot."""
    drum = []
    for x1, z1, x2, z2 in jn.boxes(HUB):
        lo, hi = (x1, HUB_Y[0], z1), (x2, HUB_Y[1], z2)
        f = {s: {'uv': jn.box_uv(s, lo, hi), 'texture': '#side'} for s in jn.SIDES}
        f.update({s: {'uv': jn.box_uv(s, lo, hi), 'texture': '#top'} for s in ('up', 'down')})
        drum.append(jn.el(lo, hi, f))
    return {'parent': 'minecraft:block/block',
            'textures': {**AXLE, 'side': tex('wheel_hub_side'), 'top': tex('wheel_hub_end'), 'particle': tex('wheel_hub_side')},
            'elements': [jn.axle()] + drum}


def models(plain):
    spoke_faces = {**{f: {'uv': [0, 0, 16, 2], 'texture': '#spoke'} for f in ('north', 'south')},
                   **{f: {'uv': [0, 2, 16, 4], 'texture': '#spoke'} for f in ('up', 'down')},
                   **{f: {'uv': [0, 4, 2, 6], 'texture': '#spoke'} for f in ('east', 'west')}}
    with open(os.path.join(ASSETS, 'models', 'block', 'windmill_sail.json')) as fh:
        sail = json.load(fh)  # its boxes and uv stay; only what they read changes
    sail['textures'] = {'cloth': tex('windmill_sail'), 'frame': tex('wheel_spoke'), 'particle': tex('windmill_sail')}
    side = {f: tex('casing') for f in ('east', 'west', 'up', 'down')}
    return {
        'shaft_rotor': {'textures': {**AXLE, 'particle': AXLE['axle']}, 'elements': [jn.axle()]},
        'gearbox': {'parent': 'minecraft:block/cube_column', 'textures': {'side': tex('gearbox_side'), 'end': tex('gearbox_end')}},
        'clutch': coupling('clutch_side'),
        'clutch_off': coupling('clutch_side_off'),
        'freewheel': coupling('freewheel_side'),
        'wall_bearing': {'parent': 'minecraft:block/cube_column',
                         'textures': {'side': 'minecraft:block/stone_bricks', 'end': tex('wall_bearing_end')}},
        'cogwheel_rotor': cog_model(SMALL, plain['cogwheel_rotor'], 'cog_face'),
        'large_cogwheel_rotor': cog_model(LARGE, plain['large_cogwheel_rotor'], 'large_cog_face'),
        'paddle': {'parent': 'minecraft:block/cube_column', 'textures': {'side': tex('paddle_side'), 'end': 'minecraft:block/spruce_planks'}},
        'wheel_paddle': {'textures': {'board': tex('paddle_side'), 'particle': tex('paddle_side')},
                         'elements': [by_place((2, 1, 7), (14, 15, 9), '#board')]},
        'wheel_hub': hub_model(),
        'wheel_spoke': {'textures': {'spoke': tex('wheel_spoke'), 'particle': tex('wheel_spoke')},
                        'elements': [jn.el((8, 7, 7), (24, 9, 9), spoke_faces)]},
        'windmill': {'parent': 'minecraft:block/cube',
                     'textures': {'particle': tex('casing'), 'north': tex('windmill_front'), 'south': tex('gearbox_end'), **side}},
        'sail': {'parent': 'minecraft:block/cube_column', 'textures': {'side': tex('sail_side'), 'end': tex('sail_end')}},
        'windmill_sail': sail,
        'fantail': {'parent': 'minecraft:block/cube',
                    'textures': {'particle': tex('casing'), 'up': tex('casing'), 'down': tex('gearbox_end'),
                                 **{f: tex('fantail_side') for f in ('north', 'south', 'east', 'west')}}},
        'baffle': {'parent': 'minecraft:block/cube_all', 'render_type': 'minecraft:cutout', 'textures': {'all': tex('baffle')}},
    }


def dump(model):
    if 'elements' not in model:
        return json.dumps(model, indent=2) + '\n'
    head = ''.join(f'  "{k}": {json.dumps(model[k])},\n' for k in ('parent', 'render_type') if k in model)
    return jn.dump(model).replace('{\n', '{\n' + head, 1)


def textures():
    return {
        'casing': casing(11),
        'gearbox_side': casing(12, with_bearing=True),
        'gearbox_end': casing(13, with_bearing=True, across=True),
        'clutch_side': clutch_side(True),
        'clutch_side_off': clutch_side(False),
        'freewheel_side': freewheel_side(),
        'wall_bearing_end': wall_bearing_end(),
        'cog_face': cog_face(SMALL, 51),
        'large_cog_face': cog_face(LARGE, 54),
        'cog_side': cog_side(),
        'cog_teeth': cog_teeth(),
        'paddle_side': paddle_side(),
        'wheel_spoke': spoke(),
        'wheel_hub_side': hub_side(),
        'wheel_hub_end': hub_end(),
        'windmill_front': windmill_front(),
        'sail_side': lattice(71, upright=False),
        'sail_end': lattice(78, upright=True),
        'windmill_sail': windmill_sail(),
        'fantail_side': fantail_side(),
        'baffle': baffle(),
    }


# ---- checks ----

def vanilla_jar():
    jars = glob.glob(os.path.join(ROOT, 'build', 'moddev', 'artifacts', '*minecraft-resources*.jar'))
    return zipfile.ZipFile(jars[0]) if jars else None


def vanilla_png(jar, path):
    return Image.open(io.BytesIO(jar.read(f'assets/minecraft/textures/{path}.png'))).convert('RGBA')


def check(made, icon, mods):
    """Nothing green or orange (those mean in and out), only the baffle has holes, every model names
    a texture that's written or already there and keeps its uv in it, the clutch's two states differ,
    and (with the jar) every palette is vanilla's and the tachometer has vanilla's clock's outline."""
    for name, img in {**made, 'tachometer': icon}.items():
        for r, g, b, a in img.getdata():
            if not a:
                continue
            assert not (g > r + 20 and g > b + 20), (name, 'green', (r, g, b))
            assert not (r > 200 and g < 0.72 * r and b < 0.5 * r), (name, 'orange', (r, g, b))
        holes = sum(1 for p in img.getdata() if p[3] == 0)
        if name in ('cog_face', 'large_cog_face', 'tachometer'):
            continue
        assert (holes > 0) == (name == 'baffle'), (name, holes)
    assert made['clutch_side'].tobytes() != made['clutch_side_off'].tobytes()
    for name, m in mods.items():
        for key, ref in m['textures'].items():
            ns, path = ref.split(':')
            assert ns == 'minecraft' or path.split('/')[-1] in made \
                or os.path.exists(os.path.join(ASSETS, 'textures', path + '.png')), (name, ref)
        for e in m.get('elements', ()):
            for f in e['faces'].values():
                assert f['texture'].lstrip('#') in m['textures'], (name, f)
                assert all(0 <= v <= 16 for v in f['uv']), (name, f)
    # The hub: the shaft's box for an axle, the drum inside the block and clear of both ends. The
    # spoke starts inside it, so it comes out through the staves.
    hub, sp = mods['wheel_hub']['elements'], mods['wheel_spoke']['elements'][0]
    assert (hub[0]['from'], hub[0]['to']) == ([6, 0, 6], [10, 16, 10]), hub[0]
    # Every shaft reads the log a texel a pixel: a 4 px strip down each long face, 4 x 4 of end grain.
    for name in ('shaft_rotor', 'cogwheel_rotor', 'large_cogwheel_rotor', 'wheel_hub'):
        faces = mods[name]['elements'][0]['faces']
        assert all(faces[s] == {'uv': [6, 0, 10, 16], 'texture': '#axle'} for s in jn.SIDES), (name, faces)
        assert all(faces[s] == {'uv': [6, 6, 10, 10], 'texture': '#end'} for s in ('up', 'down')), (name, faces)
    for e in hub[1:]:
        assert all(2 <= v <= 14 for v in (e['from'][0], e['from'][2], e['to'][0], e['to'][2])), e
        assert (e['from'][1], e['to'][1]) == HUB_Y, e
    assert sp['from'][0] < 14, sp  # it starts under the staves
    assert HOOPS[0] + 3 <= 16 - sp['to'][1] and 16 - sp['from'][1] <= HOOPS[1], sp  # and comes out between the hoops
    jar = vanilla_jar()
    if jar:
        for name, pal in MEASURED.items():
            have = {p[:3] for p in vanilla_png(jar, 'block/' + name).getdata()}
            assert set(pal) <= have, (name, set(pal) - have)
        clock = vanilla_png(jar, 'item/clock_00')
        for y in range(N):
            for x in range(N):
                assert (clock.getpixel((x, y))[3] > 0) == (icon.getpixel((x, y))[3] > 0), ('tachometer', x, y)


# ---- the sheets ----

GREY = (0x8b, 0x8b, 0x8b, 255)
I3 = [[1, 0, 0], [0, 1, 0], [0, 0, 1]]


def git_bytes(path):
    """A file as it is in the last commit: the sheet's "before"."""
    return subprocess.run(['git', 'show', 'HEAD:' + path], cwd=ROOT, capture_output=True, check=True).stdout


class Source:
    """Textures and models by name: what this script made (after), or the last commit's (before)."""

    def __init__(self, made=None, mods=None):
        self.made, self.mods, self.jar, self.cache = made, mods, vanilla_jar(), {}
        src = self

        class Tex(dict):
            def __missing__(self, ref):
                self[ref] = src.texture(ref)
                return self[ref]
        self.T = Tex()

    def texture(self, ref):
        ns, path = ref.split(':')
        name = path.split('/')[-1]
        if ns == 'concord':
            if self.made is not None and name in self.made:
                return self.made[name]
            if self.made is None:
                return Image.open(io.BytesIO(git_bytes(f'src/main/resources/assets/concord/textures/{path}.png'))).convert('RGBA')
            return Image.open(os.path.join(ASSETS, 'textures', path + '.png')).convert('RGBA')
        if self.jar:
            return vanilla_png(self.jar, path).crop((0, 0, N, N))
        return Image.new('RGBA', (N, N), SPRP[3] + (255,))

    def model(self, name):
        if name in self.cache:
            return self.cache[name]
        if self.mods is not None and name in self.mods:
            m = self.mods[name]
        elif self.mods is None:
            m = json.loads(git_bytes(f'src/main/resources/assets/concord/models/block/{name}.json'))
        else:
            with open(os.path.join(ASSETS, 'models', 'block', name + '.json')) as fh:
                m = json.load(fh)
        self.cache[name] = out = self.expand(m)
        return out

    def expand(self, m):
        t = dict(m.get('textures', {}))
        if 'elements' in m:
            return {'textures': t, 'elements': m['elements']}
        parent = m['parent']
        if parent in SOLIDS:
            faces = {f: {'uv': WHOLE, 'texture': '#' + k} for f, k in SOLIDS[parent].items()}
            return {'textures': t, 'elements': [jn.el((0, 0, 0), (16, 16, 16), faces)]}
        base = self.model(parent.split('/')[-1])
        return {'textures': {**base['textures'], **t}, 'elements': base['elements']}


def turn(x, y):
    """A blockstate's turn as vanilla bakes it: model to world."""
    return jn.roty(math.radians(-y)) @ jn.rotx(math.radians(-x))


def stretched(model, r):
    """A model stretched along x from the block's middle, as the renderers do a spoke."""
    out = {'textures': model['textures'], 'elements': []}
    for e in model['elements']:
        f, t = list(e['from']), list(e['to'])
        f[0], t[0] = 8 + (f[0] - 8) * r, 8 + (t[0] - 8) * r
        out['elements'].append({**e, 'from': f, 'to': t})
    return out


def ring(r):
    return [(a, c) for a in range(-r, r + 1) for c in range(-r, r + 1) if abs(math.hypot(a, c) - r) < 0.5]


def wheel(src, hub, r, at=(0, 0, 0), spin=0.0):
    """A water wheel on a z axle, as WheelRenderer builds it."""
    import numpy as np
    A = jn.rotx(math.pi / 2) @ jn.roty(spin)
    scene = [(hub, src.T, at, A)]
    for a, c in ring(r):
        d = math.hypot(a, c)
        M = A @ jn.roty(math.atan2(-c, a))
        scene.append((src.model('wheel_paddle'), src.T, tuple(np.array(at) + M @ np.array((16 * d, 0, 0))), M))
        scene.append((stretched(src.model('wheel_spoke'), d), src.T, at, M))
    return scene


def mill(src, length, at=(0, 0, 0), spin=0.3):
    """A windmill's stocks and sails on a z axle, as WindmillRenderer builds them."""
    import numpy as np
    scene = []
    for arm in range(4):
        M = jn.rotx(math.pi / 2) @ jn.roty(spin + arm * math.pi / 2)
        scene.append((stretched(src.model('wheel_spoke'), length + 0.5), src.T, at, M))
        for k in range(1, length + 1):
            scene.append((src.model('windmill_sail'), src.T, tuple(np.array(at) + M @ np.array((16 * k, 0, 0))), M))
    return scene


TURNING = {'up': 1.0, 'down': 0.9, 'north': 0.9, 'south': 0.9, 'east': 0.75, 'west': 0.75}


def shot(scene, turning=False, **how):
    """A scene traced and cut to what's in it. The tracer shades a face by its name, which is wrong for
    what a renderer has turned (a sail's lit face is its model's underside), so those are shaded gently."""
    keep = jn.SHADE
    jn.SHADE = TURNING if turning else keep
    try:
        img = jn.trace(scene, **how)
    finally:
        jn.SHADE = keep
    return img.crop(img.getbbox())


def label(img, text, k=1):
    """An image with a line of text over it."""
    d = ImageDraw.Draw(Image.new('RGBA', (1, 1)))
    w = int(d.textlength(text)) + 2
    out = Image.new('RGBA', (max(img.width, w), img.height + 12), (0, 0, 0, 0))
    ImageDraw.Draw(out).text((0, 0), text, fill=(20, 20, 20, 255))
    out.alpha_composite(img, (0, 12))
    return out


def row(items, gap=10):
    W = sum(v.width for v in items) + gap * (len(items) - 1)
    im = Image.new('RGBA', (W, max(v.height for v in items)), (0, 0, 0, 0))
    x = 0
    for v in items:
        im.alpha_composite(v, (x, im.height - v.height))
        x += v.width + gap
    return im


def stack(rows, path, gap=14):
    W = max(r.width for r in rows) + 16
    im = Image.new('RGBA', (W, sum(r.height for r in rows) + gap * (len(rows) + 1)), GREY)
    y = gap
    for r in rows:
        im.alpha_composite(r, (8, y))
        y += r.height + gap
    im.save(path)


def big(img, k):
    return img.resize((img.width * k, img.height * k), Image.NEAREST)


def refs_of(model):
    """The textures a model shows, in the order its faces name them, once each."""
    seen = []
    for e in model['elements']:
        for f in e['faces'].values():
            ref = f['texture'].lstrip('#')
            while model['textures'][ref].startswith('#'):
                ref = model['textures'][ref].lstrip('#')
            if model['textures'][ref] not in seen:
                seen.append(model['textures'][ref])
    return seen


BLOCKS = (('gearbox', 'gearbox'), ('clutch', 'clutch'), ('clutch, let go', 'clutch_off'), ('freewheel', 'freewheel'),
          ('wall bearing', 'wall_bearing'), ('cogwheel', 'cogwheel_rotor'), ('large cogwheel', 'large_cogwheel_rotor'),
          ('paddle', 'paddle'), ('windmill', 'windmill'), ('sail', 'sail'), ('fantail', 'fantail'), ('baffle', 'baffle'),
          ('step-up gearbox', 'step_up_gearbox'))


def line(src):
    """Shafts along x through a wall bearing in a stone brick wall into a gearbox, a clutch, a freewheel
    and a cogwheel; a let-go clutch and a step-up gearbox on a second line."""
    ax = jn.rotz(-math.pi / 2)
    T = src.T
    wall = {'textures': {'all': 'minecraft:block/stone_bricks'},
            'elements': [jn.el((0, 0, 0), (16, 16, 16), {f: {'uv': WHOLE, 'texture': '#all'} for f in SOLIDS['minecraft:block/cube']})]}
    s = []
    for x, name, M in ((0, 'shaft_rotor', ax), (1, 'shaft_rotor', ax), (2, 'wall_bearing', turn(90, 90)), (3, 'shaft_rotor', ax),
                       (4, 'gearbox', I3), (5, 'clutch', turn(0, 270)), (6, 'shaft_rotor', ax), (7, 'freewheel', turn(0, 270)),
                       (8, 'cogwheel_rotor', ax)):
        s.append((src.model(name), T, (16 * x, 0, 0), M))
    for y, z in ((1, 0), (-1, 0), (0, 1), (1, 1), (-1, 1), (0, 2), (1, 2), (-1, 2), (0, 3), (1, 3), (-1, 3)):
        s.append((wall, T, (32, 16 * y, 16 * z), I3))
    s.append((src.model('shaft_rotor'), T, (64, 0, 16), jn.rotx(math.pi / 2)))
    s.append((src.model('gearbox'), T, (64, 0, 32), I3))
    for x, name, M in ((5, 'shaft_rotor', ax), (6, 'clutch_off', turn(0, 270)), (7, 'step_up_gearbox', turn(0, 90)), (8, 'shaft_rotor', ax)):
        s.append((src.model(name), T, (16 * x, 0, 32), M))
    return s


def sheet(out, made, icon, mods, gear_icons):
    import numpy as np
    before, after = Source(), Source(made, mods)
    jar = before.jar
    rows = []
    # Vanilla's materials beside ours.
    mats = []
    if jar:
        for n in ('oak_planks', 'spruce_planks', 'stripped_oak_log', 'stripped_spruce_log', 'stone_bricks', 'white_wool', 'iron_bars', 'anvil'):
            mats.append(label(big(vanilla_png(jar, 'block/' + n).crop((0, 0, N, N)), 4), 'mc ' + n[:11]))
    for n, img in (('oak boards', planks(OAKP, 1)), ('spruce', planks(SPRP, 2)), ('str. oak', stripped(SOAK, 3)),
                   ('str. spruce', stripped(SSPR, 4)), ('stone', ashlar(5)), ('cloth', cloth(6)), ('casing', made['casing'])):
        mats.append(label(big(img, 4), n))
    rows.append(row(mats))
    # Each block: its faces and a cube, before then after.
    for half in (BLOCKS[:7], BLOCKS[7:]):
        tiles = []
        for name, model in half:
            pair = []
            for src in (before, after):
                m = src.model(model)
                flat = [big(src.T[r], 3 if src.T[r].width == N else 2) for r in refs_of(m) if not r.startswith('minecraft:block/stripped_oak')]
                cube = shot([(m, src.T, (0, 0, 0), np.eye(3))], k=4)
                pair.append(row([cube] + flat[:3], gap=3))
            both = Image.new('RGBA', (max(p.width for p in pair), pair[0].height + pair[1].height + 4), (0, 0, 0, 0))
            both.alpha_composite(pair[0], (0, 0))
            both.alpha_composite(pair[1], (0, pair[0].height + 4))
            tiles.append(label(both, name + ': before / after'))
        rows.append(row(tiles, gap=16))
    # Assembled: the line, a wheel, a mill, a mill with its fantail.
    for src, word in ((before, 'before'), (after, 'after')):
        hubm = src.model('wheel_hub')
        cap = [(src.model('windmill'), src.T, (0, 0, 0), np.eye(3))]
        tail = [(src.model('windmill'), src.T, (0, 0, 0), np.eye(3)), (src.model('fantail'), src.T, (0, 0, 16), np.eye(3)),
                (src.model('shaft_rotor'), src.T, (0, -16, 0), np.eye(3))]
        rows.append(row([
            label(shot(line(src), view=(0.7, 0.8, -1), k=4), word + ': shafts through a wall bearing, gearbox, clutch, freewheel'),
            label(shot(wheel(src, hubm, 2, spin=0.2), turning=True, view=(0.8, 0.5, -1), k=3), word + ': wheel'),
            label(shot(cap + mill(src, 2), turning=True, view=(0.7, 0.5, -1), k=3), word + ': windmill'),
            label(shot(tail + mill(src, 3, at=(0, 0, -16)), turning=True, view=(1, 0.5, -0.6), k=3), word + ': with fantail'),
        ], gap=16))
    # Icons at 1x and 2x: the flat ones, and the blocks as the inventory turns them.
    old = [Image.open(io.BytesIO(git_bytes(f'src/main/resources/assets/concord/textures/item/{n}.png'))).convert('RGBA')
           for n in ('shaft', 'cogwheel', 'large_cogwheel')]
    old.append(vanilla_png(jar, 'item/clock_00') if jar else new())
    newi = [gear_icons[n] for n in ('shaft', 'cogwheel', 'large_cogwheel')] + [icon]

    def slots(src, flats, k):
        s = [flats_i.resize((N * k, N * k), Image.NEAREST) for flats_i in flats]
        for _, model in BLOCKS:
            t = shot([(src.model(model), src.T, (0, 0, 0), np.eye(3))], view=(1, 0.82, -1), k=8)
            s.append(t.resize((max(1, t.width * k // 12), max(1, t.height * k // 12)), Image.BOX))
        tile = Image.new('RGBA', ((18 * k) * len(s), 18 * k), (0xc6, 0xc6, 0xc6, 255))
        for i, im in enumerate(s):
            tile.alpha_composite(im, (i * 18 * k + (18 * k - im.width) // 2, (18 * k - im.height) // 2))
        return tile
    rows.append(row([label(slots(before, old, 1), 'icons before, 1x'), label(slots(after, newi, 1), 'after, 1x')]))
    rows.append(row([label(slots(before, old, 2), 'icons before, 2x'), label(slots(after, newi, 2), 'after, 2x')]))
    rows.append(row([label(big(a, 6), 'before') for a in old] + [label(big(a, 6), 'after') for a in newi]))
    stack(rows, os.path.join(out, '_kinetics.png'))
    return after


# ---- the water wheel's hub: its sheet, with the two ways not picked (those are never written out) ----

def hub_textures():
    t = {}
    # A: an oak log, squared, its bark on.
    img = new()
    for y in range(N):
        for x in range(N):
            ring = max(abs(x + 0.5 - C), abs(y + 0.5 - C))
            P(img, x, y, OAKP[(5, 5, 2, 6, 4, 0, 0, 0)[int(ring)]] if ring < 5 else (0, 0, 0, 0))
    t['hub_log_end'] = img
    # C: a stripped drum between two cheeks.
    rows_ = jn.circle(7)
    img = planks(OAKP, 92)
    for y in range(N):
        for x in range(N):
            dx, dy = x + 0.5 - C, y + 0.5 - C
            r = math.hypot(dx, dy)
            if not jn.inside(rows_, x, y):
                img.putpixel((x, y), (0, 0, 0, 0))
            elif not all(jn.inside(rows_, x + i, y + j) for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                P(img, x, y, OAKP[1])
            elif r < 3.6:
                P(img, x, y, SPRP[1] if r > 2.8 else SPRP[5])
            elif abs(r - 5.2) < 0.5 and (round(math.degrees(math.atan2(dy, dx))) % 45) < 12:
                P(img, x, y, IRON[2])
            if max(abs(dx), abs(dy)) < 2:
                P(img, x, y, SOAK[1])
    t['hub_cheek'] = img
    img = stripped(SSPR, 93)
    for x in range(N):
        for y in (2, 13):
            P(img, x, y, OAKP[5])
        for y in (3, 12):
            P(img, x, y, OAKP[2])
    t['hub_reel_side'] = img
    return t


def hub_others(axle):
    base = {'axle': 'minecraft:block/stripped_oak_log', 'end': 'minecraft:block/stripped_oak_log_top'}

    def box(lo, hi, side, end):
        f = {s: {'uv': jn.box_uv(s, lo, hi), 'texture': side} for s in jn.SIDES}
        f.update({s: {'uv': jn.box_uv(s, lo, hi), 'texture': end} for s in ('up', 'down')})
        return jn.el(lo, hi, f)

    def hoops(lo, hi, ys):
        out = []
        for y in ys:
            f = {s: {'uv': [0, 0, 11, 1], 'texture': '#hoop'} for s in jn.SIDES}
            f['up'] = f['down'] = {'uv': [0, 2, 11, 13], 'texture': '#hoop'}
            out.append(jn.el((lo, y, lo), (hi, y + 1.5, hi), f))
        return out
    log = {'textures': {**base, 'bark': 'minecraft:block/oak_log', 'top': tex('hub_log_end'), 'hoop': tex('joinery_hoop')},
           'elements': [axle, box((3, 1, 3), (13, 15, 13), '#bark', '#top')] + hoops(2.5, 13.5, (3, 11.5))}
    reel = {'textures': {**base, 'side': tex('hub_reel_side'), 'top': tex('hub_cheek'), 'edge': tex('cog_side')},
            'elements': [axle] + [box((x1, 3, z1), (x2, 13, z2), '#side', '#top') for x1, z1, x2, z2 in jn.boxes(jn.circle(4))]
            + [box((x1, y, z1), (x2, y + 2, z2), '#side', '#top') for y in (1, 13) for x1, z1, x2, z2 in jn.boxes(jn.circle(7))]}
    return (('not picked, A: a squared oak log, iron bands', log), ('not picked, C: a stripped drum between two cheeks', reel))


def hub_sheet(out, after):
    """The hub as it was written to `out` (the file is read back, so the model traced is the real one):
    whole wheels at radius 1 and 2, the hub between two shafts, the item; then the same views of the last
    commit's hub and the two ways not picked."""
    import numpy as np
    with open(os.path.join(out, 'models', 'block', 'wheel_hub.json')) as fh:
        real = after.expand(json.load(fh))
    after.made = {**after.made, **hub_textures()}
    Z = jn.rotx(math.pi / 2)  # the renderer's turn onto a z axle
    shaft = after.model('shaft_rotor')

    def on_shafts(hub):
        return [(hub, after.T, (0, 0, 0), Z), (shaft, after.T, (0, 0, -16), Z), (shaft, after.T, (0, 0, 16), Z)]
    rows = [label(row([
        label(shot(wheel(after, real, 1, spin=0.0), turning=True, view=(0, 0.02, -1), k=5), 'radius 1, face on'),
        label(shot(wheel(after, real, 1, spin=0.0), turning=True, view=(0.9, 0.5, -1), k=5), 'radius 1'),
        label(shot(wheel(after, real, 1, spin=0.4), turning=True, view=(1, 0.3, -0.15), k=5), 'radius 1, nearly edge on'),
        label(shot(wheel(after, real, 2, spin=0.2), turning=True, view=(0, 0.02, -1), k=3), 'radius 2, face on'),
        label(shot(wheel(after, real, 2, spin=0.2), turning=True, view=(0.9, 0.5, -1), k=3), 'radius 2'),
    ], gap=20), 'as it is: a built-up drum of staves, two hoops (models/block/wheel_hub.json, read back)'), label(row([
        label(shot(wheel(after, real, 1, spin=0.0)[:1] + [s for s in wheel(after, real, 1, spin=0.0) if s[0] is not real
                                                         and s[0] is not after.model('wheel_paddle')],
                   turning=True, view=(0.6, 0.5, -1), k=10), 'where the spokes leave the drum'),
        label(shot(on_shafts(real), view=(1, 0.6, -0.7), k=8), 'between two shafts'),
        label(shot([(real, after.T, (0, 0, 0), Z)], view=(0.9, 0.5, -1), k=10), 'alone'),
        label(shot([(real, after.T, (0, 0, 0), jn.rotz(-math.pi / 2))], view=(0.9, 0.5, -1), k=10), 'axis x'),
        label(shot([(real, after.T, (0, 0, 0), np.eye(3))], view=(1, 0.82, -1), k=10), 'axis y'),
        label(shot([(real, after.T, (0, 0, 0), np.eye(3))], view=(1, 0.82, -1), k=4), 'the item'),
        label(big(after.T[tex('wheel_hub_side')], 6), 'wheel_hub_side'),
        label(big(after.T[tex('wheel_hub_end')], 6), 'wheel_hub_end'),
    ], gap=20), 'the hub')]
    before = Source()
    for name, src, hub in (('the last commit\'s', before, before.model('wheel_hub')),) + tuple(
            (n, after, h) for n, h in hub_others(real['elements'][0])):
        rows.append(label(row([
            shot(wheel(src, hub, 2, spin=0.2), turning=True, view=(0, 0.02, -1), k=3),
            shot(wheel(src, hub, 2, spin=0.2), turning=True, view=(0.9, 0.5, -1), k=3),
            shot(wheel(src, hub, 1, spin=0.0), turning=True, view=(0.9, 0.5, -1), k=5),
            shot([(hub, src.T, (0, 0, 0), Z)], view=(0.9, 0.5, -1), k=10),
            shot([(hub, src.T, (0, 0, 0), np.eye(3))], view=(1, 0.82, -1), k=6),
        ], gap=20), name + ' (radius 2 face on and from an angle, radius 1, the hub alone, the item)'))
    stack(rows, os.path.join(out, '_wheel_hubs.png'))


# ---- main ----

def main(out):
    import gears
    made, icon = textures(), tachometer()
    plain = {n: jn.plain_rotor(n) for n in ('cogwheel_rotor', 'large_cogwheel_rotor')}
    mods = models(plain)
    check(made, icon, mods)
    for sub in ('textures/block', 'textures/item', 'models/block', 'models/item'):
        os.makedirs(os.path.join(out, *sub.split('/')), exist_ok=True)
    for name, img in made.items():
        img.save(os.path.join(out, 'textures', 'block', name + '.png'))
    icon.save(os.path.join(out, 'textures', 'item', 'tachometer.png'))
    for name, m in mods.items():
        with open(os.path.join(out, 'models', 'block', name + '.json'), 'w', newline='\n') as fh:
            fh.write(dump(m))
    with open(os.path.join(out, 'models', 'item', 'tachometer.json'), 'w', newline='\n') as fh:
        fh.write(json.dumps({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/tachometer'}}, indent=2) + '\n')
    try:
        import numpy  # noqa: F401
    except ImportError:
        return
    after = sheet(out, made, icon, mods, gears.icons())
    hub_sheet(out, after)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
