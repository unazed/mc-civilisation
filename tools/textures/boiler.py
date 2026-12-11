"""Concord steam boiler textures: riveted wrought-iron shell plate and the fittings set into it.

python tools/textures/boiler.py <dir> writes, for textures/block: boiler_shell.png (the plain plate, all
faces), boiler_front.png (the controller's face: a pressure gauge up top on its pipe and cock, a gauge glass
beside it), boiler_feed.png (a pipe flange with a brass check valve), steam_valve.png
(a flange under a red handwheel) and safety_valve.png (a lever safety valve: brass seat, lever, weight);
for textures/item: fusible_plug.png (a brass threaded plug with a tin core). Also _boiler.png at 8x: each
face, then the shell tiled 3 x 3, a mock boiler wall and cubes. Copy the PNGs into
src/main/resources/assets/concord/textures/{block,item}.
"""
import math
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from blocks import iso  # noqa: E402

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cols):
    return [hexc(c) for c in cols]


# Cast iron and brass, shared with pump.py (brass's top step from blocks.py).
IRON = R('#2c2c30', '#4a4a52', '#5a5a62', '#74747e', '#8a8a94')
BRASS = R('#4a3410', '#7a5a1e', '#a8822e', '#cfa84a', '#ead27a')
# Wrought plate: the iron ramp shifted towards blue and a step darker, so the fittings stand off it.
PLATE = R('#22252c', '#30343d', '#3d424d', '#4a505c', '#5e6574', '#7f8898')
FACE = R('#b8ae94', '#ddd5bc', '#f0ead6', '#fffcf2')  # the gauge's dial, as on the soil probe
NEEDLE = hexc('#141418')
MARK = hexc('#b8321e')  # the gauge's red line
WATER = R('#1e4180', '#2a5cad', '#3f7dd2')
GLASS = R('#6a7a88', '#9fb2c0', '#d4e2ea')  # the empty glass over the water
RED = R('#3e100a', '#701c12', '#a02c1c', '#cc4a30')  # the handwheel's paint
TIN = R('#6c6e72', '#94969a', '#b8babe', '#d8dadc')

# Rivet heads sit on rows and columns 2 and 13, at these places along them.
RIVETS = (2, 6, 9, 13)


def grid(c=None):
    return [[c] * N for _ in range(N)]


def put(px, x, y, c):
    if 0 <= x < N and 0 <= y < N:
        px[y][x] = c


def lit(x, y, cx, cy):
    """How much a point on a round thing faces the top left: 1 lit, -1 in shadow."""
    dx, dy = x - cx, y - cy
    d = math.hypot(dx, dy)
    return 0.0 if d == 0 else -(dx + dy) / (d * math.sqrt(2))


def ring(px, cx, cy, r0, r1, ramp, raised=True):
    """A ring (or disc, r0 0) shaded by its angle to the light: lit top left if raised, else bottom right."""
    top = len(ramp) - 1
    for y in range(N):
        for x in range(N):
            d = math.hypot(x - cx, y - cy)
            if r0 <= d <= r1:
                v = lit(x, y, cx, cy) * (1 if raised else -1)
                i = 0 if v < -0.7 else 1 if v < -0.1 else 2 if v < 0.5 else 3
                px[y][x] = ramp[min(top, i + (top - 3 if top > 3 else 0))]


def disc(px, cx, cy, r, c, r0=0.0):
    for y in range(N):
        for x in range(N):
            if r0 <= math.hypot(x - cx, y - cy) <= r:
                px[y][x] = c


def rivet(px, x, y):
    """A domed rivet head: a lit pixel with its shadow under it to the right."""
    put(px, x, y, PLATE[5])
    put(px, x + 1, y, PLATE[3])
    put(px, x, y + 1, PLATE[3])
    put(px, x + 1, y + 1, PLATE[1])


def shell():
    """The plain plate. Its edges are lap seams (lit lip top and left, shadow bottom and right), so a wall of
    them reads as plates lapped and riveted along each joint. The mottling is a fixed pattern so it tiles."""
    px = grid(PLATE[2])
    # Wrought iron is rolled: faint streaks along the plate, light and dark.
    streaks = [(4, 4, 3, 3), (10, 5, 2, 1), (3, 8, 2, 1), (8, 10, 3, 3), (5, 11, 2, 1), (11, 8, 2, 3),
               (7, 6, 1, 1), (12, 11, 1, 3)]
    for x, y, n, c in streaks:
        for i in range(n):
            put(px, x + i, y, PLATE[c])
    for i in range(N):
        px[0][i] = px[i][0] = PLATE[4]
        px[N - 1][i] = px[i][N - 1] = PLATE[0]
    for i in range(1, N - 1):
        px[N - 2][i] = px[i][N - 2] = PLATE[1]
    px[0][N - 1] = px[N - 1][0] = PLATE[2]
    for p in RIVETS:
        for q in (2, 13):
            rivet(px, p, q)
            rivet(px, q, p)
    return px


def bolts(px, cx, cy, r):
    """Four bolt heads round a flange, on the diagonals."""
    for sx, sy in ((-1, -1), (1, -1), (-1, 1), (1, 1)):
        x, y = round(cx + sx * r * 0.707 - 0.01), round(cy + sy * r * 0.707 - 0.01)
        put(px, x, y, IRON[4])
        put(px, x + 1, y + 1, IRON[0])


def flange(px, r=5.2):
    """A cast iron pipe flange in the middle, a shadow under it on the plate."""
    for y in range(N):
        for x in range(N):
            if r < math.hypot(x - 7.5 + 0.8, y - 7.5 + 0.8) and math.hypot(x - 7.5 - 0.8, y - 7.5 - 0.8) <= r + 0.4:
                px[y][x] = PLATE[0]
    ring(px, 7.5, 7.5, 0, r, IRON[1:])
    ring(px, 7.5, 7.5, 0, r - 1.1, [IRON[1], IRON[2], IRON[2], IRON[3]])
    bolts(px, 7.5, 7.5, r - 0.6)


def front():
    """The boiler's face: the pressure gauge top left on its pipe, the gauge glass on the right."""
    px = shell()
    cx, cy = 5.5, 5.5
    # The gauge's shadow, then its brass bezel and white dial.
    disc(px, cx + 0.8, cy + 0.8, 4.1, PLATE[0])
    ring(px, cx, cy, 3.0, 4.1, BRASS)
    disc(px, cx, cy, 3.0, FACE[2])
    for y in range(N):
        for x in range(N):
            if math.hypot(x - cx, y - cy) <= 3.0 and (x - cx) + (y - cy) >= 2.0:
                px[y][x] = FACE[1]
    # Three ticks round the scale, the red line where it ends, the needle from the pivot up and right.
    for x, y in ((3, 6), (3, 4), (5, 3)):
        put(px, x, y, FACE[0])
    put(px, 8, 4, MARK)
    for x, y in ((5, 6), (6, 5), (7, 4)):
        put(px, x, y, NEEDLE)
    put(px, 4, 3, FACE[3])
    # The gauge glass: brass cocks at each end, a two pixel tube between them, water in its lower half.
    gx = 11
    for y in range(4, 13):
        c0, c1 = (GLASS[1], GLASS[0]) if y < 8 else (WATER[2], WATER[0])
        put(px, gx, y, c0)
        put(px, gx + 1, y, c1)
        put(px, gx + 2, y, PLATE[0])
    put(px, gx, 4, GLASS[2])
    put(px, gx, 8, hexc('#78b0ee'))  # the water's surface catches the light
    put(px, gx + 1, 8, WATER[1])
    for y, (a, b) in ((2, (BRASS[3], BRASS[2])), (3, (BRASS[2], BRASS[1])), (13, (BRASS[3], BRASS[2])), (14, (BRASS[1], BRASS[0]))):
        put(px, gx - 1, y, a if y in (2, 13) else BRASS[1])
        put(px, gx, y, a)
        put(px, gx + 1, y, b)
        put(px, gx + 2, y, BRASS[0])
    put(px, gx - 1, 3, BRASS[1])
    put(px, gx + 2, 3, BRASS[0])
    # The pipe the gauge stands on, down into the plate, with the gauge cock's iron handle across it.
    for y in range(10, 14):
        put(px, 5, y, BRASS[3])
        put(px, 6, y, BRASS[1])
        put(px, 7, y, PLATE[0])
    for x in range(3, 9):
        put(px, x, 11, IRON[4] if x == 3 else IRON[3])
        put(px, x, 12, PLATE[0] if x in (3, 4, 7, 8) else px[12][x])
    put(px, 9, 11, PLATE[0])
    put(px, 5, 14, PLATE[0])
    put(px, 6, 14, PLATE[0])
    return px


def feed():
    """A pipe flange with a brass check valve in it: the valve's body, and its cap's hex nut in the middle."""
    px = shell()
    flange(px)
    ring(px, 7.5, 7.5, 0, 3.3, BRASS)
    ring(px, 7.5, 7.5, 2.2, 3.3, BRASS[1:])
    # The cap: a hex nut, flats top and bottom.
    nut = ["..##..", ".####.", "######", "######", ".####.", "..##.."]
    for j, row in enumerate(nut):
        for i, ch in enumerate(row):
            if ch == '#':
                x, y = 5 + i, 5 + j
                c = BRASS[3] if i + j < 5 else BRASS[2] if i + j < 7 else BRASS[1]
                put(px, x, y, c)
    put(px, 7, 7, BRASS[4])
    put(px, 8, 8, BRASS[0])
    put(px, 7, 8, BRASS[1])
    put(px, 8, 7, BRASS[1])
    return px


def blowdown():
    """A blowdown cock: the flange with a brass plug cock in it, an iron lever across it to the right."""
    px = shell()
    flange(px)
    ring(px, 7.5, 7.5, 0, 2.6, BRASS)
    for x in range(6, 14):
        put(px, x, 7, IRON[3] if x < 13 else IRON[4])
        put(px, x, 8, IRON[1])
    put(px, 7, 7, BRASS[4])
    put(px, 7, 8, BRASS[2])
    put(px, 13, 6, IRON[3])
    put(px, 13, 9, IRON[1])
    return px


def valve():
    """A stop valve: the flange under a handwheel, a red rim on four iron spokes round an iron hub."""
    px = shell()
    flange(px)
    # The wheel's shadow falls on the flange below and right.
    for y in range(N):
        for x in range(N):
            if 3.8 <= math.hypot(x - 8.3, y - 8.3) <= 5.0 and math.hypot(x - 7.5, y - 7.5) > 4.9:
                px[y][x] = IRON[0]
    ring(px, 7.5, 7.5, 3.6, 4.9, RED)
    for i in range(3, 13):
        if math.hypot(i - 7.5, 0) < 3.7:
            put(px, i, 7, IRON[3])
            put(px, i, 8, IRON[1])
            put(px, 7, i, IRON[3])
            put(px, 8, i, IRON[1])
    ring(px, 7.5, 7.5, 0, 1.6, IRON[1:])
    put(px, 7, 7, IRON[4])
    put(px, 8, 8, IRON[0])
    return px


def safety():
    """A lever safety valve, side on: a brass valve on its seat, the lever from a pivot on the left across the
    valve's spindle to a weight hanging at the right."""
    px = shell()
    art = [
        "................",
        "................",
        "................",
        "................",
        "................",
        "..pP............",
        "..pLLLLLLLLLLLL.",
        "..pPddddddddddds",
        "..pPs..ks..hhs..",
        "..pPs.bkBs.lWWs.",
        "..pPsbBBBBlWWwxs",
        "..pPsbBBBBWwwxXs",
        "..pPeEEEEEEsxXss",
        "..oooeeeeeeesss.",
        "...sssssssssss..",
        "................",
    ]
    ink = {
        'p': IRON[3], 'P': IRON[1], 'o': IRON[0], 's': PLATE[0], 'L': IRON[4], 'd': IRON[1], 'h': IRON[2],
        'k': IRON[4], 'b': BRASS[4], 'B': BRASS[3], 'e': BRASS[1], 'E': BRASS[2],
        'l': IRON[4], 'W': IRON[3], 'w': IRON[2], 'x': IRON[1], 'X': IRON[0],
    }
    for y, row in enumerate(art):
        for x, ch in enumerate(row):
            if ch in ink:
                put(px, x, y, ink[ch])
    return px


def plug():
    """The fusible plug's icon: a brass plug standing up, its hex head's top showing the tin core, threads under."""
    art = [
        "................",
        "................",
        ".....oooooo.....",
        "...oolhhhhhoo...",
        "..olhhttttchho..",
        "..olhtTTtttcco..",
        "..ohhctttttcco..",
        "..oohhcccccdoo..",
        "..oaabbbcccddo..",
        "..oaabbbcccddo..",
        "...ooaabbcdoo...",
        "....olhhhcdo....",
        ".....ocbcdo.....",
        "....olhhhcdo....",
        ".....ocbcdo.....",
        ".....oooooo.....",
    ]
    ink = {'o': BRASS[0], 'l': BRASS[4], 'h': BRASS[3], 'a': BRASS[4], 'b': BRASS[3], 'c': BRASS[2], 'd': BRASS[1],
           't': TIN[1], 'T': TIN[3]}
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y, row in enumerate(art):
        assert len(row) == N, (y, row)
        for x, ch in enumerate(row):
            if ch in ink:
                im.putpixel((x, y), ink[ch] + (255,))
    return im


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


def wall(layout, tex):
    """A flat mock of a boiler's face, one texture name a block."""
    im = Image.new('RGBA', (len(layout[0]) * N, len(layout) * N))
    for j, row in enumerate(layout):
        for i, name in enumerate(row):
            im.paste(tex[name], (i * N, j * N))
    return im


def preview(tex, item, path, k=8):
    pad = 12
    faces = list(tex.values()) + [item]
    row1 = len(faces) * (N * k + pad) + pad
    tiled = wall([['boiler_shell'] * 3] * 3, tex).resize((3 * N * 4, 3 * N * 4), Image.NEAREST)
    mock = wall([['boiler_shell', 'steam_valve', 'safety_valve', 'boiler_shell'],
                 ['boiler_shell', 'boiler_shell', 'boiler_shell', 'boiler_feed'],
                 ['boiler_shell', 'boiler_front', 'boiler_shell', 'boiler_shell']], tex)
    mock = mock.resize((mock.width * 4, mock.height * 4), Image.NEAREST)
    cubes = [iso(tex['boiler_shell'], tex['boiler_front'], tex['boiler_shell'], 6)]
    cubes += [iso(tex[n], tex[n], tex[n], 6) for n in ('boiler_feed', 'steam_valve', 'safety_valve')]
    row2 = tiled.width + mock.width + sum(c.width for c in cubes) + pad * (3 + len(cubes))
    H = pad * 3 + N * k + max(tiled.height, mock.height, max(c.height for c in cubes))
    sheet = Image.new('RGBA', (max(row1, row2), H), (46, 46, 52, 255))
    for i, f in enumerate(faces):
        sheet.alpha_composite(f.resize((N * k, N * k), Image.NEAREST), (pad + i * (N * k + pad), pad))
    y = pad * 2 + N * k
    x = pad
    for im in [tiled, mock] + cubes:
        sheet.alpha_composite(im, (x, y))
        x += im.width + pad
    sheet.save(path)


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    tex = {'boiler_shell': image(shell()), 'boiler_front': image(front()), 'boiler_feed': image(feed()),
           'steam_valve': image(valve()), 'safety_valve': image(safety()), 'blowdown_valve': image(blowdown())}
    item = plug()
    for name, im in tex.items():
        im.save(os.path.join(out, name + '.png'))
    item.save(os.path.join(out, 'fusible_plug.png'))
    preview(tex, item, os.path.join(out, '_boiler.png'))
