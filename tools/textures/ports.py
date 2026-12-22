"""The flue port, the pipe port and the intake: one family of iron fittings set in vanilla's materials.

python tools/textures/ports.py <dir>   writes
  flue_port.png, pipe_port.png, intake.png      (textures/block)
  models/block/flue_port.json, pipe_port.json, intake.json
  _ports.png                                    (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place. The item models and blockstates
are as they were (the item is the block model), so the script writes neither.

All three are a `cube_all`: a pipe or flue may meet any face, so every face is the same.
  - The flue port is a brick a flue passes through: kiln.py's brick (vanilla's bond, so it sits in a wall of
    vanilla's bricks as the kiln vent does) with a cast iron thimble on it, a square collar round a 6 px bore
    (the medium flue's size), a little soot round the collar.
  - The pipe port is the same collar a size smaller (a 4 px bore, the medium pipe's) in stone bricks, drawn
    by rule to vanilla's stone bricks: its two courses, joints, lit and shaded edges and its seven tones.
  - The intake is a strainer: the collar's ring grown to the block's edge, a grille of iron bars (vanilla's
    iron bars' tones) across it, clear between them, so the water it stands in shows through, and a green
    arrowhead on each side of the ring pointing in (green is an inlet, as on the pump).
What they share: the ring (`ring`: 2 px, its outer line lit along the top and left and dark along the
bottom and right, a bolt in each corner with its shadow under it), the bore (`bore`: deepest under its top
and left edges, a lit lip at the bottom and right) and the iron (`IRON`, the tones of vanilla's hopper and
cauldron, so the fittings sit beside them and beside a flue, which wears the anvil's).

Vanilla's textures are read from the resources jar in build/moddev/artifacts for the sheet only.
"""
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  N, the ramps
import forestry  # noqa: E402  the tracer, the vanilla texture reader, the json writer
import kiln  # noqa: E402  the brick laid in vanilla's bond
from blocks import N, R, hexc  # noqa: E402

# Vanilla's dark iron (the hopper's and cauldron's seven tones, measured), dark to light.
IRON = R('#2d2d32', '#343438', '#3f3e42', '#494848', '#4f4f4f', '#595858', '#676161')
GLINT = hexc('#8a8686')  # a bolt head's lit top, a step over the hopper's lightest
# Vanilla's stone bricks' seven tones (measured), dark to light.
STONE = R('#5a595a', '#636363', '#6a6d6a', '#787678', '#7f7f7f', '#8b898b', '#9c999c')
# Vanilla's iron bars' tones (measured): shade, the green-grey shade, mid, light, glint.
BARS = R('#686868', '#72796e', '#9c9c9c', '#abacab', '#c5c5c5')
SOOTY = R('#0c0807', '#1a110e', '#2e1d17')  # a flue's bore, kiln.py's hole
WET = R('#08090c', '#101014', '#1c1e26')  # a pipe's bore, pump.py's, a little blue
IN, IN_D = hexc('#8fd08f'), hexc('#4e8a4e')  # the inlet's green, pump.py's
CLEAR = None  # a texel the water shows through

FLUE_PLATE = (3, 12)  # the flue port's collar, first and last column (and row)
PIPE_PLATE = (4, 11)  # the pipe port's
WIDTH = 2  # the ring's width, on all three


def mix(a, b, t):
    return tuple(int(p + (q - p) * t) for p, q in zip(a, b))


def scale(c, k):
    return tuple(max(0, min(255, int(v * k))) for v in c)


# ---- what the three share ----

def ring(px, a, b, seed):
    """A square iron ring 2 px wide from a to b: the outer line lit along the top and left, dark along
    the bottom and right; the inner line plain; a bolt in each corner, its shadow under it."""
    rnd = random.Random(seed)
    for y in range(a, b + 1):
        for x in range(a, b + 1):
            i, j = min(x - a, b - x), min(y - a, b - y)
            d = min(i, j)
            if d >= WIDTH:
                continue
            if d == 0:
                if y == a or x == a:
                    c = IRON[5] if rnd.random() < 0.75 else IRON[4]
                else:
                    c = IRON[0] if rnd.random() < 0.75 else IRON[1]
                if (x, y) in ((b, a), (a, b)):
                    c = IRON[3]  # where the lit line meets the dark one
                if (x, y) == (a, a):
                    c = IRON[6]
            else:
                c = IRON[3] if rnd.random() < 0.7 else IRON[4]
                if y == b - 1 or x == b - 1:
                    c = IRON[2] if rnd.random() < 0.7 else IRON[3]
            px[y][x] = c
    for x, y in ((a + 1, a + 1), (b - 1, a + 1), (a + 1, b - 1), (b - 1, b - 1)):
        px[y][x] = GLINT
        if y + 1 <= b - 1:
            px[y + 1][x] = IRON[0]


def bore(px, a, b, dark):
    """The opening inside a ring from a to b: deepest under its top and left edges, a lip of the
    sleeve catching the light along the bottom and right."""
    lo, hi = a + WIDTH, b - WIDTH
    for y in range(lo, hi + 1):
        for x in range(lo, hi + 1):
            if (y == hi and x > lo) or (x == hi and y > lo):
                c = mix(dark[2], IRON[2], 0.6)
            elif y == lo or x == lo:
                c = dark[0]
            else:
                c = dark[1]
            px[y][x] = c


def cast_shadow(px, a, b, k=0.72):
    """The ring's shadow on the wall under it and to its right."""
    for i in range(a + 1, b + 2):
        if b + 1 < N and i < N:
            px[b + 1][i] = scale(px[b + 1][i], k)
            px[i][b + 1] = scale(px[i][b + 1], k)


# ---- the masonry ----

def stone_bricks(seed):
    """Vanilla's stone bricks, by rule: two courses of 7 rows over a dark mortar row (7 and 15), the
    upper brick's joint in column 15, the lower's in column 7; each brick lit along its top and left,
    its foot a row of shade, its right edge a tone down; the face mottled in the middle tones, a
    little darker toward the foot."""
    rnd = random.Random(seed)
    px = [[None] * N for _ in range(N)]
    for y in range(N):
        course, j = y // 8, y % 8
        joint = 15 if course == 0 else 7
        for x in range(N):
            if j == 7:
                c = STONE[1] if rnd.random() < 0.55 else STONE[0]
            elif x == joint:
                c = STONE[0]
            elif j == 0:
                c = STONE[6] if rnd.random() < 0.85 else STONE[5]
            elif j == 6:
                c = STONE[2]
            elif x == (joint + 1) % N:
                c = STONE[6] if j < 5 else STONE[5]
            elif x == joint - 1:
                c = STONE[max(2, 5 - j + (1 if rnd.random() < 0.3 else 0))] if j < 4 else STONE[3 if rnd.random() < 0.6 else 2]
            else:
                r = rnd.random()
                t = 5 if r < 0.3 else 4 if r < 0.72 else 3
                if j >= 4 and rnd.random() < 0.45:
                    t -= 1
                if j == 5 and rnd.random() < 0.4:
                    t -= 1
                c = STONE[max(2, t)]
            px[y][x] = c
    return px


# ---- the three ----

def flue_port():
    a, b = FLUE_PLATE
    mid = (a + b + 1) / 2

    def soot(x, y):
        d = max(abs(x + 0.5 - mid), abs(y + 0.5 - mid)) - (b - a + 1) / 2
        return max(0.0, 0.32 - d * 0.14)
    px = kiln.lay(kiln.bond_names(), 71, soot=soot)
    cast_shadow(px, a, b)
    ring(px, a, b, 72)
    bore(px, a, b, SOOTY)
    return px


def pipe_port():
    a, b = PIPE_PLATE
    px = stone_bricks(81)
    cast_shadow(px, a, b)
    ring(px, a, b, 82)
    bore(px, a, b, WET)
    return px


BAR_AT = (3, 7, 11)  # where each upright bar's lit line is; its shaded line is the next one
CROSS_AT = 7  # the cross bar's lit row, behind the uprights


def intake():
    """The ring at the block's edge, three upright bars across it with a cross bar behind them, clear
    between; a green arrowhead on each side of the ring, pointing in."""
    px = [[CLEAR] * N for _ in range(N)]
    ring(px, 0, N - 1, 91)
    lo, hi = WIDTH, N - 1 - WIDTH
    for y in range(lo, hi + 1):
        for x in range(lo, hi + 1):
            up = next((k for k in BAR_AT if x in (k, k + 1)), None)
            if up is not None:
                c = (BARS[4] if y == CROSS_AT else BARS[3]) if x == up else BARS[0]
            elif y == CROSS_AT:
                c = BARS[2]
            elif y == CROSS_AT + 1:
                c = BARS[1]
            else:
                continue
            if y == lo:
                c = scale(c, 0.75)  # under the ring's edge
            px[y][x] = c
    # an arrowhead in the middle of each side: 4 wide on the outer line, 2 on the inner
    tri = [(6, 0), (7, 0), (8, 0), (9, 0), (7, 1), (8, 1)]
    for q in range(4):
        for x, y in tri:
            c = IN_D if (x, y) in ((6, 0), (9, 0)) else IN
            for _ in range(q):
                x, y = N - 1 - y, x
            px[y][x] = c
    return px


def image(px):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y in range(N):
        for x in range(N):
            if px[y][x] is not None:
                im.putpixel((x, y), tuple(px[y][x]) + (255,))
    return im


# ---- models ----

def models():
    out = {}
    for name in ('flue_port', 'pipe_port'):
        out[f'models/block/{name}.json'] = {'parent': 'minecraft:block/cube_all',
                                            'textures': {'all': f'concord:block/{name}'}}
    out['models/block/intake.json'] = {'parent': 'minecraft:block/cube_all', 'render_type': 'minecraft:cutout',
                                       'textures': {'all': 'concord:block/intake'}}
    return out


# ---- checks ----

def green(c):
    return c[1] > c[0] + 24 and c[1] > c[2] + 24


def orange(c):
    return c[0] > 180 and c[0] > c[1] + 40 and c[1] > c[2] + 40


def check(made):
    for name in ('flue_port', 'pipe_port'):
        im = made[name]
        assert all(p[3] == 255 for p in im.getdata()), f'{name} has a hole'
        assert not any(green(p) or orange(p) for p in im.getdata()), f'{name} wears an inlet or outlet colour'
        for q in range(1, 4):  # a pipe may come from any side: the fitting looks the same turned
            t = im.rotate(90 * q)
            for a, b in ((FLUE_PLATE if name == 'flue_port' else PIPE_PLATE),):
                for y in range(a + WIDTH, b - WIDTH + 1):
                    for x in range(a + WIDTH, b - WIDTH + 1):
                        assert sum(t.getpixel((x, y))[:3]) < 200, f'{name}: the bore moved'
    # the masonry's joints are where vanilla's are, so the block sits in a wall
    pp = made['pipe_port']
    for x in range(N):
        assert sum(pp.getpixel((x, 15))[:3]) <= sum(STONE[1]), 'the pipe port lost its mortar row'
    it = made['intake']
    clear = sum(1 for p in it.getdata() if p[3] == 0)
    assert 30 <= clear <= 90, f'the intake has {clear} clear texels'
    assert not any(orange(p) for p in it.getdata() if p[3]), 'the intake wears the outlet colour'
    greens = sum(1 for p in it.getdata() if p[3] and green(p))
    assert greens == 24, f'the intake has {greens} green texels, not four arrowheads'
    t = it.transpose(Image.FLIP_LEFT_RIGHT)
    assert [p[3] for p in t.getdata()] == [p[3] for p in it.getdata()], 'the grille is off centre'
    for i in range(N):
        for x, y in ((i, 0), (i, 15), (0, i), (15, i)):
            assert it.getpixel((x, y))[3] == 255, 'the intake is open at its edge'
    for ramp in (IRON, STONE):
        assert all(sum(a) < sum(b) for a, b in zip(ramp, ramp[1:])), 'a ramp does not run dark to light'


# ---- the preview ----

BG = (46, 46, 52, 255)


def label(im, text, at):
    ImageDraw.Draw(im).text(at, text, fill=(230, 230, 230))


def chequer(size, k):
    im = Image.new('RGBA', (size, size))
    d = ImageDraw.Draw(im)
    for y in range(0, size, k):
        for x in range(0, size, k):
            d.rectangle([x, y, x + k - 1, y + k - 1], fill=(92, 92, 100, 255) if (x // k + y // k) % 2 else (70, 70, 78, 255))
    return im


def flat(img, k=8):
    base = chequer(N * k, k * 2)
    base.alpha_composite(img.convert('RGBA').resize((N * k, N * k), Image.NEAREST))
    return base


def box(lo, hi, ref):
    faces = {f: {'uv': [0, 0, 16, 16], 'texture': '#t'} for f in ('north', 'south', 'east', 'west', 'up', 'down')}
    return {'textures': {'t': ref}, 'elements': [{'from': lo, 'to': hi, 'faces': faces}]}


def furnace():
    m = forestry.cube_model('minecraft:block/furnace_side', 'minecraft:block/furnace_top')
    m['textures']['front'] = 'minecraft:block/furnace_front'
    m['elements'][0]['faces']['north']['texture'] = '#front'
    return m


def hopper():
    return forestry.cube_model('minecraft:block/hopper_outside', 'minecraft:block/hopper_top')


def slot(img, k, ground):
    """An item in an inventory slot at k px a pixel."""
    s = Image.new('RGBA', (18 * k, 18 * k), ground)
    s.alpha_composite(img, ((18 * k - img.width) // 2, (18 * k - img.height) // 2))
    return s


def preview(path, made):
    repo = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'block')
    shown = dict(made)
    for name in ('kiln_vent_front', 'tuyere_front', 'pump_inlet', 'pipe_wrought_iron'):
        p = os.path.join(repo, name + '.png')
        if os.path.exists(p):
            shown[name] = Image.open(p).convert('RGBA').crop((0, 0, N, N))
    tex = forestry.textures(shown)
    cube = forestry.cube_model
    one = lambda ref: cube(ref, ref)  # noqa: E731
    new = {n: one(f'concord:block/{n}') for n in ('flue_port', 'pipe_port', 'intake')}
    old = {'flue_port': one('minecraft:block/bricks'), 'pipe_port': one('minecraft:block/smooth_stone'),
           'intake': one('minecraft:block/iron_bars')}
    bricks, sbricks, water = one('minecraft:block/bricks'), one('minecraft:block/stone_bricks'), None
    gravel = one('minecraft:block/gravel')

    def tr(scene, **kw):
        return forestry.trace([(m, tex, o, None) for m, o in scene], **kw)

    # 1: every face before and after, and the neighbours they should sit with
    pairs = [flat(tex('minecraft:block/bricks')), flat(made['flue_port']),
             flat(tex('minecraft:block/smooth_stone')), flat(made['pipe_port']),
             flat(tex('minecraft:block/iron_bars')), flat(made['intake'])]
    kin = [flat(shown[n]) for n in ('kiln_vent_front', 'tuyere_front', 'pump_inlet') if n in shown]
    kin += [flat(tex('minecraft:block/' + n)) for n in ('stone_bricks', 'hopper_outside', 'hopper_top', 'furnace_front')]
    # 2: each block alone, before and after
    alone = []
    for n in ('flue_port', 'pipe_port', 'intake'):
        alone += [tr([(old[n], (0, 0, 0))], k=6), tr([(new[n], (0, 0, 0))], k=6)]

    # 3: in a wall of what it is meant for, a furnace beside it, bare and with a stand-in flue or pipe
    def wall(block, port, stub, stub_ref, before=None):
        scene = [(block, (x * 16, y * 16, 0)) for x in range(4) for y in range(3) if (x, y) not in ((1, 1), (3, 0))]
        scene.append((before or port, (16, 16, 0)))
        scene.append((furnace(), (48, 0, 0)))
        if stub and not before:
            lo, hi = stub
            scene.append((box([lo, lo, -16], [hi, hi, 0], stub_ref), (16, 16, 0)))
        return tr(scene, view=(0.55, 0.5, -1), k=4)
    walls = [wall(bricks, new['flue_port'], None, None, before=old['flue_port']),
             wall(bricks, new['flue_port'], None, None),
             wall(bricks, new['flue_port'], (5, 11), 'minecraft:block/anvil'),
             wall(sbricks, new['pipe_port'], None, None, before=old['pipe_port']),
             wall(sbricks, new['pipe_port'], None, None),
             wall(sbricks, new['pipe_port'], (6, 10), 'concord:block/pipe_wrought_iron' if 'pipe_wrought_iron' in shown else 'minecraft:block/anvil')]
    # the intake on a river bed, a hopper beside it, dry and with a stand-in for the water it holds
    shown['_water'] = Image.new('RGBA', (N, N), (52, 92, 190, 255))

    def bed(block, wet):
        scene = [(gravel, (x * 16, 0, z * 16)) for x in range(3) for z in range(2)]
        scene += [(block, (0, 16, 0)), (hopper(), (32, 16, 0))]
        if wet:
            scene.append((box([0.5, 0.5, 0.5], [15.5, 15.5, 15.5], 'concord:block/_water'), (0, 16, 0)))
        return tr(scene, view=(0.7, 0.8, -1), k=4)
    beds = [bed(old['intake'], False), bed(new['intake'], False), bed(new['intake'], True)]
    # a port in a wall face on, so the courses can be followed across it
    face_on = []
    for block, port in ((bricks, 'flue_port'), (sbricks, 'pipe_port')):
        base = tex(block['textures']['side'])
        im = Image.new('RGBA', (N * 3, N * 3))
        for gx in range(3):
            for gy in range(3):
                im.paste(made[port] if (gx, gy) == (1, 1) else base, (gx * N, gy * N))
        face_on.append(im.resize((N * 3 * 4, N * 3 * 4), Image.NEAREST))
    # 4: the items (the block model, as the game draws it in a slot) at 1x and 2x on three grounds
    icons = []
    for ground in ((139, 139, 139, 255), (198, 198, 198, 255), (40, 40, 46, 255)):
        for k in (1, 2):
            row = Image.new('RGBA', (18 * k * 3, 18 * k), ground)
            for i, n in enumerate(('flue_port', 'pipe_port', 'intake')):
                icon = tr([(new[n], (0, 0, 0))], view=(1, 0.8165, -1), k=0.625 * k)
                row.alpha_composite(slot(icon, k, ground), (18 * k * i, 0))
            icons.append(row)
    big = [tr([(new[n], (0, 0, 0))], view=(1, 0.8165, -1), k=5) for n in ('flue_port', 'pipe_port', 'intake')]
    rows = [pairs, kin, alone, walls[:3], walls[3:], beds + face_on, big + icons]
    names = ['before and after: flue port (was vanilla bricks), pipe port (was smooth stone), intake (was iron bars)',
             'what they sit with: kiln vent, tuyere, pump inlet | vanilla stone bricks, hopper side and top, furnace front',
             'alone, before and after: flue port, pipe port, intake',
             'flue port in vanilla bricks beside a furnace: before, after, with a stand-in medium flue',
             'pipe port in vanilla stone bricks: before, after, with a stand-in medium pipe',
             'intake on gravel beside a hopper: before, after, holding water | each port in a 3 x 3 of its wall, face on',
             'the items as a slot shows them, large, then at 1x and 2x on three grounds']
    pad = 10
    W = max(pad + sum(i.width + pad for i in row) for row in rows)
    H = sum(14 + max(i.height for i in row) + pad for row in rows) + pad
    im = Image.new('RGBA', (W, H), BG)
    y = pad
    for row, name in zip(rows, names):
        label(im, name, (pad, y))
        y += 14
        x = pad
        for i in row:
            im.alpha_composite(i, (x, y))
            x += i.width + pad
        y += max(i.height for i in row) + pad
    im.save(path)


# ---- main ----

def main(out):
    tb = os.path.join(out, 'textures', 'block')
    for d in (tb, os.path.join(out, 'models', 'block')):
        os.makedirs(d, exist_ok=True)
    made = {'flue_port': image(flue_port()), 'pipe_port': image(pipe_port()), 'intake': image(intake())}
    check(made)
    for name, img in made.items():
        img.save(os.path.join(tb, f'{name}.png'))
    for rel, obj in models().items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    preview(os.path.join(out, '_ports.png'), made)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
