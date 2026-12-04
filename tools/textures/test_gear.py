"""Concord creative test gear: endless sources and sinks of liquid and gas, and a heater.

python tools/textures/test_gear.py <dir> writes liquid_source.png, liquid_sink.png, gas_source.png,
gas_sink.png and heat_source.png (one texture for all six faces), and _test_gear.png at 8x with each
one tiled 2 x 2 below it. All share one frame: an iron rim with a rivet in each corner round a sunk
well that shows what the block deals in. Sources have orange arrows out of each edge (an outlet on
every side, as on the pump), sinks green arrows in and a grate over the well. Copy the PNGs into
src/main/resources/assets/concord/textures/block.
"""
import os, random, sys
from PIL import Image

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cols):
    return [hexc(c) for c in cols]


# Shared with pump.py: iron, and the inlet and outlet colours.
IRON = R('#2c2c30', '#4a4a52', '#5a5a62', '#74747e', '#8a8a94')
IN, OUT = hexc('#8fd08f'), hexc('#f0a060')
IN_D, OUT_D = hexc('#4e8a4e'), hexc('#a85e2a')

WATER = R('#142a52', '#1e4180', '#2a5cad', '#3f7dd2', '#78b0ee', '#c4e2fc')
DEEP = R('#0a1830', '#123060', '#1c4688', '#2a5ca8')
SMOKE = R('#6a6c74', '#878991', '#a4a6ad', '#c3c5ca', '#e2e3e6')
FUME = R('#1e1f24', '#2c2e34', '#3e4148', '#52555e')
COIL = R('#1a0d0a', '#3a1610', '#7a200e', '#c2381a', '#f2702c', '#ffc46a', '#fff2c8')

# The well inside the rim: walls on rows and columns 3 and 12, contents 4 to 11.
LO, HI = 4, 11


def frame():
    """The iron rim: a lit top-left edge, a dark bottom-right one, a rivet in each corner, a sunk well."""
    px = [[IRON[2]] * N for _ in range(N)]
    for i in range(N):
        px[0][i] = px[i][0] = IRON[3]
        px[N - 1][i] = px[i][N - 1] = IRON[0]
    for i in range(1, N - 1):
        px[N - 2][i] = px[i][N - 2] = IRON[1]
    px[0][N - 1] = px[N - 1][0] = IRON[2]
    for x, y in ((1, 1), (13, 1), (1, 13), (13, 13)):
        px[y][x] = IRON[4]
        px[y][x + 1] = px[y + 1][x] = IRON[3]
        px[y + 1][x + 1] = IRON[0]
    # The well's walls: the top and left ones in shadow, the bottom and right ones lit.
    for i in range(LO - 1, HI + 2):
        px[LO - 1][i] = px[i][LO - 1] = IRON[0]
        px[HI + 1][i] = px[i][HI + 1] = IRON[3]
    px[LO - 1][HI + 1] = px[HI + 1][LO - 1] = IRON[1]
    return px


def turn(pts, quarter):
    """Points drawn for the top edge, turned by quarters clockwise about the middle."""
    out = []
    for x, y in pts:
        for _ in range(quarter):
            x, y = 15 - y, x
        out.append((x, y))
    return out


def arrows(px, outward):
    """A small triangle in the middle of each edge of the rim: pointing out of the block, or into it."""
    c, d = (OUT, OUT_D) if outward else (IN, IN_D)
    if outward:
        body = [(7, 0), (8, 0), (6, 1), (7, 1), (8, 1), (9, 1)]
        shade = [(5, 2), (6, 2), (7, 2), (8, 2), (9, 2), (10, 2)]
    else:
        body = [(5, 0), (6, 0), (7, 0), (8, 0), (9, 0), (10, 0), (6, 1), (7, 1), (8, 1), (9, 1)]
        shade = [(7, 2), (8, 2)]
    for q in range(4):
        for x, y in turn(body, q):
            px[y][x] = c
        for x, y in turn(shade, q):
            px[y][x] = c
        for x, y in turn([(5, 2), (10, 2)] if outward else [(5, 0), (10, 0)], q):
            px[y][x] = d


def well(px, f):
    for y in range(LO, HI + 1):
        for x in range(LO, HI + 1):
            px[y][x] = f(x, y)


def dist(x, y):
    return ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5


def liquid_source():
    """Water welling up: a bright spring in the middle with a ripple round it."""
    px = frame()
    rnd = random.Random(11)

    def f(x, y):
        d = dist(x, y)
        if d < 1.0:
            return WATER[5]
        if d < 1.8:
            return WATER[4]
        if 2.6 < d < 3.4:
            return WATER[4] if x + y < 15 else WATER[3]
        c = WATER[2] if rnd.random() < 0.8 else WATER[1]
        return WATER[3] if d < 2.6 else c
    well(px, f)
    arrows(px, True)
    return px


def grate(px):
    """Iron bars across the well, the water or gas showing between them."""
    for x in (LO, 6, 9, HI):
        for y in range(LO, HI + 1):
            px[y][x] = IRON[1]
        px[LO][x] = IRON[3]
        px[HI][x] = IRON[0]
    for y in (LO, HI):
        for x in range(LO, HI + 1):
            if x in (LO, 6, 9, HI):
                continue
            px[y][x] = IRON[1] if y == LO else IRON[0]


def liquid_sink():
    """Dark water going down a drain: deepest in the middle, under a grate."""
    px = frame()

    def f(x, y):
        d = dist(x, y)
        if d < 1.6:
            return DEEP[0]
        if d < 2.6:
            return DEEP[1]
        return DEEP[2] if (x + y) % 5 else DEEP[3]
    well(px, f)
    grate(px)
    arrows(px, False)
    return px


def gas_source():
    """Smoke billowing out: soft puffs, lit from the top left."""
    px = frame()
    puffs = ((6.0, 6.2, 2.2), (9.6, 7.4, 2.0), (6.8, 9.8, 1.9), (9.8, 10.4, 1.3))

    def f(x, y):
        best = None
        for cx, cy, r in puffs:
            d = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5
            if d <= r:
                lit = (cx - x) + (cy - y)
                c = SMOKE[4] if lit > 0.8 else SMOKE[3] if lit > -0.8 else SMOKE[2]
                if best is None or SMOKE.index(c) > SMOKE.index(best):
                    best = c
        return best or SMOKE[1]
    well(px, f)
    arrows(px, True)
    return px


def gas_sink():
    """Dark fumes drawn down under the same grate."""
    px = frame()

    def f(x, y):
        d = dist(x, y)
        if d < 1.6:
            return FUME[0]
        if d < 2.6:
            return FUME[1]
        return FUME[2] if (x - y) % 5 else FUME[3]
    well(px, f)
    grate(px)
    arrows(px, False)
    return px


def heat_source():
    """A glowing element wound back and forth across a dark well."""
    px = frame()
    well(px, lambda x, y: COIL[0])
    path = [(x, 5) for x in range(LO, 11)] + [(10, 6)] + [(x, 7) for x in range(10, 4, -1)] + [(5, 8)] +            [(x, 9) for x in range(5, 11)] + [(10, 10)] + [(x, 11) for x in range(10, LO - 1, -1)]
    on = set(path)
    # A dull red glow round the element first.
    for x, y in path:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            p = (x + dx, y + dy)
            if LO <= p[0] <= HI and LO <= p[1] <= HI and p not in on:
                px[p[1]][p[0]] = COIL[2] if dy == -1 or dx == -1 else COIL[1]
    # Hottest in the middle of the run, cooler towards the leads.
    n = len(path)
    for i, (x, y) in enumerate(path):
        t = min(i, n - 1 - i)
        px[y][x] = COIL[6] if t >= 10 else COIL[5] if t >= 4 else COIL[4] if t >= 1 else COIL[3]
    # Both leads go into the left wall.
    px[5][LO - 1] = px[11][LO - 1] = IRON[4]
    return px


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    tex = {'liquid_source': liquid_source(), 'liquid_sink': liquid_sink(), 'gas_source': gas_source(),
           'gas_sink': gas_sink(), 'heat_source': heat_source()}
    tex = {k: image(v) for k, v in tex.items()}
    for name, im in tex.items():
        im.save(os.path.join(out, name + '.png'))
    k, g = 8, 8
    w = N * k
    sheet = Image.new('RGBA', (len(tex) * (w + g) + g, w + g + w // 2 * 2 + g * 2), (40, 40, 44, 255))
    for i, im in enumerate(tex.values()):
        x0 = g + i * (w + g)
        sheet.paste(im.resize((w, w), Image.NEAREST), (x0, g))
        # Below: the same block 2 x 2 at half the scale, to see how neighbours meet.
        small = im.resize((w // 2, w // 2), Image.NEAREST)
        for tx in range(2):
            for ty in range(2):
                sheet.paste(small, (x0 + tx * w // 2, 2 * g + w + ty * w // 2))
    sheet.save(os.path.join(out, '_test_gear.png'))
