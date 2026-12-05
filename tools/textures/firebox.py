"""Concord firebox textures: a fire brick box in an iron angle frame, a cast iron fire door on its front.

python tools/textures/firebox.py <dir> writes, for textures/block: firebox_side.png (a lone side: a 2 px iron
band on all four edges, brick inside), firebox_side_mid.png (the same joined left and right: no side bands, tiles
along x), firebox_front.png and firebox_front_on.png (the side with the fire door in it, cold and lit),
firebox_top.png (a 2 px iron ring round a brick cap), firebox_top_mid.png (the cap with no ring, tiles both
ways) and firebox_bottom.png (plain brick). Also _firebox.png at 8x: each face, a row of three joined
and a lone one (front elevations, tops and cubes). Copy the PNGs into
src/main/resources/assets/concord/textures/block.

The block model cuts each face into strips and samples them from these, so the layout is a contract:
- Every band and the ring are 2 px: rows 0-1 and 14-15, and on side and top columns 0-1 and 14-15.
- side_mid has the same top and bottom band as side and no side bands; its columns 2-13 are side's.
- front and front_on keep the door inside columns 3-12; outside it they are side, pixel for pixel.
- The top's ring is one tone, so it looks the same turned by any quarter and its 2 x 2 corners are the same
  as its straight run (rivets at 4 and 11 along each edge). top_mid's columns and rows 2-13 are the top's,
  and the whole of top_mid looks the same turned by any quarter, colours and all, because the model turns
  its edge strips too: so the cap has no light from one side.
"""
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from blocks import BRICK, MORTAR, iso  # noqa: E402

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cols):
    return [hexc(c) for c in cols]


# Cast iron, shared with pump.py and boiler.py, and brass for the latch.
IRON = R('#2c2c30', '#4a4a52', '#5a5a62', '#74747e', '#8a8a94')
BRASS = R('#4a3410', '#7a5a1e', '#a8822e', '#cfa84a', '#ead27a')
GAP = hexc('#141216')  # the dark behind the door's gaps and vents
FLAME = R('#3a0a04', '#8a1e08', '#c8420e', '#ee7a1a', '#ffb83a', '#fff09a')  # the oven's fire, from blocks.py

RIVETS = (4, 11)  # along every band, as columns (or rows on the side bands)
RING = IRON[2]  # the top's ring


def grid(c=None):
    return [[c] * N for _ in range(N)]


def copy(px):
    return [row[:] for row in px]


def mix(a, b, t):
    return tuple(int(p + (q - p) * t) for p, q in zip(a, b))


def shade(c, k):
    return tuple(max(0, min(255, int(v * k))) for v in c)


def brick_tone(rnd):
    """One brick's own colour: most the middle of the ramp, a few a step off, some a touch darker or lighter."""
    base = BRICK[2] if rnd.random() < 0.6 else BRICK[rnd.choice((1, 3, 3))]
    return shade(base, rnd.uniform(0.92, 1.06))


def lay(px, bricks, seed):
    """Fill px from a brick layout: bricks(x, y) gives (brick id, place in it) or None for mortar. A brick's place
    is 'top', 'left', 'bottom', 'right' or 'mid', for its lit top and left edges and a darker bottom row."""
    rnd = random.Random(seed)
    tones = {}
    for y in range(N):
        for x in range(N):
            b = bricks(x, y)
            if b is None:
                px[y][x] = MORTAR
                continue
            key, place = b
            if key not in tones:
                tones[key] = brick_tone(random.Random(f'{seed} {key}'))
            c = tones[key]
            r = rnd.random()
            if r < 0.18:
                c = shade(c, 0.88)
            elif r < 0.26:
                c = shade(c, 1.1)
            if place == 'top' and rnd.random() < 0.6:
                c = BRICK[4] if rnd.random() < 0.5 else shade(c, 1.15)
            elif place == 'left' and rnd.random() < 0.35:
                c = shade(c, 1.1)
            elif place == 'bottom':
                c = shade(c, 0.85)
            px[y][x] = c


def running(x, y):
    """Running bond on a side: courses of 3 rows under a mortar row at 5, 9 and 13, bricks 8 long, every other
    course moved on by half. Bricks are named by their course and where they start, mod 16, so a brick cut by the
    tile's edge is the same brick on both sides."""
    if y % 4 == 1:
        return None
    course = (y - 2) // 4
    off = 4 if course % 2 else 0
    u = (x + off) % 8
    if u == 7:
        return None
    start = (x - u) % N
    row = (y - 2) % 4
    place = 'top' if row == 0 else 'bottom' if row == 2 else 'left' if u == 0 else 'mid'
    return (course % 2, start), place


def turn(x, y, q):
    """A pixel turned q quarters clockwise about the middle of the tile."""
    for _ in range(q):
        x, y = N - 1 - y, x
    return x, y


def canon(x, y):
    """The same name for a pixel and its three turns."""
    return min(turn(x, y, q) for q in range(4))


def paving():
    """The cap's layout, the same turned by any quarter, so the model can turn its strips and they still meet:
    a brick 8 x 4 across the middle of each edge (half in this block, half in the next), a square 6 x 6 over
    each corner with its tips cut off (so a lone top shows a clean joint inside its ring), and inside a pinwheel of four bricks 6 x 3 round a 2 x 2. The rest is mortar. Returns a grid of
    brick names, or None for mortar."""
    lab = [[None] * N for _ in range(N)]
    pieces = [('edge', [(x, y % N) for x in range(4, 12) for y in (14, 15, 0, 1)]),
              ('corner', [(x % N, y % N) for x in range(13, 19) for y in range(13, 19)
                          if (x in (13, 18)) + (y in (13, 18)) < 2]),
              ('pin', [(x, y) for x in range(3, 9) for y in range(3, 6)]),
              ('mid', [(7, 7), (8, 7), (7, 8), (8, 8)])]
    for name, pts in pieces:
        for q in range(4):
            for x, y in pts:
                tx, ty = turn(x, y, q)
                lab[ty][tx] = name
    return lab


def lay_even(px, seed):
    """Lay the paving with no light from any side: each kind of brick its own tone, and pixel noise seeded by
    the pixel's turns, so every colour is the same turned by any quarter. Brick next to mortar is a touch
    lighter, so the bricks stand up from the joints."""
    lab = paving()
    tones = {name: brick_tone(random.Random(f'{seed} {name}')) for name in ('edge', 'corner', 'pin', 'mid')}
    for y in range(N):
        for x in range(N):
            name = lab[y][x]
            if name is None:
                px[y][x] = MORTAR
                continue
            r = random.Random(f'{seed} {canon(x, y)}').random()
            c = tones[name]
            if r < 0.18:
                c = shade(c, 0.86)
            elif r < 0.28:
                c = shade(c, 1.1)
            if any(lab[(y + dy) % N][(x + dx) % N] is None for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                c = shade(c, 1.07)
            px[y][x] = c


# ---- the iron angle round the box ----

def hband(px, y0, top):
    """A band along the top (rows 0-1) or bottom (rows 14-15) of a side: the angle's outer edge catches the
    light at the top and is in shadow at the bottom; rivets along it."""
    for x in range(N):
        if top:
            px[y0][x], px[y0 + 1][x] = IRON[4], IRON[2]
        else:
            px[y0][x], px[y0 + 1][x] = IRON[2], IRON[1]
    for x in RIVETS:
        y = y0 + 1 if top else y0
        px[y][x] = IRON[4]
        px[y][x + 1] = IRON[1]


def vband(px, x0, left):
    """A band up the left (columns 0-1) or right (14-15) of a lone side, under the top and bottom bands."""
    for y in range(N):
        if left:
            px[y][x0], px[y][x0 + 1] = IRON[3], IRON[2]
        else:
            px[y][x0], px[y][x0 + 1] = IRON[2], IRON[1]
    for y in RIVETS:
        x = x0 + 1 if left else x0
        px[y][x] = IRON[4]
        px[y + 1][x] = IRON[1]


def side_mid():
    px = grid()
    lay(px, running, 11)
    hband(px, 0, True)
    hband(px, 14, False)
    return px


def side():
    px = side_mid()
    vband(px, 0, True)
    vband(px, 14, False)
    # Where the bands cross, the side's angle runs under the top and bottom ones: they keep their own edge.
    for x in (0, 1, 14, 15):
        px[0][x] = IRON[4]
        px[15][x] = IRON[1]
    px[1][0], px[1][1] = IRON[3], IRON[2]
    px[14][0], px[14][1] = IRON[2], IRON[2]
    px[1][14], px[1][15] = IRON[2], IRON[1]
    px[14][14], px[14][15] = IRON[1], IRON[1]
    return px


# ---- the fire door ----

# Columns 3-12, rows 3-13, hung on the left. F frame, lit; f frame, shadow side; g the gap round the leaf's
# top, latch side and foot (glows when lit);
# L leaf, l its lit edge, d its dark edge; h hinge strap; k the latch bar, b its brass knob;
# v a slot in the air register (glows), r the louvre between the slots.
DOOR = [
    "FFFFFFFFFf",
    "Fggggggggf",
    "Fhhlllldgf",
    "FLLLkkbdgf",
    "FLLLLLLdgf",
    "FLLvvvLdgf",
    "FLLrrrLdgf",
    "FhhvvvLdgf",
    "Fdddddddgf",
    "Fggggggggf",
    "ffffffffff",
]

INK = {
    'F': IRON[3], 'f': IRON[1], 'L': IRON[2], 'l': IRON[3], 'd': IRON[1], 'h': IRON[4],
    'k': IRON[4], 'b': BRASS[3], 'r': IRON[3],
}


def front(lit=False):
    px = side()
    x0, y0 = 3, 3
    for j, row in enumerate(DOOR):
        for i, ch in enumerate(row):
            x, y = x0 + i, y0 + j
            if ch == 'g':
                # The gap: in shadow, or the fire showing, brighter low down where the draught pulls it in.
                c = IRON[0] if not lit else FLAME[1] if y < 6 else FLAME[2] if y < 12 else FLAME[3]
            elif ch == 'v':
                # The lower slot is nearer the grate and brighter; each is hottest in the middle.
                c = GAP if not lit else FLAME[(4 if i == 4 else 3) + (1 if y >= 10 else 0)]
            else:
                c = INK[ch]
            px[y][x] = c
    if lit:
        # The register's lips catch the glow from the slots above them.
        for j, row in enumerate(DOOR):
            for i, ch in enumerate(row):
                if ch == 'r':
                    px[y0 + j][x0 + i] = mix(IRON[3], FLAME[3], 0.45)
    return px


# ---- the top ----

def ring(px):
    """The angle seen from above: 2 px round every edge, one tone across its width, rivets at 4 and 11 along
    each edge. One tone, so its 2 x 2 corner is also a piece of straight run: the model puts the corner down
    wherever either edge by it is open, in the middle of a long edge as well as at its ends."""
    for y in range(N):
        for x in range(N):
            if min(x, y, N - 1 - x, N - 1 - y) < 2:
                px[y][x] = RING
    for p in RIVETS:
        for x, y in ((p, 1), (14, p), (N - 1 - p, 14), (1, N - 1 - p)):
            px[y][x] = IRON[4]


def top_mid():
    px = grid()
    lay_even(px, 21)
    return px


def top():
    px = top_mid()
    ring(px)
    return px


def bottom():
    px = grid()
    lay(px, lambda x, y: running(x, (y + 2) % N), 31)
    return px


# ---- out ----

def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


def check(tex):
    """The contract, asserted."""
    a, m = tex['firebox_side'], tex['firebox_side_mid']
    t, tm = tex['firebox_top'], tex['firebox_top_mid']
    for y in range(N):
        for x in range(2, 14):
            assert a.getpixel((x, y)) == m.getpixel((x, y)), ('side_mid', x, y)
            for f in ('firebox_front', 'firebox_front_on'):
                if y in (0, 1, 14, 15):
                    assert tex[f].getpixel((x, y)) == a.getpixel((x, y)), (f, x, y)
        for x in (0, 1, 14, 15):
            for f in ('firebox_front', 'firebox_front_on'):
                assert tex[f].getpixel((x, y)) == a.getpixel((x, y)), (f, x, y)
    for y in range(2, 14):
        for x in range(2, 14):
            assert t.getpixel((x, y)) == tm.getpixel((x, y)), ('top_mid', x, y)
    for k in (1, 2, 3):
        r = t.rotate(-90 * k)
        for y in range(N):
            for x in range(N):
                if min(x, y, N - 1 - x, N - 1 - y) < 2:
                    assert r.getpixel((x, y)) == t.getpixel((x, y)), ('ring', k, x, y)
    for y in (0, 1):
        for x in (0, 1, 14, 15):
            assert t.getpixel((x, y)) == t.getpixel((2, y)), ('corner is run', x, y)
    for k in (1, 2, 3):
        assert list(tm.rotate(-90 * k).getdata()) == list(tm.getdata()), ('top_mid turned', k)


def strip_face(tex, kind, joined_left, joined_right):
    """One block's face in a row, cut as the model does: columns 0-1 and 14-15 from side or side_mid, the
    middle from the face's own texture."""
    face = tex[kind].copy()
    for x0, joined in ((0, joined_left), (14, joined_right)):
        src = tex['firebox_side_mid' if joined else 'firebox_side']
        face.paste(src.crop((x0, 0, x0 + 2, N)), (x0, 0))
    return face


def top_face(tex, open_edges):
    """One block's top in a grate, cut as the blockstate does: for each edge, the north strip (columns 2-13,
    rows 0-1) of firebox_top if it's open or of top_mid if joined, turned onto it; for each corner, the north
    edge's right hand 2 x 2 of firebox_top if either edge by it is open, else of top_mid, turned the same."""
    face = Image.new('RGBA', (N, N))
    face.paste(tex['firebox_top_mid'].crop((2, 2, 14, 14)), (2, 2))
    order = ['n', 'e', 's', 'w']
    for q, e in enumerate(order):
        nxt = order[(q + 1) % 4]
        for box, src in (((2, 0, 14, 2), 'firebox_top' if e in open_edges else 'firebox_top_mid'),
                         ((14, 0, 16, 2), 'firebox_top' if e in open_edges or nxt in open_edges else 'firebox_top_mid')):
            img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
            img.paste(tex[src].crop(box), box[:2])
            face.alpha_composite(img.rotate(-90 * q))
    return face


def preview(tex, path, k=8):
    pad = 12
    names = list(tex)
    faces = [tex[n] for n in names]
    W = len(faces) * (N * k + pad) + pad
    # A row of three joined, then a lone one: fronts, the tops above them, at 6x.
    s = 6
    row_front = Image.new('RGBA', (3 * N, N))
    row_top = Image.new('RGBA', (3 * N, N))
    for i in range(3):
        kind = 'firebox_front_on' if i == 1 else 'firebox_front'
        row_front.paste(strip_face(tex, kind, i > 0, i < 2), (i * N, 0))
        open_edges = ['n', 's'] + (['w'] if i == 0 else []) + (['e'] if i == 2 else [])
        row_top.paste(top_face(tex, open_edges), (i * N, 0))
    lone_front = strip_face(tex, 'firebox_front', False, False)
    lone_top = top_face(tex, ['n', 'e', 's', 'w'])
    # The side of the row, seen end on, three sides in a row (as a long box's back would show them).
    row_side = Image.new('RGBA', (3 * N, N))
    for i in range(3):
        row_side.paste(strip_face(tex, 'firebox_side_mid', i > 0, i < 2), (i * N, 0))
    elev = Image.new('RGBA', (3 * N + pad + N, 3 * N + 2 * 2), (0, 0, 0, 0))
    elev.paste(row_top, (0, 0))
    elev.paste(row_front, (0, N + 2))
    elev.paste(row_side, (0, 2 * N + 4))
    elev.paste(lone_top, (3 * N + pad, 0))
    elev.paste(lone_front, (3 * N + pad, N + 2))
    elev.paste(tex['firebox_side'], (3 * N + pad, 2 * N + 4))
    elev = elev.resize((elev.width * s, elev.height * s), Image.NEAREST)
    # Cubes: a lone firebox lit and cold; and the top of an L shaped grate (3 x 2 less one), cut as the model
    # does, which shows the brick 2 x 2 left at its inside corner.
    cubes = [iso(lone_top, lone_front, tex['firebox_side'], 6),
             iso(lone_top, image(front(True)), tex['firebox_side'], 6)]
    grate = Image.new('RGBA', (3 * N, 2 * N), (0, 0, 0, 0))
    cells = {(0, 0), (1, 0), (2, 0), (0, 1), (1, 1)}
    for i, j in cells:
        oe = [e for e, (di, dj) in (('n', (0, -1)), ('e', (1, 0)), ('s', (0, 1)), ('w', (-1, 0)))
              if (i + di, j + dj) not in cells]
        grate.paste(top_face(tex, oe), (i * N, j * N))
    grate = grate.resize((grate.width * s, grate.height * s), Image.NEAREST)
    H = pad * 3 + N * k + max(elev.height, grate.height, max(c.height for c in cubes))
    W2 = elev.width + grate.width + sum(c.width for c in cubes) + pad * (3 + len(cubes))
    sheet = Image.new('RGBA', (max(W, W2), H), (46, 46, 52, 255))
    for i, f in enumerate(faces):
        sheet.alpha_composite(f.resize((N * k, N * k), Image.NEAREST), (pad + i * (N * k + pad), pad))
    x, y = pad, pad * 2 + N * k
    for im in [elev, grate] + cubes:
        sheet.alpha_composite(im, (x, y))
        x += im.width + pad
    sheet.save(path)


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    tex = {'firebox_side': image(side()), 'firebox_side_mid': image(side_mid()),
           'firebox_front': image(front()), 'firebox_front_on': image(front(True)),
           'firebox_top': image(top()), 'firebox_top_mid': image(top_mid()), 'firebox_bottom': image(bottom())}
    check(tex)
    for name, im in tex.items():
        im.save(os.path.join(out, name + '.png'))
    preview(tex, os.path.join(out, '_firebox.png'))
