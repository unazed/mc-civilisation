import math, os, random, sys
from PIL import Image, ImageDraw

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cols):
    return [hexc(c) for c in cols]


class Canvas:
    def __init__(self):
        self.px = {}

    def paint(self, shape, ramp, outline=True):
        """shape: {(x,y): level 1..5 or an rgb tuple}. Outline goes round it first, over what's there."""
        if outline:
            for (x, y) in shape:
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    p = (x + dx, y + dy)
                    if p not in shape and 0 <= p[0] < N and 0 <= p[1] < N:
                        self.px[p] = ramp[0]
        for p, v in shape.items():
            if 0 <= p[0] < N and 0 <= p[1] < N:
                self.px[p] = v if isinstance(v, tuple) else ramp[max(1, min(5, v))]

    def image(self):
        im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
        for (x, y), c in self.px.items():
            im.putpixel((x, y), c + (255,))
        return im


# ---- shapes ----

def inside(pts, x, y):
    c = False
    n = len(pts)
    for i in range(n):
        x1, y1 = pts[i]
        x2, y2 = pts[(i + 1) % n]
        if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
            c = not c
    return c


def tidy(mask):
    mask = set(mask)
    changed = True
    while changed:
        changed = False
        for p in list(mask):
            n = sum((p[0] + dx, p[1] + dy) in mask for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if n < 2:
                mask.discard(p)
                changed = True
    return mask


def blob(rng, cx, cy, rx, ry, n=8, jit=0.25, rot=0.0):
    pts = []
    for i in range(n):
        a = rot + 2 * math.pi * i / n + rng.uniform(-0.25, 0.25) * (6.0 / n)
        r = 1 + rng.uniform(-jit, jit)
        pts.append((cx + rx * r * math.cos(a), cy + ry * r * math.sin(a)))
    m = {(x, y) for y in range(1, N - 1) for x in range(1, N - 1) if inside(pts, x + 0.5, y + 0.5)}
    return tidy(m)


def lit(mask):
    xs = [p[0] for p in mask]
    ys = [p[1] for p in mask]
    x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
    span = max(1, (x1 - x0) + (y1 - y0))
    return lambda p: 1 - ((p[0] - x0) + (p[1] - y0)) / span


def facets(rng, mask, k=6, jitter=0.9, rim=True):
    t = lit(mask)
    pts = sorted(mask)
    seeds = rng.sample(pts, min(k, len(pts)))
    off = {s: rng.uniform(-jitter, jitter) for s in seeds}
    out = {}
    for p in pts:
        s = min(seeds, key=lambda q: (q[0] - p[0]) ** 2 + (q[1] - p[1]) ** 2)
        out[p] = int(round(max(1, min(5, 1 + 4 * (0.6 * t(s) + 0.4 * t(p)) + off[s]))))
    if rim:
        for (x, y) in pts:
            if (x + 1, y) not in mask or (x, y + 1) not in mask:
                out[(x, y)] = max(1, out[(x, y)] - 1)
            elif (x - 1, y) not in mask and (x, y - 1) not in mask:
                out[(x, y)] = min(5, out[(x, y)] + 1)
    return out


def smooth(mask, shine=True):
    xs = [p[0] for p in mask]
    ys = [p[1] for p in mask]
    cx, cy = (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2
    rx, ry = (max(xs) - min(xs)) / 2 + 0.5, (max(ys) - min(ys)) / 2 + 0.5
    out = {}
    for (x, y) in mask:
        d = (-(x - cx) / rx - (y - cy) / ry) / 1.6
        out[(x, y)] = int(round(max(1, min(5, 3 + 2.4 * d))))
    if shine:
        hx, hy = int(round(cx - rx * 0.45)), int(round(cy - ry * 0.45))
        for p in ((hx, hy), (hx + 1, hy)):
            if p in out:
                out[p] = 5
    return out


def box(x, y, w, h, d, lv=(5, 3, 2)):
    """Oblique box: front face w x h with its top-left at (x, y), depth d up and to the right."""
    s = {}
    for k in range(1, d + 1):
        for i in range(x + k, x + w + k):
            s[(i, y - k)] = lv[0] - (1 if k == d and d > 1 else 0)
        for j in range(y - k + 1, y + h - k):
            s[(x + w - 1 + k, j)] = lv[2] - (1 if j == y + h - k - 1 else 0)
    for i in range(x, x + w):
        for j in range(y, y + h):
            v = lv[1]
            if j == y or i == x:
                v += 1
            if j == y + h - 1 and i > x:
                v -= 1
            s[(i, j)] = v
    return s


def blade(x0, y0, x1, y1, w, lv=(5, 3), point=False):
    """A long crystal from its base (x0, y0) to its tip (x1, y1), lighter on the side facing the light."""
    s = {}
    dx, dy = x1 - x0, y1 - y0
    L = math.hypot(dx, dy)
    ux, uy = dx / L, dy / L
    for y in range(N):
        for x in range(N):
            px, py = x + 0.5 - x0, y + 0.5 - y0
            a = px * ux + py * uy
            c = px * -uy + py * ux
            if a < 0 or a > L:
                continue
            half = w / 2 * (max(0.18, 1 - a / L) if point else min(1.0, (L - a) / 1.6 + 0.25))
            if abs(c) <= half:
                # the normal (-uy, ux); the light comes from (-1, -1)
                side = c * (uy - ux)
                s[(x, y)] = lv[0] if side >= 0 else lv[1]
    return s


def mound(rng, x0, x1, base, height, power=0.8):
    cx = (x0 + x1) / 2
    half = (x1 - x0) / 2 + 0.5
    s = {}
    for x in range(x0, x1 + 1):
        u = abs(x + 0.5 - cx - 0.5) / half
        hgt = max(1, int(round(height * (1 - u ** 2) ** power)))
        for j in range(hgt):
            y = base - j
            v = 3 + (1 if x < cx else -1) * (1 if rng.random() < 0.75 else 0) + rng.choice((-1, 0, 0, 0, 1))
            if j == hgt - 1:
                v += 1
            if j == 0:
                v -= 1
            s[(x, y)] = max(1, min(5, v))
    return s


# ---- overlays ----

def specks(rng, shape, cols, n, keep_edge=True):
    pts = [p for p in sorted(shape) if not keep_edge or all((p[0] + dx, p[1] + dy) in shape
                                                           for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))]
    for p in rng.sample(pts, min(n, len(pts))):
        shape[p] = rng.choice(cols)


def vein(rng, shape, cols, x, y, dx, dy, steps):
    for _ in range(steps):
        if (x, y) in shape:
            shape[(x, y)] = rng.choice(cols)
        if rng.random() < 0.55:
            x += dx
        if rng.random() < 0.75:
            y += dy
        if rng.random() < 0.2:
            x -= dx


def bands(shape, cx, cy, period, seq, sx=1.0, sy=1.0):
    for (x, y) in list(shape):
        d = math.hypot((x - cx) * sx, (y - cy) * sy)
        shape[(x, y)] = max(1, min(5, shape[(x, y)] + seq[int(d / period) % len(seq)]))


def patch(rng, shape, cols, k, size):
    pts = sorted(shape)
    for _ in range(k):
        c = rng.choice(pts)
        for p in pts:
            if abs(p[0] - c[0]) + abs(p[1] - c[1]) <= size and rng.random() < 0.8:
                lvl = shape[p] if isinstance(shape[p], int) else 3
                shape[p] = cols[max(0, min(len(cols) - 1, (lvl - 1) * len(cols) // 5))]


def flip(shape):
    return {(N - 1 - x, y): v for (x, y), v in shape.items()}


# ---- minerals ----

P = {
    'hematite': R('#221215', '#47262a', '#6c3634', '#92463c', '#b56a58', '#dba692'),
    'magnetite': R('#0b0c11', '#1b1d25', '#2b2f3b', '#424959', '#677189', '#a9b6d0'),
    'limonite': R('#352106', '#6b4712', '#96691c', '#bd8c2a', '#d9ae45', '#f0d27a'),
    'peat': R('#120b06', '#2a1a0e', '#3d2715', '#52361e', '#69472a', '#80593a'),
    'limestone': R('#4a463c', '#8c8674', '#a9a38f', '#c2bda8', '#d8d4c2', '#ece9dc'),
    'dolomite': R('#57423c', '#a08a84', '#bfa8a0', '#d8c4bc', '#ebdcd4', '#faf2ec'),
    'galena': R('#1b1f25', '#3e454f', '#5c6672', '#808c9a', '#aab6c4', '#e6eef6'),
    'sphalerite': R('#100704', '#2c120a', '#4a2010', '#6e3416', '#9c5a24', '#e0a850'),
    'fluorite': R('#1f0e36', '#4a2a78', '#6c44a8', '#8e68cc', '#b494e4', '#e0ccf8'),
    'fluorite_green': R('#0f3a2e', '#1c5a48', '#2a7c62', '#38a080', '#5cc0a0', '#a4e8cc'),
    'fireclay': R('#3a3024', '#75664f', '#927f63', '#ab9878', '#c2b090', '#d9caac'),
    'siderite': R('#281307', '#5c3015', '#84481f', '#a8632e', '#c98a4c', '#ecc088'),
    'halite': R('#74595e', '#bfa9ad', '#dccacd', '#efe0e2', '#f9f0f0', '#ffffff'),
    'sylvite': R('#571f0d', '#a84a20', '#d06a30', '#e88c4c', '#f4b07c', '#fcd8b8'),
    'gypsum': R('#55585b', '#a4a8aa', '#c4c8ca', '#dcdfe0', '#eef0f0', '#ffffff'),
    'borax': R('#47525d', '#98a4ae', '#b8c4cc', '#d4dde2', '#e8eef0', '#ffffff'),
    'nitre': R('#5a5546', '#a8a490', '#c8c4b0', '#e0dccc', '#f0eee2', '#fffef8'),
    'pyrite': R('#372906', '#6e5810', '#a08420', '#c8aa38', '#e6cc5c', '#fff4a8'),
    'cassiterite': R('#0e0907', '#241812', '#3a281c', '#523a28', '#7a5a3c', '#c8a878'),
    'wolframite': R('#0a080a', '#1c181c', '#2e282c', '#443c40', '#665c60', '#b0a8ac'),
    'quartz': R('#5b5a60', '#a9a8ae', '#c6c5ca', '#dddce0', '#eeedf0', '#ffffff'),
    'beryl': R('#0a3632', '#1c7468', '#2ea08c', '#4cc4a8', '#84e0c8', '#d0f8ec'),
    'rock': R('#2a2927', '#4c4a47', '#62605c', '#7a7873', '#928f8a', '#aaa8a2'),
    'mica': R('#28221c', '#5a4e3c', '#8a7a5c', '#b4a47c', '#d8cca4', '#f8f0d4'),
    'kaolin': R('#5c574e', '#b4aea0', '#d0cabc', '#e4dfd2', '#f2eee4', '#fefcf6'),
    'garnet': R('#210309', '#4c0a14', '#7a1220', '#a81c2c', '#d04048', '#f89090'),
    'bauxite': R('#2e110a', '#6a2c18', '#904024', '#b25a34', '#cc7c50', '#e8b08c'),
    'pyrolusite': R('#09090b', '#1a1a1e', '#2a2b30', '#3e4046', '#5c5e66', '#9498a4'),
    'marble': R('#56565b', '#a8a8ac', '#c8c8cc', '#e0e0e2', '#f0f0f2', '#ffffff'),
    'lazurite': R('#080d38', '#14207c', '#1c30a8', '#2c48cc', '#5070e4', '#98b0f8'),
    'graphite': R('#0b0b0d', '#1e1f22', '#303236', '#484b50', '#6c7078', '#b4b8c0'),
    'placer_gold': R('#462904', '#8c5c0c', '#c48c14', '#ecb824', '#fcdc58', '#fff8b8'),
    'chalcopyrite': R('#2f2408', '#6a5412', '#9c7c1c', '#c8a02c', '#e6c450', '#fff09c'),
    'malachite': R('#032017', '#0a4c34', '#127450', '#1c9c6c', '#44c48c', '#9cecc0'),
    'sulfur': R('#473c03', '#8c7808', '#c4ac10', '#e8d020', '#f8ec50', '#fffcb0'),
    'chromite': R('#0b0907', '#1e1a16', '#322c24', '#4a4236', '#6c6250', '#a89c84'),
    'pentlandite': R('#262015', '#5a4c34', '#84744e', '#aa9a6c', '#ccbe90', '#f2e9c6'),
    'jade': R('#0a2715', '#1c5430', '#2c7844', '#48a060', '#7cc48c', '#c4ecc8'),
    'pumice': R('#46443f', '#8a8680', '#a4a09a', '#bcb8b2', '#d2cec8', '#e8e6e0'),
    'lignite': R('#1c1209', '#3a2614', '#523621', '#6b482e', '#86603f', '#a98258'),
    'bituminous_coal': R('#050506', '#141416', '#222327', '#33353b', '#50535c', '#8d92a0'),
    'anthracite': R('#020203', '#0d0e12', '#191b22', '#2a2e3a', '#4c5468', '#c4d0ea'),
    'cinnabar': R('#33060a', '#6e0e14', '#a3161c', '#cf2a26', '#ea5a44', '#ffb09a'),
    'gold': R('#4a2c04', '#8c5c0c', '#c48c14', '#ecb824', '#fcdc58', '#fff8b8'),
    'diamond': R('#2e5466', '#74a6ba', '#a2cfe0', '#c6e6f2', '#e2f5fb', '#ffffff'),
    'amethyst': R('#1c0a36', '#3e1c74', '#5e30a4', '#8450cc', '#ae84e8', '#e4d0fc'),
    'basalt': R('#101114', '#26282d', '#363940', '#494d55', '#61656e', '#8a8f99'),
    'obsidian': R('#020104', '#0c0814', '#161022', '#261c3a', '#4a3c6c', '#c8bcf0'),
}


def chunk(name, seed, rx=6.0, ry=5.2, n=8, jit=0.22, k=7, cx=7.6, cy=7.8, rot=0.3, jitter=0.9):
    rng = random.Random(seed)
    m = blob(rng, cx, cy, rx, ry, n, jit, rot)
    return rng, facets(rng, m, k, jitter)


def m_hematite(c):
    rng, s = chunk('hematite', 11, k=8)
    vein(rng, s, R('#c0503c', '#a8402f'), 4, 5, 1, 1, 8)
    for p in ((5, 4), (6, 4), (4, 6)):
        if p in s:
            s[p] = hexc('#e6c4b8')
    c.paint(s, P['hematite'])


def m_magnetite(c):
    rng = random.Random(4)
    c.paint(facets(rng, blob(rng, 7.5, 8.5, 6.2, 4.6, 7, 0.15, 0.1), 5), P['magnetite'])
    # octahedra standing on the mass
    for (x, y, h) in ((4, 6, 3), (9, 5, 4)):
        s = {}
        for j in range(h):
            for i in range(-j, j + 1):
                s[(x + i, y - h + 1 + j)] = 5 if i < 0 else (4 if i == 0 else 2)
        for j in range(1, h):
            for i in range(-(h - 1 - j), h - j):
                s[(x + i, y + j)] = 3 if i < 0 else 1
        c.paint(s, P['magnetite'])


def m_limonite(c):
    rng = random.Random(24)
    m = blob(rng, 7.6, 8.0, 6.2, 5.2, 9, 0.3, 0.2)
    s = facets(rng, m, 10, 1.2)
    patch(rng, s, R('#4a2a0a', '#70420f', '#8a5414', '#a4681c', '#bc8228'), 2, 1)
    specks(rng, s, [P['limonite'][5], hexc('#4f2f0c')], 5)
    c.paint(s, P['limonite'])


def m_peat(c):
    rng = random.Random(5)
    s = box(1, 7, 11, 6, 3, lv=(4, 3, 2))
    for p in list(s):
        if rng.random() < 0.28:
            s[p] = max(1, s[p] - 1)
    for _ in range(7):
        x, y = rng.randint(2, 9), rng.randint(8, 12)
        for i in range(rng.randint(2, 3)):
            if (x + i, y) in s:
                s[(x + i, y)] = 1
    for p in ((4, 5), (8, 4), (11, 5), (6, 6)):
        if p in s:
            s[p] = hexc('#7d8a3a')
    for p in ((3, 9), (8, 11), (6, 8)):
        s[p] = hexc('#9a7a48')
    c.paint(s, P['peat'])


def m_limestone(c):
    rng = random.Random(31)
    m = blob(rng, 7.6, 8.0, 6.3, 5.0, 6, 0.14, 0.5)
    s = facets(rng, m, 5, 0.6)
    specks(rng, s, [P['limestone'][2], P['limestone'][1]], 7)
    # a shell
    for p, v in (((6, 8), 5), ((7, 8), 5), ((5, 9), 5), ((8, 9), 2), ((6, 9), 2), ((7, 9), 5), ((6, 10), 2), ((7, 10), 2)):
        if p in s:
            s[p] = v
    c.paint(s, P['limestone'])


def m_dolomite(c):
    rng, s = chunk('dolomite', 8, rx=6.2, ry=5.0, n=7, k=8, jit=0.2, jitter=0.8, rot=0.7)
    vein(rng, s, R('#f6c9c0', '#eeb4aa'), 3, 6, 1, 1, 9)
    specks(rng, s, R('#ffffff', '#e6a79c', '#c98f86'), 6)
    c.paint(s, P['dolomite'])


def m_galena(c):
    c.paint(box(6, 4, 5, 5, 2), P['galena'])
    c.paint(box(1, 8, 6, 6, 2), P['galena'])
    s = box(8, 10, 4, 4, 2)
    c.paint(s, P['galena'])
    for p in ((2, 9), (3, 9), (9, 11)):
        c.px[p] = P['galena'][5]
    c.px[(7, 5)] = P['galena'][5]


def m_sphalerite(c):
    rng, s = chunk('sphalerite', 17, rx=6.0, ry=5.4, n=7, jit=0.26, k=8, jitter=1.2)
    specks(rng, s, [hexc('#f4d488'), hexc('#d89838')], 4)
    c.paint(s, P['sphalerite'])


def m_fluorite(c):
    c.paint(box(7, 5, 6, 6, 2), P['fluorite_green'])
    c.paint(box(1, 7, 7, 7, 2), P['fluorite'])
    c.paint(box(9, 10, 4, 4, 1), P['fluorite'])
    for p in ((3, 9), (4, 10), (3, 10)):
        c.px[p] = P['fluorite'][5]
    c.px[(9, 7)] = P['fluorite_green'][5]
    # colour zoning in the big cube
    for x in range(2, 7):
        c.px[(x, 12)] = P['fluorite_green'][2]
    for x in range(3, 7):
        c.px[(x, 11)] = P['fluorite'][2]


def m_fireclay(c):
    rng = random.Random(3)
    m = blob(rng, 7.5, 8.0, 5.6, 5.0, 14, 0.07)
    s = smooth(m, shine=False)
    specks(rng, s, [P['fireclay'][2], P['fireclay'][4], hexc('#8f7f68')], 10, keep_edge=False)
    c.paint(s, P['fireclay'])


def m_siderite(c):
    rng, s = chunk('siderite', 9, rx=6.2, ry=5.2, n=6, k=6, jit=0.24, jitter=0.9, rot=0.2)
    for (x, y) in list(s):
        if (x - y) % 5 == 0 and (x + 1, y) in s and (x, y + 1) in s:
            s[(x, y)] = max(1, s[(x, y)] - 1)
        elif (x - y) % 5 == 1 and s[(x, y)] >= 3:
            s[(x, y)] = min(5, s[(x, y)] + 1)
    for p in ((5, 4), (6, 4), (4, 7)):
        if p in s:
            s[p] = hexc('#fbe9b8')
    c.paint(s, P['siderite'])


def m_halite(c):
    c.paint(box(6, 4, 6, 6, 2, lv=(5, 4, 2)), P['halite'])
    c.paint(box(1, 8, 6, 6, 2, lv=(5, 4, 2)), P['halite'])
    c.paint(box(9, 11, 3, 3, 1, lv=(5, 4, 2)), P['halite'])
    for p in ((3, 10), (4, 11), (8, 6), (9, 7)):
        c.px[p] = hexc('#f3c9c4')
    for p in ((2, 12), (5, 9), (10, 8)):
        c.px[p] = hexc('#e3b7b4')


def m_sylvite(c):
    rng = random.Random(41)
    m = blob(rng, 7.6, 8.0, 6.0, 5.2, 6, 0.18, 0.8)
    s = facets(rng, m, 5, 0.7)
    specks(rng, s, [hexc('#fff0e0'), hexc('#f8c8a0')], 6)
    patch(rng, s, R('#8a2c14', '#b84020', '#d85a30', '#f08050', '#f8b088'), 2, 2)
    c.paint(s, P['sylvite'])


def m_gypsum(c):
    for b in ((8, 14, 2, 3, 3.2), (8, 14, 13, 4, 3.2), (8, 14, 7.5, 1, 3.6), (7, 14, 1.5, 9, 2.6), (9, 14, 14.5, 10, 2.6)):
        c.paint(blade(*b, lv=(5, 3)), P['gypsum'])
    c.paint({(x, y): (2 if x > 8 else 4) for x in range(5, 11) for y in (13, 14)}, P['gypsum'])


def m_borax(c):
    rng = random.Random(14)
    m = blob(rng, 7.6, 8.0, 6.2, 5.0, 7, 0.24, 0.4)
    s = facets(rng, m, 11, 1.0)
    specks(rng, s, [hexc('#ffffff'), hexc('#c0d4e4'), hexc('#a4bcd0')], 9)
    c.paint(s, P['borax'])


def m_nitre(c):
    rng = random.Random(6)
    s = mound(rng, 1, 14, 13, 9)
    c.paint(s, P['nitre'])
    # needles
    for (x, y, n) in ((5, 8, 3), (9, 9, 3), (7, 5, 2), (11, 11, 2), (3, 11, 2)):
        for i in range(n):
            if (x + i, y - i) in s:
                c.px[(x + i, y - i)] = P['nitre'][5]
                if (x + i, y - i + 1) in s:
                    c.px[(x + i, y - i + 1)] = P['nitre'][2]


def m_pyrite(c):
    c.paint(box(7, 5, 6, 6, 2), P['pyrite'])
    c.paint(box(1, 6, 7, 7, 2), P['pyrite'])
    c.paint(box(6, 10, 5, 5, 1), P['pyrite'])
    # striated faces
    for y in (8, 10, 12):
        for x in range(2, 6):
            c.px[(x, y)] = P['pyrite'][2]
    for p in ((2, 7), (3, 7), (8, 6), (7, 11)):
        c.px[p] = P['pyrite'][5]


def m_cassiterite(c):
    rng = random.Random(2)
    c.paint(facets(rng, blob(rng, 7.5, 9.5, 6.2, 4.2, 8, 0.2), 5, 0.5), P['quartz'])
    for (x, y, h) in ((5, 8, 5), (10, 9, 4), (7, 11, 3)):
        s = {}
        for j in range(h):
            for i in range(-j, j + 1):
                s[(x + i, y - h + 1 + j)] = 5 if (i == -j and j > 0) else (4 if i < 0 else (3 if i == 0 else 2))
        for j in range(1, 3):
            for i in range(-(h - 1), h):
                if abs(i) <= h - 1 - (j - 1):
                    s[(x + i, y + j)] = 3 if i < 0 else 1
        c.paint(s, P['cassiterite'])


def m_wolframite(c):
    rng = random.Random(12)
    c.paint(facets(rng, blob(rng, 7.5, 11.0, 6.4, 3.2, 9, 0.2), 6, 0.6), P['quartz'])
    for b in ((3.5, 12, 2, 3.5, 3.0), (11.5, 12, 13.5, 4.5, 3.0), (7.5, 13, 7.5, 1.5, 3.4)):
        c.paint(blade(*b, lv=(4, 2)), P['wolframite'])
    for p in ((2, 6), (7, 4), (7, 7), (12, 7)):
        if c.px.get(p) == P['wolframite'][4]:
            c.px[p] = P['wolframite'][5]


BERYL = [
    "................",
    "......oooo......",
    "....oo5555oo....",
    "....o555554o....",
    "....o455542o....",
    "....o443322o....",
    "....o543322o....",
    "....o543322o....",
    "....o443321o....",
    "....o443322o....",
    "....o443322o....",
    "....o343321o....",
]


def m_beryl(c):
    rng = random.Random(7)
    for y, row in enumerate(BERYL):
        for x, ch in enumerate(row):
            if ch == 'o':
                c.px[(x, y)] = P['beryl'][0]
            elif ch != '.':
                c.px[(x, y)] = P['beryl'][int(ch)]
    c.paint(facets(rng, blob(rng, 7.5, 12.6, 6.4, 2.2, 10, 0.15), 6, 0.6), P['rock'])
    for x in range(5, 11):
        c.px[(x, 11)] = P['beryl'][(3, 4, 4, 3, 2, 1)[x - 5]]


def m_mica(c):
    layers = ((7.5, 12, 6.0), (7.0, 10, 5.6), (8.0, 8, 5.8), (7.5, 6, 5.4), (7.8, 4, 5.0))
    for n, (cx, cy, rx) in enumerate(layers):
        s = {}
        for y in (cy - 1, cy, cy + 1):
            for x in range(N):
                u = (x + 0.5 - cx - 0.5) / rx
                v = (y - cy) / 1.9
                if u * u + v * v <= 1:
                    s[(x, y)] = 5 if n % 2 == 0 else 4
                    if u > 0.45:
                        s[(x, y)] -= 1
        for (x, y) in list(s):
            if (x, y + 1) not in s:
                s[(x, y + 1)] = 2 if x < cx + 2 else 1
        c.paint(s, P['mica'])
    for p in ((5, 3), (6, 3), (7, 4)):
        c.px[p] = hexc('#ffffff')


def m_kaolin(c):
    rng = random.Random(19)
    m = blob(rng, 6.8, 7.4, 5.6, 5.0, 7, 0.2, 0.6)
    c.paint(facets(rng, m, 6, 0.5), P['kaolin'])
    c.paint({(12, 12): 4, (13, 12): 3, (12, 13): 3, (13, 13): 2}, P['kaolin'])
    c.paint({(9, 13): 4, (10, 13): 3}, P['kaolin'])


def m_garnet(c):
    rng = random.Random(21)
    c.paint(facets(rng, blob(rng, 7.5, 10.5, 6.4, 3.8, 9, 0.18), 6, 0.6), P['rock'])
    for (cx, cy, r, sd) in ((6.0, 6.5, 4.2, 3), (11.0, 9.5, 2.6, 5)):
        rr = random.Random(sd)
        m = blob(rr, cx, cy, r, r, 6, 0.05, 0.52)
        s = facets(rr, m, 6, 0.8)
        c.paint(s, P['garnet'])
    c.px[(4, 4)] = P['garnet'][5]
    c.px[(5, 4)] = hexc('#ffd0d0')
    c.px[(10, 8)] = P['garnet'][5]


def m_bauxite(c):
    rng = random.Random(27)
    m = blob(rng, 7.6, 8.0, 6.2, 5.2, 10, 0.14, 0.2)
    s = facets(rng, m, 5, 0.6)
    for (x, y) in ((4, 5), (8, 4), (11, 7), (3, 9), (7, 8), (10, 11), (6, 11)):
        for p, v in (((x, y), hexc('#f0d8b4')), ((x + 1, y), hexc('#dcb88c')), ((x, y + 1), hexc('#dcb88c')), ((x + 1, y + 1), hexc('#a8744c'))):
            if p in s:
                s[p] = v
    c.paint(s, P['bauxite'])


def m_pyrolusite(c):
    rng = random.Random(33)
    m = blob(rng, 7.6, 8.0, 6.2, 5.2, 11, 0.22, 0.1)
    s = facets(rng, m, 12, 1.3)
    specks(rng, s, [P['pyrolusite'][5], hexc('#c8ccd8')], 6)
    c.paint(s, P['pyrolusite'])


def m_marble(c):
    rng = random.Random(10)
    s = box(1, 6, 10, 8, 3, lv=(5, 4, 3))
    vein(rng, s, R('#8f8f98', '#a9a9b2'), 2, 6, 1, 1, 14)
    vein(rng, s, R('#8f8f98', '#b5b5bd'), 9, 4, -1, 1, 13)
    vein(rng, s, R('#a9a9b2'), 12, 6, 0, 1, 7)
    c.paint(s, P['marble'])


def m_lazurite(c):
    rng, s = chunk('lazurite', 29, k=7, jit=0.2)
    vein(rng, s, R('#e8e8f0', '#c4c8dc'), 3, 5, 1, 1, 9)
    vein(rng, s, R('#e8e8f0', '#c4c8dc'), 11, 5, -1, 1, 5)
    specks(rng, s, R('#e6cc5c', '#fff4a8', '#c8aa38'), 6)
    c.paint(s, P['lazurite'])


def m_graphite(c):
    rng = random.Random(15)
    m = blob(rng, 7.6, 8.0, 6.2, 5.0, 7, 0.2, 0.9)
    s = facets(rng, m, 4, 0.5)
    # flaky cleavage: diagonal sheen lines
    for (x, y) in list(s):
        if (x + y) % 4 == 0 and s[(x, y)] >= 2:
            s[(x, y)] = min(5, s[(x, y)] + 2)
        elif (x + y) % 4 == 1:
            s[(x, y)] = max(1, s[(x, y)] - 1)
    c.paint(s, P['graphite'])


def m_placer_gold(c):
    sand = R('#3c3024', '#6c5a44', '#8a765a', '#a48e70', '#bca888', '#d4c4a8')
    rng = random.Random(18)
    s = mound(rng, 1, 14, 13, 5, 0.6)
    c.paint(s, sand)
    for (cx, cy, rx, ry, sd) in ((4.5, 8.0, 2.4, 2.0, 1), (10.5, 7.5, 2.8, 2.2, 2), (7.5, 4.5, 2.0, 1.8, 3), (7.5, 10.5, 2.2, 1.6, 4)):
        rr = random.Random(sd)
        m = blob(rr, cx, cy, rx, ry, 7, 0.2)
        c.paint(smooth(m), P['placer_gold'])
    for p in ((2, 12), (12, 12), (5, 12), (13, 11)):
        c.px[p] = P['placer_gold'][4]


def m_chalcopyrite(c):
    rng, s = chunk('chalcopyrite', 37, k=9, jit=0.24, jitter=1.0)
    patch(rng, s, R('#3a2468', '#5a3c9c', '#3c5cb4', '#4c8cc4', '#b4488c'), 3, 2)
    specks(rng, s, [P['chalcopyrite'][5]], 3)
    c.paint(s, P['chalcopyrite'])


def m_malachite(c):
    rng = random.Random(13)
    m = set()
    for (cx, cy, r) in ((5.0, 9.0, 4.0), (10.0, 8.5, 4.2), (7.5, 5.5, 3.4), (8.0, 11.5, 3.0)):
        m |= {(x, y) for x in range(1, 15) for y in range(1, 15) if (x + 0.5 - cx) ** 2 + (y + 0.5 - cy) ** 2 <= r * r}
    s = {p: 3 for p in tidy(m)}
    t = lit(s)
    for p in s:
        s[p] = int(round(2 + 2 * t(p)))
    bands(s, 9.5, 9.5, 1.5, (1, -1, 0, -1), 1.0, 1.25)
    c.paint(s, P['malachite'])
    for p in ((4, 6), (5, 6), (7, 3)):
        if p in s:
            c.px[p] = P['malachite'][5]


def m_sulfur(c):
    rng = random.Random(25)
    c.paint(facets(rng, blob(rng, 7.5, 10.0, 6.3, 4.2, 9, 0.2), 7, 0.9), P['sulfur'])
    for (x, y, h) in ((4, 7, 4), (9, 6, 5), (12, 9, 3)):
        s = {}
        for j in range(h):
            for i in range(-j, j + 1):
                s[(x + i, y - h + 1 + j)] = 5 if i <= 0 else 3
        for j in range(1, h):
            for i in range(-(h - 1 - j), h - j):
                s[(x + i, y + j)] = 4 if i < 0 else 2
        c.paint(s, P['sulfur'])


def m_chromite(c):
    rng, s = chunk('chromite', 46, k=9, jit=0.2, jitter=1.1, rot=0.9)
    patch(rng, s, R('#1c3c24', '#2c5c34', '#3c7c4c', '#5c9c64', '#84bc84'), 2, 1)
    specks(rng, s, [P['chromite'][5], hexc('#d0c8b8')], 5)
    c.paint(s, P['chromite'])


def m_pentlandite(c):
    rng, s = chunk('pentlandite', 52, rx=6.2, ry=5.2, n=6, k=10, jit=0.26, jitter=1.3, rot=1.3)
    vein(rng, s, [P['pentlandite'][1]], 4, 4, 1, 1, 10)
    for p in ((5, 4), (6, 5), (9, 6), (4, 8)):
        if p in s:
            s[p] = hexc('#fff0c8')
    c.paint(s, P['pentlandite'])


def m_jade(c):
    rng = random.Random(16)
    m = blob(rng, 7.6, 8.0, 6.2, 4.8, 16, 0.07, 0.3)
    s = smooth(m)
    vein(rng, s, [P['jade'][4], P['jade'][5]], 5, 5, 1, 1, 6)
    patch(rng, s, [P['jade'][1], P['jade'][2], P['jade'][3], P['jade'][4], P['jade'][5]], 1, 1)
    # a weathered rind at the bottom
    for (x, y) in list(s):
        if (x, y + 1) not in m and x > 5:
            s[(x, y)] = hexc('#7a6238')
    c.paint(s, P['jade'])


def m_pumice(c):
    rng = random.Random(22)
    m = blob(rng, 7.6, 8.0, 6.3, 5.2, 12, 0.14, 0.2)
    s = facets(rng, m, 4, 0.4)
    for (x, y) in ((4, 5), (8, 4), (11, 6), (5, 9), (9, 8), (12, 10), (7, 11), (3, 7), (10, 12), (6, 7), (8, 6), (11, 9)):
        if (x, y) in s and (x + 1, y + 1) in s:
            s[(x, y)] = hexc('#5c5a55')
            s[(x + 1, y + 1)] = 5
    c.paint(s, P['pumice'])


def prism(cx, top, base, w, tip=None, slant=0.0, lv=(5, 4, 2)):
    """A six-sided crystal standing up: a pointed top, light on the left face and dark on the right."""
    s = {}
    tip = tip if tip is not None else (w + 1) // 2
    for y in range(top, base + 1):
        k = y - top
        half = min(w / 2.0, (k + 1) * (w / 2.0) / max(1, tip)) if k < tip else w / 2.0
        off = int(round((base - y) * slant))
        x0, x1 = int(round(cx - half)), int(round(cx + half)) - 1
        for x in range(x0, x1 + 1):
            u = (x - x0) / max(1, x1 - x0) if x1 > x0 else 0.0
            v = lv[0] if u < 0.34 else (lv[1] if u < 0.67 else lv[2])
            if k < tip and u >= 0.34:
                v = max(1, v - 1) if u >= 0.67 else lv[0]
            s[(x + off, y)] = v
    return s


def m_lignite(c):
    rng = random.Random(61)
    s = box(1, 7, 10, 6, 3, lv=(4, 3, 2))
    for p in list(s):
        if p[1] in (9, 11) and p[0] < 11:
            s[p] = max(1, s[p] - 1)
        elif rng.random() < 0.18:
            s[p] = max(1, s[p] - 1)
    for p in ((3, 8), (7, 10), (5, 12), (9, 8)):
        if p in s:
            s[p] = 5
    c.paint(s, P['lignite'])


def m_bituminous_coal(c):
    rng, s = chunk('bituminous_coal', 63, rx=6.2, ry=5.2, n=6, k=6, jit=0.18, jitter=0.6, rot=0.4)
    for p in list(s):
        s[p] = max(1, s[p] - 1)
    # bright and dull bands
    for (x, y) in list(s):
        if y % 4 == 1 and (x + y) % 6 != 0 and (x - 1, y) in s and (x + 1, y) in s:
            s[(x, y)] = min(5, s[(x, y)] + 2)
    for p in ((5, 4), (6, 4)):
        if p in s:
            s[p] = 5
    c.paint(s, P['bituminous_coal'])


def m_anthracite(c):
    rng, s = chunk('anthracite', 67, rx=6.0, ry=5.4, n=6, k=5, jit=0.24, jitter=1.4, rot=1.0)
    for p in ((4, 5), (5, 4), (6, 4), (5, 5), (9, 7), (10, 7), (7, 10)):
        if p in s:
            s[p] = 5
    for p in ((6, 5), (10, 8)):
        if p in s:
            s[p] = hexc('#ffffff')
    c.paint(s, P['anthracite'])


def m_cinnabar(c):
    rng = random.Random(71)
    c.paint(facets(rng, blob(rng, 7.5, 10.5, 6.4, 3.8, 9, 0.18), 6, 0.6), P['rock'])
    for (cx, cy, rx, ry, sd) in ((5.5, 7.0, 4.0, 3.6, 2), (10.5, 8.0, 3.2, 3.0, 5), (8.0, 4.5, 2.6, 2.2, 9)):
        rr = random.Random(sd)
        c.paint(facets(rr, blob(rr, cx, cy, rx, ry, 6, 0.2, 0.4), 5, 1.0), P['cinnabar'])
    for p in ((4, 5), (9, 6), (7, 3)):
        c.px[p] = P['cinnabar'][5]


def m_gold(c):
    rng = random.Random(73)
    c.paint(facets(rng, blob(rng, 7.5, 8.5, 6.3, 5.2, 8, 0.2, 0.3), 7, 0.7), P['quartz'])
    # gold running through the quartz like a branching wire
    for (x, y, dx, dy, n) in ((3, 11, 1, -1, 9), (6, 8, 1, 0, 5), (7, 7, 0, -1, 4), (9, 10, 1, 1, 3), (5, 9, -1, -1, 3)):
        for i in range(n):
            for q, v in (((x, y), 4), ((x + 1, y), 3)):
                if q in c.px and c.px[q] != P['quartz'][0]:
                    c.px[q] = P['gold'][v]
            x += dx
            y += dy
    for p in ((5, 9), (8, 6), (10, 4), (7, 5)):
        if p in c.px and c.px[p] != P['quartz'][0]:
            c.px[p] = P['gold'][5]
    for p in ((4, 11), (9, 9), (11, 11)):
        if p in c.px and c.px[p] != P['quartz'][0]:
            c.px[p] = P['gold'][2]


def m_diamond(c):
    s = {}
    x, top, h = 7, 2, 6
    for j in range(h):
        for i in range(-j, j + 2):
            s[(x + i, top + j)] = 5 if i <= 0 else (4 if i <= (j + 1) // 2 else 3)
    for j in range(h):
        w = h - 1 - j
        for i in range(-w, w + 2):
            s[(x + i, top + h + j)] = 3 if i < -w // 2 else (2 if i <= 0 else 1)
    c.paint(s, P['diamond'])
    for p in ((6, 4), (5, 6), (6, 5)):
        c.px[p] = hexc('#ffffff')
    for i in range(-4, 6):
        if (x + i, top + h) in s:
            c.px[(x + i, top + h)] = P['diamond'][3 if i > 0 else 5]


def m_quartz(c):
    rng = random.Random(77)
    for args in ((3, 5, 13, 3, 2, -0.12), (12, 6, 13, 3, 2, 0.12), (10, 3, 13, 4, 2, 0.0), (6, 1, 13, 5, 3, 0.0)):
        c.paint(prism(args[0], args[1], args[2], args[3], args[4], args[5]), P['quartz'])
    c.paint(facets(rng, blob(rng, 7.5, 13.2, 6.6, 1.8, 10, 0.1), 5, 0.5), P['rock'])


def m_amethyst(c):
    rng = random.Random(79)
    c.paint(facets(rng, blob(rng, 7.5, 11.5, 6.6, 3.2, 10, 0.14), 6, 0.6), P['rock'])
    for args in ((2, 6, 11, 3, 2, 0.0), (13, 7, 11, 3, 2, 0.0), (10, 4, 11, 4, 2, 0.0), (5, 3, 11, 4, 2, 0.0), (8, 6, 12, 3, 2, 0.0)):
        c.paint(prism(args[0], args[1], args[2], args[3], args[4], args[5]), P['amethyst'])
    for p in ((4, 5), (9, 6), (7, 8)):
        if p in c.px:
            c.px[p] = hexc('#ffffff')


def m_basalt(c):
    # columns, six-sided, seen a little from above
    for (x, top, w) in ((1, 6, 5), (10, 5, 5), (5, 3, 6)):
        s = {}
        for i in range(w):
            for y in range(top + 2, 14):
                s[(x + i, y)] = 4 if i < w // 3 + 1 else (3 if i < w - 1 else 2)
        for i in range(w):
            s[(x + i, top + 1)] = 5
        for i in range(1, w - 1):
            s[(x + i, top)] = 5
            s[(x + i, top + 2)] = 5 if i < w // 2 else 4
        for i in range(w):
            if (x + i, 13) in s:
                s[(x + i, 13)] = max(1, s[(x + i, 13)] - 1)
        c.paint(s, P['basalt'])
    for p in ((6, 9), (2, 10), (12, 11), (8, 12)):
        c.px[p] = P['basalt'][1]


def m_obsidian(c):
    rng = random.Random(83)
    pts = [(2.0, 11.5), (4.0, 4.0), (8.5, 1.5), (13.5, 6.0), (12.0, 12.5), (6.0, 14.0)]
    m = tidy({(x, y) for y in range(1, 15) for x in range(1, 15) if inside(pts, x + 0.5, y + 0.5)})
    s = facets(rng, m, 4, 0.6)
    # shell-like fracture: curved bright ribs
    for (x, y) in list(s):
        d = math.hypot(x - 11.0, y - 12.0)
        if int(d) % 3 == 0 and d > 2:
            s[(x, y)] = min(5, s[(x, y)] + 1)
    for p in ((5, 5), (6, 4), (7, 3), (5, 6), (8, 3)):
        if p in s:
            s[p] = 5
    c.paint(s, P['obsidian'])
    c.px[(6, 5)] = hexc('#ffffff')


def t_prospectors_pick(c):
    wood = R('#2a1a0c', '#4e3418', '#6b4a24', '#886232', '#a67c44', '#c49a5c')
    steel = P['galena']
    c.paint(blade(1.2, 14.8, 10.5, 5.5, 2.3, lv=(4, 2)), wood)
    # the head across the handle's end: a point one way, a square face the other
    c.paint(blade(13.6, 9.6, 9.0, 5.0, 4.4, lv=(4, 2)), steel)
    c.paint(blade(11.0, 7.0, 3.6, -0.4, 4.2, lv=(5, 3), point=True), steel)
    for p in ((12, 9), (13, 10), (13, 9)):
        if p in c.px and c.px[p] != steel[0]:
            c.px[p] = steel[1]


TOOLS = ['prospectors_pick']

ORDER = ['hematite', 'magnetite', 'limonite', 'siderite', 'pyrite', 'chalcopyrite', 'malachite', 'galena',
         'sphalerite', 'cassiterite', 'wolframite', 'chromite', 'pentlandite', 'bauxite', 'pyrolusite',
         'gold', 'placer_gold', 'cinnabar', 'graphite', 'sulfur', 'peat', 'lignite', 'bituminous_coal', 'anthracite', 'halite', 'sylvite', 'gypsum', 'borax', 'nitre',
         'fluorite', 'limestone', 'dolomite', 'marble', 'basalt', 'obsidian', 'pumice', 'fireclay', 'kaolin', 'mica',
         'quartz', 'amethyst', 'beryl', 'garnet', 'jade', 'lazurite', 'diamond']

if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else 'out'
    os.makedirs(out, exist_ok=True)
    S, cols = 8, 10
    cellw, cellh = N * S + 24, N * S + 30
    rows = (len(ORDER) + cols - 1) // cols
    sheet = Image.new('RGB', (cols * cellw, rows * cellh * 2), (139, 139, 139))
    d = ImageDraw.Draw(sheet)
    d.rectangle((0, rows * cellh, sheet.width, sheet.height), fill=(40, 40, 44))
    for i, name in enumerate(ORDER):
        c = Canvas()
        globals()['m_' + name](c)
        im = c.image()
        im.save(os.path.join(out, name + '.png'))
        big = im.resize((N * S, N * S), Image.NEAREST)
        for half in (0, 1):
            x = (i % cols) * cellw + 12
            y = (i // cols) * cellh + 6 + half * rows * cellh
            sheet.paste(big, (x, y), big)
            d.text((x, y + N * S + 4), name, fill=(255, 255, 255))
    for name in TOOLS:
        c = Canvas()
        globals()['t_' + name](c)
        c.image().save(os.path.join(out, name + '.png'))
    sheet.save(os.path.join(out, '_sheet.png'))
    print(len(ORDER), 'textures')
