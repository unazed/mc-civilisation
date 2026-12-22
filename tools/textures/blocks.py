"""Concord block textures: controllers (frame, brass plaque, emblem) and accessories.

python tools/textures/blocks.py <dir> writes the PNGs (animated ones as vertical strips; their .mcmeta files
live beside them in textures/block and aren't written here), _sheet.png and _accessories.png at 8x with cube
previews (the tables traced from their models), _quern.gif / _oven.gif, and _kneading_trough.png (its faces and its model, ray traced from
models/block/kneading_trough.json; needs numpy). Copy what changed into src/main/resources/assets/concord/textures/block.
"""
import math, os, random, sys
from PIL import Image

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cols):
    return [hexc(c) for c in cols]


class Tex:
    def __init__(self):
        self.px = [[(0, 0, 0)] * N for _ in range(N)]

    def set(self, x, y, c):
        if 0 <= x < N and 0 <= y < N:
            self.px[y][x] = c

    def image(self):
        im = Image.new('RGBA', (N, N))
        for y in range(N):
            for x in range(N):
                im.putpixel((x, y), self.px[y][x] + (255,))
        return im


# ---- materials (the field behind the plaque) ----

def planks(t, ramp, seed):
    """Horizontal boards, 4 px tall, staggered joints."""
    rnd = random.Random(seed)
    for y in range(N):
        board = y // 4
        for x in range(N):
            c = ramp[2] if rnd.random() < 0.75 else ramp[rnd.choice((1, 3))]
            if y % 4 == 3:
                c = ramp[0]
            joint = (board * 7 + 3) % 16
            if x == joint and y % 4 != 3:
                c = ramp[0]
            t.set(x, y, c)


def staves(t, ramp, seed):
    """Vertical staves, 3-4 px wide, with a hoop band."""
    rnd = random.Random(seed)
    edges = {0, 4, 7, 11, 14}
    for x in range(N):
        for y in range(N):
            c = ramp[2] if rnd.random() < 0.75 else ramp[rnd.choice((1, 3))]
            if x in edges:
                c = ramp[1]
            t.set(x, y, c)


def hay(t, ramp, seed):
    rnd = random.Random(seed)
    for y in range(N):
        for x in range(N):
            t.set(x, y, ramp[2])
    for _ in range(40):
        x, y = rnd.randrange(N), rnd.randrange(N)
        length = rnd.randint(2, 4)
        c = ramp[rnd.choice((1, 3, 3))]
        for i in range(length):
            t.set(x + i, y + (i // 2) * rnd.choice((0, 1)), c)


def soil(t, ramp, seed):
    """Tilled earth: furrows every 4 rows."""
    rnd = random.Random(seed)
    for y in range(N):
        for x in range(N):
            c = ramp[2] if rnd.random() < 0.7 else ramp[rnd.choice((1, 3))]
            if y % 4 == 3:
                c = ramp[0] if rnd.random() < 0.8 else ramp[1]
            elif y % 4 == 0:
                c = ramp[3] if rnd.random() < 0.6 else c
            t.set(x, y, c)


def limewash(t, wash, brick, seed):
    """Whitewashed brick: faint courses, cool white, worn patches showing the brick."""
    rnd = random.Random(seed)
    patches = [(rnd.uniform(0, 16), rnd.uniform(0, 16), rnd.uniform(1.5, 3)) for _ in range(3)]
    for y in range(N):
        off = 0 if (y // 4) % 2 == 0 else 4
        for x in range(N):
            seam = y % 4 == 3 or (x + off) % 8 == 7
            worn = any((x - px) ** 2 + ((y - py) * 1.4) ** 2 < r * r for px, py, r in patches)
            if worn:
                c = brick[0] if seam else brick[rnd.choice((1, 2, 2))]
            else:
                c = wash[0] if seam else (wash[2] if rnd.random() < 0.8 else wash[rnd.choice((1, 3))])
            t.set(x, y, c)


def shelves(t, wood, seed):
    """Bookshelf: a board every 8 rows, book spines of mixed colours between."""
    rnd = random.Random(seed)
    spines = R('#6e2a22', '#2e4a6e', '#3e5e2e', '#7a6430', '#5a3a5e', '#8a4a2a')
    for y in range(N):
        for x in range(N):
            t.set(x, y, wood[2] if rnd.random() < 0.8 else wood[1])
    for band in (1, 9):
        x = 0
        while x < N:
            w = rnd.choice((1, 2, 2))
            c = rnd.choice(spines)
            top = band + rnd.choice((0, 0, 1, 2))
            for i in range(w):
                for y in range(top, band + 6):
                    t.set(x + i, y, c if i == 0 or w == 1 else tuple(max(0, v - 25) for v in c))
            x += w + (1 if rnd.random() < 0.15 else 0)
    for y in (0, 7, 8, 15):
        for x in range(N):
            t.set(x, y, wood[3] if y in (0, 8) else wood[0])


def bricks(t, ramp, mortar, seed):
    rnd = random.Random(seed)
    for y in range(N):
        row = y // 4
        off = 0 if row % 2 == 0 else 4
        for x in range(N):
            if y % 4 == 3 or (x + off) % 8 == 7:
                t.set(x, y, mortar)
            else:
                c = ramp[2] if rnd.random() < 0.7 else ramp[rnd.choice((1, 3))]
                if y % 4 == 0 and rnd.random() < 0.5:
                    c = ramp[3]
                t.set(x, y, c)


def plaster(t, ramp, timber, seed):
    """Lime plaster with a timber beam across the top and bottom."""
    rnd = random.Random(seed)
    for y in range(N):
        for x in range(N):
            c = ramp[2] if rnd.random() < 0.8 else ramp[rnd.choice((1, 3))]
            t.set(x, y, c)


def log_wall(t, bark, ends, seed):
    """Round logs laid 4 px apart, lit along their tops, dark chinking between, and at the left and
    right edges the cut ends of the logs crossing at the corner, alternate courses."""
    rnd = random.Random(seed)
    for y in range(N):
        course, k = y // 4, y % 4
        for x in range(N):
            if k == 3:
                c = bark[0]
            elif k == 0:
                c = bark[3] if rnd.random() < 0.8 else bark[2]
            else:
                c = bark[2] if rnd.random() < 0.65 else bark[1]
            t.set(x, y, c)
        if k in (1, 2):  # furrows in the bark
            for x in range(N):
                if (x * 5 + course * 3 + k) % 7 == 0:
                    t.set(x, y, bark[1])
    for course in range(4):
        y0 = course * 4
        for x0 in ((0, 13) if course % 2 else ()):
            for dy in range(3):
                for dx in range(3):
                    if (dx, dy) in ((0, 0), (2, 0), (0, 2), (2, 2)):
                        c = bark[1]
                    elif (dx, dy) == (1, 1):
                        c = ends[0]
                    else:
                        c = ends[2] if dx + dy < 2 else ends[1]
                    t.set(x0 + dx, y0 + dy, c)


def end_grain(t, ramp, bark, seed, edge=7.6):
    """A stump's cut top: rings round the middle (latewood dark), bark round the edge, a check from the pith."""
    rnd = random.Random(seed)
    for y in range(N):
        for x in range(N):
            a = math.atan2(y - 7.5, x - 7.5)
            r = math.hypot(x - 7.5, y - 7.5) + 0.3 * math.sin(a * 3 + 1)
            if r > edge + 1:
                c = bark[0]
            elif r > edge:
                c = bark[2] if x + y < 15 else bark[1]
            else:
                ring = r % 2
                c = ramp[1] if ring < 0.75 else ramp[3] if ring < 1.4 else ramp[2]
                if rnd.random() < 0.08:
                    c = ramp[2]
            t.set(x, y, c)
    for i, (x, y) in enumerate(((8, 8), (9, 9), (10, 9), (11, 10), (12, 11), (13, 11), (14, 12))):
        t.set(x, y, ramp[0])


def stone(t, ramp, seed):
    """Rough cobble: blobs with dark seams."""
    rnd = random.Random(seed)
    pts = [(rnd.uniform(0, 16), rnd.uniform(0, 16), rnd.choice((1, 2, 2, 3))) for _ in range(11)]
    for y in range(N):
        for x in range(N):
            d = sorted(((min(abs(x - px), 16 - abs(x - px)) ** 2 + min(abs(y - py), 16 - abs(y - py)) ** 2, s)
                        for px, py, s in pts))
            if d[1][0] - d[0][0] < 6:
                c = ramp[0]
            else:
                c = ramp[d[0][1]]
                if rnd.random() < 0.15:
                    c = ramp[min(4, d[0][1] + 1)]
            t.set(x, y, c)


# ---- the controller signature ----

FRAME = R('#24180e', '#3d2a19', '#523a23')
IRON = R('#2c2c30', '#5a5a62', '#8a8a94', '#b8b8c2')
BRASS = R('#4a3410', '#7a5a1e', '#a8822e', '#cfa84a', '#ead27a')
INK = hexc('#2a1a0c')


def frame(t):
    for i in range(N):
        for (x, y) in ((i, 0), (i, 15), (0, i), (15, i)):
            t.set(x, y, FRAME[1])
    for i in range(1, 15):
        t.set(i, 0, FRAME[2])
        t.set(0, i, FRAME[2])
        t.set(i, 15, FRAME[0])
        t.set(15, i, FRAME[0])
    # iron corner brackets: an L of 3 with a rivet
    for cx, cy, sx, sy in ((0, 0, 1, 1), (15, 0, -1, 1), (0, 15, 1, -1), (15, 15, -1, -1)):
        for i in range(3):
            t.set(cx + sx * i, cy, IRON[1])
            t.set(cx, cy + sy * i, IRON[1])
        t.set(cx + sx, cy + sy, IRON[2])
        t.set(cx, cy, IRON[0])
        t.set(cx + sx, cy, IRON[2] if sy > 0 else IRON[1])
        t.set(cx, cy + sy, IRON[2] if sx > 0 else IRON[1])
        t.set(cx + sx, cy + sy, IRON[3])


def plaque(t, emblem):
    """10 x 10 brass plate (3..12) with an 8 x 8 emblem stamped into it."""
    for y in range(3, 13):
        for x in range(3, 13):
            edge = x in (3, 12) or y in (3, 12)
            if edge:
                c = BRASS[3] if (x == 3 or y == 3) and not (x == 12 or y == 12) else BRASS[1]
            else:
                c = BRASS[2]
            t.set(x, y, c)
    t.set(3, 3, BRASS[2]); t.set(12, 12, BRASS[0]); t.set(12, 3, BRASS[2]); t.set(3, 12, BRASS[1])
    # shadow just outside the plate's bottom and right
    for i in range(4, 14):
        if i <= 12:
            t.set(i, 13, tuple(max(0, v - 40) for v in t.px[13][i]))
        if i <= 12:
            t.set(13, i, tuple(max(0, v - 40) for v in t.px[i][13]))
    for y, row in enumerate(emblem):
        for x, ch in enumerate(row):
            px, py = 4 + x, 4 + y
            if ch == '#':
                t.set(px, py, INK)
                # a lit edge under and right of the stamp: it's pressed in
                for dx, dy in ((1, 0), (0, 1)):
                    qx, qy = x + dx, y + dy
                    if qy < 8 and qx < 8 and emblem[qy][qx] not in '#*':
                        t.set(px + dx, py + dy, BRASS[4])
            elif ch == '+':
                t.set(px, py, BRASS[1])
            elif ch == '*':
                t.set(px, py, BRASS[3])


EMBLEMS = {
    'town_hall': [  # a bell
        '...##...',
        '..####..',
        '.######.',
        '.######.',
        '.######.',
        '########',
        '........',
        '...##...',
    ],
    'stockpile': [  # a crate
        '########',
        '#.....##',
        '#....#.#',
        '#...#..#',
        '#..#...#',
        '#.#....#',
        '##.....#',
        '########',
    ],
    'farm': [  # a sheaf
        '....#...',
        '...###..',
        '..#.#.#.',
        '...###..',
        '..#.#.#.',
        '...###..',
        '....#...',
        '....#...',
    ],
    'house': [
        '...##...',
        '..####..',
        '.######.',
        '########',
        '.#....#.',
        '.#.##.#.',
        '.#.##.#.',
        '.######.',
    ],
    'bakehouse': [  # a loaf
        '........',
        '...####.',
        '.###*#*#',
        '#*#*####',
        '########',
        '########',
        '.#######',
        '........',
    ],
    'library': [  # an open book
        '........',
        '.##..##.',
        '#..##..#',
        '#.+##+.#',
        '#..##..#',
        '#.+##+.#',
        '#..##..#',
        '###..###',
    ],
    'forester_lodge': [  # a felling axe: the blade left, the eye and haft right
        '##......',
        '####.##.',
        '#######.',
        '####.##.',
        '##...#..',
        '.....#..',
        '.....#..',
        '.....#..',
    ],
    'mine': [  # a pick
        '..####..',
        '.#..###.',
        '....##.#',
        '...##..#',
        '..##...#',
        '.##.....',
        '##......',
        '#.......',
    ],
    'workshop': [  # a cogwheel
        '..#..#..',
        '.######.',
        '###..###',
        '.#....#.',
        '.#....#.',
        '###..###',
        '.######.',
        '..#..#..',
    ],
}

LODGE_BARK = R('#221a12', '#3e3427', '#54483a', '#6c604c')  # grey brown, weathered
LODGE_WOOD = R('#4a3016', '#94683a', '#b4864e', '#ccA466')

MATERIALS = {
    'town_hall': lambda t: planks(t, R('#5e4527', '#7f6037', '#a2824e', '#b99a62'), 1),
    'stockpile': lambda t: staves(t, R('#3c2a18', '#5a4026', '#6e5030', '#82623c'), 2),
    'farm': lambda t: soil(t, R('#2a1a0e', '#3e2816', '#523620', '#66452a'), 3),
    'house': lambda t: bricks(t, R('#4e2418', '#7a3a26', '#94492e', '#ab5a3a'), hexc('#8c8478'), 4),
    'bakehouse': lambda t: limewash(t, R('#a9aeb2', '#cfd3d4', '#e2e5e4', '#f1f2ef'), R('#5e2c1c', '#8a4230', '#9c5038'), 11),
    'library': lambda t: shelves(t, R('#1e140c', '#32231a', '#443022', '#56402c', '#6a4f36'), 7),
    'forester_lodge': {  # a log wall on the sides, a stump's rings on the top and bottom
        'side': lambda t: log_wall(t, LODGE_BARK, R('#7a5a30', '#b08a50', '#d2b070'), 8),
        'top': lambda t: end_grain(t, LODGE_WOOD, LODGE_BARK, 9),
        'bottom': lambda t: end_grain(t, LODGE_WOOD, LODGE_BARK, 10),
    },
    'mine': lambda t: stone(t, R('#2e2e30', '#555558', '#6e6e72', '#88888c', '#a0a0a4'), 6),
    # vanilla's spruce planks' tones (measured), so it sits with the machines' spruce casings
    'workshop': lambda t: planks(t, R('#553a1f', '#614b2e', '#7a5a34', '#886539'), 12),
}


def controller(name):
    out = {}
    for face in ('side', 'top', 'bottom'):
        t = Tex()
        mat = MATERIALS[name]
        (mat[face] if isinstance(mat, dict) else mat)(t)
        frame(t)
        if face != 'bottom':
            plaque(t, EMBLEMS[name])
        out[face] = t.image()
    return out


# ---- previews ----

def iso(top, left, right, a=8):
    """An isometric cube from three 16 x 16 faces, a px a texel step."""
    dx = a * 0.866
    W, H = int(32 * dx) + 2, 32 * a + 2
    out = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    O = (W / 2, 0)

    def put(tex, origin, u, v, shade):
        tex = tex.convert('RGBA')
        if shade != 1:
            px = tex.load()
            for y in range(N):
                for x in range(N):
                    r, g, b, al = px[x, y]
                    px[x, y] = (int(r * shade), int(g * shade), int(b * shade), al)
        det = u[0] * v[1] - v[0] * u[1]
        ia, ib = v[1] / det, -v[0] / det
        ic, id_ = -u[1] / det, u[0] / det
        ox, oy = origin
        coeffs = (ia, ib, -(ia * ox + ib * oy), ic, id_, -(ic * ox + id_ * oy))
        layer = tex.transform((W, H), Image.AFFINE, coeffs, resample=Image.NEAREST,
                              fillcolor=(0, 0, 0, 0))
        out.alpha_composite(layer)

    put(top, O, (dx, a / 2), (-dx, a / 2), 1.0)
    put(left, (W / 2 - 16 * dx, 8 * a), (dx, a / 2), (0, a), 0.8)
    put(right, (W / 2, 16 * a), (dx, -a / 2), (0, a), 0.62)
    return out


def sheet(rows, path, k=8):
    """rows: [(label, [images...], iso image)]"""
    from PIL import ImageDraw
    pad = 12
    iso_w = max(r[2].width for r in rows)
    cols = max(len(r[1]) for r in rows)
    rh = max(N * k, max(r[2].height for r in rows)) + pad
    W = cols * (N * k + pad) + iso_w + pad * 2
    H = len(rows) * rh + pad
    im = Image.new('RGBA', (W, H), (46, 46, 52, 255))
    d = ImageDraw.Draw(im)
    for i, (label, faces, cube) in enumerate(rows):
        y = pad + i * rh
        for j, f in enumerate(faces):
            im.paste(f.resize((N * k, N * k), Image.NEAREST), (pad + j * (N * k + pad), y))
        im.alpha_composite(cube, (pad + cols * (N * k + pad), y))
        d.text((pad + cols * (N * k + pad), y), label, fill=(230, 230, 230))
    im.save(path)



# ---- accessories ----

import math

STONE = R('#3a3a3e', '#5c5c62', '#76767c', '#8e8e94', '#a8a8ae')
WOOD = R('#2e2014', '#4a3420', '#634629', '#7a5833', '#8f6a3e')
DARKWOOD = R('#1e140c', '#32231a', '#443022', '#56402c', '#6a4f36')
BRICK = R('#3a1a12', '#6a3022', '#843e2a', '#9c4e34', '#b06040')
MORTAR = hexc('#6e665e')
FLAME = R('#3a0a04', '#8a1e08', '#c8420e', '#ee7a1a', '#ffb83a', '#fff09a')


def boards(t, ramp, seed, vertical=False, h=4):
    rnd = random.Random(seed)
    for y in range(N):
        for x in range(N):
            a, b = (x, y) if vertical else (y, x)
            c = ramp[2] if rnd.random() < 0.75 else ramp[rnd.choice((1, 3))]
            if a % h == h - 1:
                c = ramp[0] if not vertical else ramp[1]
            elif a % h == 0:
                c = ramp[3] if rnd.random() < 0.5 else c
            t.set(x, y, c)


def quern_top(angle):
    t = Tex()
    boards(t, WOOD, 21)
    rnd = random.Random(22)
    for y in range(N):
        for x in range(N):
            dx, dy = x - 7.5, y - 7.5
            r = math.hypot(dx, dy)
            if r > 7.3:
                continue
            phi = math.atan2(dy, dx)
            c = STONE[3] if rnd.random() < 0.7 else STONE[rnd.choice((2, 4))]
            if 2.2 < r < 6.3:
                d = (phi - angle) % (math.tau / 6)
                if d < 0.32:
                    c = STONE[1]
                elif d < 0.55:
                    c = STONE[2]
            if r > 6.4:
                c = STONE[1] if (dx + dy) > 0 else STONE[2]
            if r < 1.6:
                c = STONE[0]
            elif r < 2.2:
                c = hexc('#d8d2c2')  # flour round the eye
            t.set(x, y, c)
    # the handle peg
    px, py = 7.5 + 4.6 * math.cos(angle), 7.5 + 4.6 * math.sin(angle)
    ix, iy = int(round(px - 0.5)), int(round(py - 0.5))
    for (x, y), c in (((ix, iy), WOOD[4]), ((ix + 1, iy), WOOD[3]), ((ix, iy + 1), WOOD[3]), ((ix + 1, iy + 1), WOOD[1])):
        t.set(x, y, c)
    return t.image()


def quern_side(phase):
    t = Tex()
    rnd = random.Random(31)
    for y in range(N):
        for x in range(N):
            if y <= 6:  # upper stone
                c = STONE[3] if rnd.random() < 0.7 else STONE[rnd.choice((2, 4))]
                if y == 0:
                    c = STONE[4]
                elif y == 6:
                    c = STONE[1]
                elif (x + phase) % 4 == 0 and 2 <= y <= 4:
                    c = STONE[2]
            elif y == 7:
                c = hexc('#d8d2c2') if (x * 5 + 3) % 7 < 3 else STONE[0]
            elif y <= 11:  # lower stone
                c = STONE[2] if rnd.random() < 0.7 else STONE[rnd.choice((1, 3))]
                if y == 8:
                    c = STONE[3]
                elif y == 11:
                    c = STONE[1]
            else:  # wooden stand
                c = WOOD[2] if rnd.random() < 0.7 else WOOD[rnd.choice((1, 3))]
                if y == 12:
                    c = WOOD[4]
                elif y == 15:
                    c = WOOD[0]
                elif x in (0, 15):
                    c = WOOD[1]
            t.set(x, y, c)
    return t.image()


def oven_bricks(t, seed, soot=None):
    """soot: f(x, y) -> 0..1, how dark the smoke has stained that spot."""
    rnd = random.Random(seed)
    for y in range(N):
        off = 0 if (y // 4) % 2 == 0 else 4
        for x in range(N):
            if y % 4 == 3 or (x + off) % 8 == 7:
                c = MORTAR
            else:
                c = BRICK[2] if rnd.random() < 0.7 else BRICK[rnd.choice((1, 3))]
                if y % 4 == 0 and rnd.random() < 0.4:
                    c = BRICK[4]
            if soot:
                k = 1 - 0.6 * max(0.0, min(1.0, soot(x, y) + rnd.uniform(-0.08, 0.08)))
                c = tuple(int(v * k) for v in c)
            t.set(x, y, c)


MOUTH = [  # rows 5..13, cols 3..12: '#' opening, 'a' arch voussoir, 's' sill
    '...aaaa...',
    '.aa####aa.',
    '.a######a.',
    'a########a',
    'a########a',
    'a########a',
    'a########a',
    'a########a',
    'ssssssssss',
]


def oven_front(frame=None):
    """frame None: cold; else a fire frame number."""
    t = Tex()
    oven_bricks(t, 41, soot=lambda x, y: max(0.0, 0.9 - abs(x - 7.5) * 0.18 - abs(y - 4) * 0.2) if y < 7 else 0)
    rnd = random.Random(1000 + (frame or 0))
    for j, row in enumerate(MOUTH):
        for i, ch in enumerate(row):
            x, y = 3 + i, 5 + j
            if ch == 'a':
                t.set(x, y, BRICK[1] if frame is None else BRICK[4])
            elif ch == 's':
                t.set(x, y, STONE[3] if i % 3 else STONE[2])
            elif ch == '#':
                if frame is None:
                    c = hexc('#120a08')
                    if y >= 12 and rnd.random() < 0.35:
                        c = FLAME[rnd.choice((0, 0, 1))]
                else:
                    depth = (y - 6) / 6  # 0 top of the mouth, 1 the floor
                    heat = depth * 4 + rnd.uniform(-1.3, 1.3)
                    heat += 0.8 * math.sin(frame * 1.3 + x * 1.7)
                    c = FLAME[max(0, min(5, int(heat)))]
                    if y <= 7 and heat < 2:
                        c = hexc('#1e0c06')
                t.set(x, y, c)
    if frame is not None:  # glow on the bricks round the mouth
        for y in range(4, 15):
            for x in range(1, 15):
                if 3 <= x <= 12 and 5 <= y <= 13 and MOUTH[y - 5][x - 3] != '.':
                    continue
                r, g, b = t.px[y][x]
                d = min(abs(x - 7.5), 7) + abs(y - 10) * 0.6
                k = max(0.0, 0.35 - d * 0.06)
                t.set(x, y, (min(255, int(r + 120 * k)), min(255, int(g + 50 * k)), int(b)))
    return t.image()


def oven_side():
    t = Tex()
    oven_bricks(t, 42)
    return t.image()


def oven_top():
    t = Tex()
    oven_bricks(t, 43, soot=lambda x, y: max(0.0, 0.9 - math.hypot(x - 7.5, y - 7.5) * 0.16))
    for y in range(6, 10):  # the flue
        for x in range(6, 10):
            t.set(x, y, hexc('#140c0a') if 7 <= x <= 8 and 7 <= y <= 8 else hexc('#2a1a14'))
    return t.image()


def granary_side():
    t = Tex()
    boards(t, WOOD, 51, vertical=True)
    for x in range(N):  # iron bands
        for y in (2, 13):
            t.set(x, y, IRON[1] if x % 5 else IRON[3])
    for y in range(8, 12):  # a hatch with grain behind it
        for x in range(5, 11):
            edge = y in (8, 11) or x in (5, 10)
            t.set(x, y, WOOD[0] if edge else (hexc('#e0be52') if (x + y) % 3 else hexc('#b08a2a')))
    return t.image()


def granary_top():
    t = Tex()
    rnd = random.Random(52)
    grain = R('#6e5414', '#a07c20', '#c89e34', '#e0be52', '#f0d878')
    for y in range(N):
        for x in range(N):
            if x in (0, 15) or y in (0, 15):
                c = WOOD[1] if (x + y) % 2 else WOOD[2]
            else:
                r = math.hypot(x - 7.5, y - 7.5)
                lvl = 3 if r < 3 else 2 if r < 5.5 else 1
                c = grain[lvl] if rnd.random() < 0.7 else grain[max(0, min(4, lvl + rnd.choice((-1, 1))))]
            t.set(x, y, c)
    return t.image()


def plank_bottom(ramp, seed):
    t = Tex()
    boards(t, ramp, seed)
    return t.image()


def table_side(ramp, seed):
    """Only rows 0..3 show (the top slab); the rest is planks for the particle."""
    t = Tex()
    boards(t, ramp, seed)
    for x in range(N):
        t.set(x, 0, ramp[4]); t.set(x, 3, ramp[0])
    return t.image()


LEG_COLS = {1: 3, 2: 2, 3: 1, 12: 3, 13: 2, 14: 1}  # the tone of each column a leg's face reads


def table_leg(ramp, seed):
    """A table's legs, in its own wood. The models' legs are 3 x 3 posts at the corners (1 to 4 and
    12 to 15) and 12 px tall, and every face reads by where it sits: columns 1 to 3 and 12 to 14,
    rows 4 to 15. Each is lit down its left, dark down its right, in shadow under the top, worn
    at the foot. The rest is filler for the undersides."""
    rnd = random.Random(seed)
    t = Tex()
    for y in range(N):
        for x in range(N):
            tone = LEG_COLS.get(x, 2)
            if x in LEG_COLS and 5 < y < 14 and rnd.random() < 0.18:
                tone = max(1, tone - 1)  # a fleck of grain
            if y == 4:
                tone = 0  # under the table top
            elif y == 5:
                tone = max(1, tone - 1)
            elif y == 15:
                tone = max(0, tone - 1)
            t.set(x, y, ramp[tone])
    return t.image()


def workbench_top():
    t = Tex()
    boards(t, WOOD, 61)
    for x in range(N):
        t.set(x, 0, WOOD[0]); t.set(x, 15, WOOD[0])
    for y in range(N):
        t.set(0, y, WOOD[0]); t.set(15, y, WOOD[0])
    # saw: blade along row 3, handle at the left
    for x in range(5, 14):
        t.set(x, 3, IRON[3]); t.set(x, 4, IRON[2] if x % 2 else IRON[1])
    for (x, y) in ((2, 3), (3, 3), (4, 3), (2, 4), (4, 4), (2, 5), (3, 5), (4, 5)):
        t.set(x, y, hexc('#8a3a22'))
    # hammer: handle along row 9, head standing at its right end
    for x in range(2, 8):
        t.set(x, 9, WOOD[4] if x % 2 else hexc('#a07a48'))
    for y in range(7, 12):
        t.set(8, y, IRON[2]); t.set(9, y, IRON[1])
    t.set(8, 7, IRON[3])
    # set square
    for i in range(5):
        t.set(11, 9 + i, IRON[2]); t.set(11 + i, 13, IRON[2])
    t.set(11, 13, IRON[3])
    # shavings
    for (x, y) in ((12, 7), (13, 8), (5, 11)):
        t.set(x, y, hexc('#d8b884'))
    return t.image()


def study_top(frame):
    t = Tex()
    boards(t, DARKWOOD, 71)
    for i in range(N):
        t.set(i, 0, DARKWOOD[0]); t.set(i, 15, DARKWOOD[0]); t.set(0, i, DARKWOOD[0]); t.set(15, i, DARKWOOD[0])
    page = R('#a89c80', '#d8ccae', '#ece2c8')
    # open book: two pages, cols 2..12, rows 6..13
    for y in range(6, 14):
        for x in range(2, 13):
            if x == 7:
                c = page[0]
            else:
                c = page[2] if y > 6 else page[1]
                left = x < 7
                end = (6 if left else 11) - ((y * 7 + (0 if left else 3)) % 3 == 0)
                if y in (8, 10, 12) and (3 if left else 8) <= x <= end:
                    c = page[0]
            t.set(x, y, c)
    for x in range(2, 13):
        t.set(x, 14, hexc('#5a1e16'))  # the cover under it
    # inkwell and quill
    for (x, y) in ((12, 2), (13, 2), (12, 3), (13, 3)):
        t.set(x, y, hexc('#141820'))
    t.set(12, 2, hexc('#3a4458'))
    for i in range(4):
        t.set(11 - i, 1 + i, hexc('#efeae0') if i else hexc('#c8c2b6'))
    # candle with a flicker
    for (x, y) in ((3, 3), (4, 3), (3, 4), (4, 4)):
        t.set(x, y, hexc('#e8dcb0'))
    t.set(4, 4, hexc('#c8b888'))
    flame = [(FLAME[5], FLAME[4]), (FLAME[4], FLAME[3]), (FLAME[5], FLAME[3]), (FLAME[4], FLAME[4])][frame % 4]
    t.set(3, 2, flame[0]); t.set(4, 2, flame[1] if frame % 2 else hexc('#1e140c'))
    t.set(3, 1, FLAME[3] if frame % 3 else DARKWOOD[2])
    return t.image()


# ---- the kneading trough ----
# Its model (models/block/kneading_trough.json) maps every face by where it sits in the block, so
# each texture is drawn in block space. Side: the long north face (wall rows 7..12, legs rows 13..15,
# the handles' ends at cols 0 and 15). End: the east face (end board cols 5..10, the long walls'
# edges at cols 4 and 11, the handle at cols 6..9 rows 8..9, the legs in rows 13..15). Top: seen
# from above (rims, the floor inside cols 3..12 rows 5..10, handles). Inside: the inner walls, rows 7..11.
# Dough: the lump on the floor, floury tops in rows 0..7, plain sides below. Rows nothing shows are filler.

SCRUBBED = R('#4e3822', '#6e5032', '#866240', '#9c774e', '#b08c60')  # pale, worn wood inside
FLOUR = R('#c8c0ac', '#d8d2c2', '#ece6d8')
DOUGH = R('#9c8256', '#bca070', '#d2b888', '#e2cc9c', '#ecdcb4', '#f6ecd2')  # warmer than the flour
WALL = (7, 9, 12)  # the walls' top row, the seam between their two boards, the bottom row


def trough_board_rows(t, ramp, rnd, x0, x1, seam=WALL[1]):
    """Two boards with a seam: a lit top edge, a dark bottom one."""
    top, bottom = WALL[0], WALL[2]
    for y in range(top, bottom + 1):
        for x in range(x0, x1 + 1):
            c = ramp[2] if rnd.random() < 0.72 else ramp[rnd.choice((1, 3))]
            if y == top:
                c = ramp[4] if rnd.random() < 0.8 else ramp[3]
            elif y == seam:
                c = ramp[0]
            elif y == seam + 1 or y == top + 1:
                c = ramp[3] if rnd.random() < 0.45 else c
            elif y == bottom:
                c = ramp[1]
            t.set(x, y, c)


def strap(t, x, lit=True):
    """An iron corner strap down one column, with two rivets."""
    top, bottom = WALL[0], WALL[2]
    for y in range(top, bottom + 1):
        t.set(x, y, IRON[2] if lit else IRON[1])
    t.set(x, top, IRON[3])
    for y in (top + 1, bottom - 1):
        t.set(x, y, IRON[3] if lit else IRON[2])


def legs(t, cols):
    """The legs along rows 13..15, each two columns: lit on the left, in the tub's shadow at the top."""
    for y in range(13, 16):
        for x in range(N):
            t.set(x, y, WOOD[1])
        for x in cols:
            t.set(x, y, WOOD[0] if y == 13 else WOOD[3] if y == 14 else WOOD[2])
            t.set(x + 1, y, WOOD[0] if y == 13 else WOOD[2] if y == 14 else WOOD[1])


def trough_side():
    t = Tex()
    boards(t, WOOD, 91)
    rnd = random.Random(92)
    trough_board_rows(t, WOOD, rnd, 1, 14)
    strap(t, 1, lit=True)
    strap(t, 14, lit=False)
    for x in (0, 15):  # the handles' ends
        t.set(x, 8, WOOD[4] if x == 0 else WOOD[3])
        t.set(x, 9, WOOD[2])
    legs(t, (2, 12))
    return t.image()


def trough_end():
    t = Tex()
    boards(t, WOOD, 93)
    rnd = random.Random(94)
    trough_board_rows(t, WOOD, rnd, 5, 10, seam=99)  # one thick end board, no seam
    strap(t, 4, lit=True)
    strap(t, 11, lit=False)
    # the handle, standing out from the board, and its shadow under it
    for x in range(6, 10):
        t.set(x, 8, WOOD[4])
        t.set(x, 9, WOOD[3] if x < 9 else WOOD[2])
        t.set(x, 10, WOOD[0])
    t.set(6, 9, WOOD[4])
    legs(t, (5, 9))
    return t.image()


def trough_top():
    t = Tex()
    boards(t, WOOD, 95)
    rnd = random.Random(96)
    # the floor: scrubbed boards along the trough, shaded under the north and west walls
    for y in range(5, 11):
        for x in range(3, 13):
            c = SCRUBBED[2] if rnd.random() < 0.72 else SCRUBBED[rnd.choice((1, 3))]
            if y == 8:
                c = SCRUBBED[1]
            elif y == 9 and rnd.random() < 0.4:
                c = SCRUBBED[3]
            if y == 5 or x == 3:
                c = SCRUBBED[0] if (y == 5 and x == 3) else SCRUBBED[1]
            t.set(x, y, c)
    # flour dusted round where the dough sits, thinning out
    for y in range(6, 11):
        for x in range(4, 13):
            d = math.hypot(x - 8.5, (y - 8) * 1.3)
            if rnd.random() < max(0.0, 0.5 - d * 0.1):
                t.set(x, y, FLOUR[rnd.choice((0, 1, 1, 2))])
    # rims: the tops of the boards, lit, with the straps' iron ends at the corners
    for x in range(1, 15):
        for y in (4, 11):
            t.set(x, y, WOOD[4] if rnd.random() < 0.6 else WOOD[3])
    for y in range(5, 11):
        for x in (1, 2, 13, 14):
            c = WOOD[3] if rnd.random() < 0.6 else WOOD[4]
            if x in (2, 14):
                c = WOOD[2] if rnd.random() < 0.6 else WOOD[3]
            t.set(x, y, c)
    for x, y in ((1, 4), (14, 4), (1, 11), (14, 11)):
        t.set(x, y, IRON[3] if (x, y) == (1, 4) else IRON[2])
    for x in (0, 15):  # handles
        for y in range(6, 10):
            t.set(x, y, WOOD[4] if y < 9 else WOOD[2])
    return t.image()


def trough_inside():
    t = Tex()
    boards(t, SCRUBBED, 97)
    rnd = random.Random(98)
    trough_board_rows(t, SCRUBBED, rnd, 0, 15)
    for x in range(N):  # flour settled along the bottom
        if rnd.random() < 0.3:
            t.set(x, 11, FLOUR[0])
    return t.image()


def trough_dough():
    t = Tex()
    rnd = random.Random(99)
    for y in range(N):
        for x in range(N):
            if y < 8:  # tops: pale with a dusting of flour
                c = DOUGH[3] if rnd.random() < 0.6 else DOUGH[rnd.choice((2, 4))]
                if rnd.random() < 0.15:
                    c = FLOUR[2]
            else:  # sides
                c = DOUGH[1] if rnd.random() < 0.7 else DOUGH[rnd.choice((0, 2))]
            t.set(x, y, c)
    return t.image()


def kneading_trough():
    return {
        'side': trough_side(), 'end': trough_end(), 'top': trough_top(),
        'inside': trough_inside(), 'bottom': plank_bottom(WOOD, 90), 'dough': trough_dough(),
    }


# ---- model previews: ray traced from the model's elements ----

SHADE = {'up': 1.0, 'down': 0.5, 'north': 0.8, 'south': 0.8, 'east': 0.6, 'west': 0.6}


def default_uv(name, lo, hi):
    """The uv the game gives a face that names none: where the face sits in its block."""
    x1, y1, z1 = lo
    x2, y2, z2 = hi
    return {'down': (x1, 16 - z2, x2, 16 - z1), 'up': (x1, z1, x2, z2),
            'north': (16 - x2, 16 - y2, 16 - x1, 16 - y1), 'south': (x1, 16 - y2, x2, 16 - y1),
            'west': (z1, 16 - y2, z2, 16 - y1), 'east': (16 - z2, 16 - y2, 16 - z1, 16 - y1)}[name]


def render_model(model, textures, view=(1, 1.1, -1), k=8, up=(0, 1, 0), shade=None):
    """Draws a block model's elements (no rotations) as the game shades them, seen along -view.
    textures: name in the model's texture map -> 16 x 16 image. For a model turned by its blockstate,
    give the view and the world's up in the model's frame, and shade by face name as they end up."""
    import numpy as np

    def norm(v):
        v = np.array(v, dtype=float)
        return v / np.linalg.norm(v)

    shade = shade or SHADE
    f = -norm(view)
    r = norm(np.cross(f, up))
    u = np.cross(r, f)
    centre = np.array((8.0, 8.0, 8.0))
    corners = np.array([(x, y, z) for x in (0, 16) for y in (0, 16) for z in (0, 16)], dtype=float) - centre
    xs, ys = corners @ r, corners @ u
    W, H = int((xs.max() - xs.min()) * k) + 2, int((ys.max() - ys.min()) * k) + 2
    sx = xs.min() + (np.arange(W) + 0.5) / k
    sy = ys.max() - (np.arange(H) + 0.5) / k
    SX, SY = np.meshgrid(sx, sy)
    origin = centre + SX[..., None] * r + SY[..., None] * u - 40 * f
    best = np.full((H, W), np.inf)
    out = np.zeros((H, W, 4), dtype=np.uint8)
    # face -> (axis, which bound, the two in-plane axes)
    faces = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}
    refs = model['textures']
    for e in model['elements']:
        lo, hi = np.array(e['from'], float), np.array(e['to'], float)
        for name, face in e['faces'].items():
            axis, side = faces[name]
            normal = np.zeros(3); normal[axis] = 1 if side else -1
            if normal @ f >= 0:
                continue  # facing away
            plane = (hi if side else lo)[axis]
            t = (plane - origin[..., axis]) / f[axis]
            p = origin + t[..., None] * f
            a, b = [i for i in range(3) if i != axis]
            hit = (p[..., a] >= lo[a]) & (p[..., a] <= hi[a]) & (p[..., b] >= lo[b]) & (p[..., b] <= hi[b]) & (t < best)
            if not hit.any():
                continue
            x, y, z = p[..., 0], p[..., 1], p[..., 2]
            x1, y1, z1 = lo; x2, y2, z2 = hi
            # where along the face, 0..1 from the uv's first corner to its second
            s, w = {
                'down': ((x - x1) / (x2 - x1), (z2 - z) / (z2 - z1)),
                'up': ((x - x1) / (x2 - x1), (z - z1) / (z2 - z1)),
                'north': ((x2 - x) / (x2 - x1), (y2 - y) / (y2 - y1)),
                'south': ((x - x1) / (x2 - x1), (y2 - y) / (y2 - y1)),
                'west': ((z - z1) / (z2 - z1), (y2 - y) / (y2 - y1)),
                'east': ((z2 - z) / (z2 - z1), (y2 - y) / (y2 - y1)),
            }[name]
            u1, v1, u2, v2 = face.get('uv') or default_uv(name, lo, hi)
            tu = np.floor(u1 + s * (u2 - u1)).astype(int)
            tv = np.floor(v1 + w * (v2 - v1)).astype(int)
            tu = np.clip(tu, math.floor(min(u1, u2)), math.ceil(max(u1, u2)) - 1)
            tv = np.clip(tv, math.floor(min(v1, v2)), math.ceil(max(v1, v2)) - 1)
            ref = face['texture'].lstrip('#')
            while refs.get(ref, '').startswith('#'):
                ref = refs[ref].lstrip('#')
            img = np.array(textures[ref].convert('RGBA'))
            col = img[tv, tu].astype(float)
            col[..., :3] *= shade[name]
            out[hit] = col[hit].astype(np.uint8)
            best[hit] = t[hit]
    return Image.fromarray(out, 'RGBA')


def model_views(path, textures, k=8):
    """Views of a model side by side: from the north-east, the south-west a little lower, and from high above."""
    import json
    with open(path) as fh:
        model = json.load(fh)
    views = [render_model(model, textures, v, k) for v in ((1, 1.1, -1), (-1.2, 0.7, 1), (0.5, 2.6, -0.8))]
    im = Image.new('RGBA', (sum(v.width for v in views) + 8 * (len(views) - 1), max(v.height for v in views)), (0, 0, 0, 0))
    x = 0
    for v in views:
        im.alpha_composite(v, (x, 0))
        x += v.width + 8
    return im


MODELS = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'src', 'main', 'resources',
                      'assets', 'concord', 'models', 'block')


def strip(frames):
    im = Image.new('RGBA', (N, N * len(frames)))
    for i, f in enumerate(frames):
        im.paste(f, (0, i * N))
    return im


def gif(frames, path, k=10, ms=100):
    big = [f.resize((N * k, N * k), Image.NEAREST).convert('P', palette=Image.ADAPTIVE) for f in frames]
    big[0].save(path, save_all=True, append_images=big[1:], duration=ms, loop=0)


def accessories(out):
    rows = []
    qt = [quern_top(i * math.tau / 8) for i in range(8)]
    qs = [quern_side(i) for i in range(8)]
    wood_bottom = plank_bottom(WOOD, 81)
    strip(qt).save(os.path.join(out, 'quern_top_working.png'))
    strip(qs).save(os.path.join(out, 'quern_side_working.png'))
    qt[0].save(os.path.join(out, 'quern_top.png')); qs[0].save(os.path.join(out, 'quern_side.png'))
    wood_bottom.save(os.path.join(out, 'quern_bottom.png'))
    rows.append(('quern', [qs[0], qt[0], wood_bottom, qt[2], qt[4]], iso(qt[0], qs[0], qs[0], 6)))
    gif([iso(a, b, b, 8) for a, b in zip(qt, qs)], os.path.join(out, '_quern.gif'), k=1, ms=150)

    fire = [oven_front(i) for i in range(6)]
    cold, side, top = oven_front(), oven_side(), oven_top()
    strip(fire).save(os.path.join(out, 'oven_front_on.png'))
    cold.save(os.path.join(out, 'oven_front.png')); side.save(os.path.join(out, 'oven_side.png')); top.save(os.path.join(out, 'oven_top.png'))
    rows.append(('oven', [cold, fire[0], side, top, fire[3]], iso(top, cold, side, 6)))
    gif([f for f in fire], os.path.join(out, '_oven.gif'), ms=120)

    gs, gt = granary_side(), granary_top()
    gs.save(os.path.join(out, 'granary_side.png')); gt.save(os.path.join(out, 'granary_top.png'))
    wood_bottom.save(os.path.join(out, 'granary_bottom.png'))
    rows.append(('granary', [gs, gt, wood_bottom], iso(gt, gs, gs, 6)))

    wt, ws, wb = workbench_top(), table_side(WOOD, 62), plank_bottom(WOOD, 63)
    wt.save(os.path.join(out, 'workbench_top.png')); ws.save(os.path.join(out, 'workbench_side.png')); wb.save(os.path.join(out, 'workbench_bottom.png'))
    wl = table_leg(WOOD, 64)
    wl.save(os.path.join(out, 'workbench_leg.png'))
    rows.append(('workbench', [wt, ws, wb, wl], model_views(os.path.join(MODELS, 'workbench.json'),
                                                           {'top': wt, 'side': ws, 'bottom': wb, 'leg': wl}, 6)))

    st = [study_top(i) for i in range(4)]
    ss, sb = table_side(DARKWOOD, 72), plank_bottom(DARKWOOD, 73)
    strip(st).save(os.path.join(out, 'study_desk_top.png')); ss.save(os.path.join(out, 'study_desk_side.png')); sb.save(os.path.join(out, 'study_desk_bottom.png'))
    sl = table_leg(DARKWOOD, 74)
    sl.save(os.path.join(out, 'study_desk_leg.png'))
    rows.append(('study desk', [st[0], ss, sb, sl, st[1]], model_views(os.path.join(MODELS, 'study_desk.json'),
                                                                     {'top': st[0], 'side': ss, 'bottom': sb, 'leg': sl}, 6)))

    kt = kneading_trough()
    for face, img in kt.items():
        img.save(os.path.join(out, f'kneading_trough_{face}.png'))
    rows.append(('kneading trough', [kt['side'], kt['end'], kt['top'], kt['inside'], kt['dough']],
                 model_views(os.path.join(MODELS, 'kneading_trough.json'), kt, 6)))
    sheet([('kneading trough', [kt['side'], kt['end'], kt['top']],
            model_views(os.path.join(MODELS, 'kneading_trough.json'), kt, 14))],
          os.path.join(out, '_kneading_trough.png'))
    sheet(rows, os.path.join(out, '_accessories.png'))


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    rows = []
    for name in EMBLEMS:
        f = controller(name)
        for face, img in f.items():
            img.save(os.path.join(out, f'{name}_{face}.png'))
        rows.append((name, [f['side'], f['top'], f['bottom']], iso(f['top'], f['side'], f['side'], 6)))
    sheet(rows, os.path.join(out, '_sheet.png'))
    accessories(out)
