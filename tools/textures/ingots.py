"""The ingots and the billets, as item icons (16 x 16): tin_ingot, bronze_ingot, lead_ingot, wrought_iron,
pig_iron, copper_billet, bronze_billet.

python tools/textures/ingots.py <dir>
    writes the seven PNGs and the sheet _ingots.png (vanilla's ingots are read from the resources jar in
    build/moddev/artifacts for the sheet and the checks, when it is there). Copy what changed into
    src/main/resources/assets/concord/textures/item.

An ingot is vanilla's ingot: its silhouette, its outline and where each tone sits, measured from
iron_ingot.png and copper_ingot.png and kept here as maps of ramp indices, in each metal's own eight
tones. A billet is its metal's ingot with the far (right) end at working heat: the metal goes through
dull red and orange to a yellow tip over the last half, each pixel keeping its own shade.
"""
import os
import sys
import zipfile

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cs):
    return [hexc(c) for c in cs]


# Where vanilla's iron ingot has each of its eight tones, darkest 0 to lightest 7. 0 is the outline under
# and right, 2 the outline over and left, 3 and 4 the long side in shade, 5 the near end, 6 the top, 7 its
# front rim. Gold's is all but the same.
PLAIN = [
    '................',
    '................',
    '..........22....',
    '.......222553...',
    '....2225666653..',
    '.22256666666653.',
    '2766666666667763',
    '2576666667776350',
    '2557667776433450',
    '2555776433335550',
    '245564333355400.',
    '.245643344000...',
    '..24541000......',
    '...2200.........',
    '................',
    '................',
]
# Vanilla's copper ingot lays its tones out its own way: a mottled top (4 and 5 with 3 in it), 6 the rim.
MOTTLED = [
    '................',
    '................',
    '..........22....',
    '.......222441...',
    '....2225433451..',
    '.22245543345541.',
    '2645554334556651',
    '2565544456664330',
    '2546556665443130',
    '2534764334431140',
    '253364334431300.',
    '.243633443000...',
    '..23534000......',
    '...2200.........',
    '................',
    '................',
]

# A ramp is eight tones, laid out as vanilla iron's: #353535 #585858 #5e5e5e #727272 #828282 #a8a8a8
# #d8d8d8 #ffffff. So the outline is fairly light and the rim nearly white.
# Tin: a pale silver-white gone blue, so it tells from iron's neutral grey at a glance.
TIN = R('#2f3b4a', '#516172', '#596a7d', '#74879b', '#8699ad', '#adbfd0', '#d9e6f1', '#ffffff')
# Bronze: tools.py's golden brown, between vanilla's copper and its gold.
BRONZE = R('#42240a', '#6a400e', '#754a12', '#8f5f1a', '#a57222', '#c38d30', '#e0ae4e', '#fbe6a6')
# Lead: pipes.py's dull blue-grey, darker than iron all the way up.
LEAD = R('#262a33', '#3d424c', '#444a55', '#575d69', '#646b77', '#7a828e', '#959da9', '#bcc3cd')
# Wrought iron: pipes.py's blue-black plate.
WROUGHT = R('#121419', '#1e2128', '#22252c', '#30343d', '#3a3f49', '#4a505c', '#5e6574', '#8d96a8')
# Pig iron: pipes.py's cast iron, a neutral grey lifted a little so it stands off netherite's warm black.
PIG = R('#17171a', '#29292d', '#2e2e33', '#3d3d43', '#48484f', '#5c5c64', '#77777f', '#a2a2aa')
# Copper: the tones of vanilla's copper ingot, measured, so a billet's cold end is that ingot.
COPPER = R('#6d3421', '#8a4129', '#9c4529', '#9c4e31', '#c15a36', '#e77c56', '#fc9982', '#fbc3b6')

INGOTS = {  # an icon a line: its ramp and its layout
    'tin_ingot': (TIN, PLAIN),
    'bronze_ingot': (BRONZE, PLAIN),
    'lead_ingot': (LEAD, PLAIN),
    'wrought_iron': (WROUGHT, PLAIN),
    'pig_iron': (PIG, PLAIN),
}
BILLETS = {  # a billet a line: its metal's ramp and layout
    'copper_billet': (COPPER, MOTTLED),
    'bronze_billet': (BRONZE, PLAIN),
}

# The top face's corners, by eye from the rim: the front one, and the edges from it to the right (the
# bar's length) and to the left (its width).
FRONT = (4.5, 9.5)
LONG = (9.5, -3.5)
WIDE = (-4.5, -3.0)
HOT_FROM = 0.38  # how far along the bar the heat starts to show
HOT_TO = 0.92  # and where it is at its hottest
HEAT = [(0.0, hexc('#7a2418')), (0.3, hexc('#b8301a')), (0.6, hexc('#ee621c')), (0.82, hexc('#fba42c')),
        (0.94, hexc('#ffd650')), (1.0, hexc('#fff2a8'))]  # dull red, red, orange, yellow, the tip


def mix(a, b, t):
    t = max(0.0, min(1.0, t))
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def lum(c):
    return (c[0] * 299 + c[1] * 587 + c[2] * 114) / 255000.0


def glow(h):
    """The colour of hot metal at a heat from 0 to 1, blended between HEAT's steps."""
    h = max(0.0, min(1.0, h))
    for (h0, c0), (h1, c1) in zip(HEAT, HEAT[1:]):
        if h <= h1:
            return mix(c0, c1, (h - h0) / (h1 - h0))
    return HEAT[-1][1]


def along(x, y):
    """How far along the bar a pixel is: 0 at the near end, 1 at the far one."""
    dx, dy = x + 0.5 - FRONT[0], y + 0.5 - FRONT[1]
    if dx > 0 and dy > dx * LONG[1] / LONG[0]:  # on the long side, under the rim: as the rim above it
        return dx / LONG[0]
    cross = LONG[0] * WIDE[1] - LONG[1] * WIDE[0]
    return (dx * WIDE[1] - dy * WIDE[0]) / cross


def ingot(ramp, layout=PLAIN):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y, row in enumerate(layout):
        for x, ch in enumerate(row):
            if ch != '.':
                im.putpixel((x, y), ramp[int(ch)] + (255,))
    return im


def billet(ramp, layout=PLAIN):
    """The ingot with its far end hot. A pixel's own tone sets how bright it glows and how far it has got."""
    im = ingot(ramp, layout)
    top = max(lum(c) for c in ramp)
    for y, row in enumerate(layout):
        for x, ch in enumerate(row):
            if ch == '.':
                continue
            h = (along(x, y) - HOT_FROM) / (HOT_TO - HOT_FROM)
            if h <= 0:
                continue
            h = min(1.0, h)
            cold = ramp[int(ch)]
            k = lum(cold) / top  # the tone's place in the ramp
            hot = glow(h - 0.14 * (1 - k))  # the shaded tones lag behind, so they stay redder
            shade = 0.45 + 0.55 * k
            shade += (1 - shade) * 0.75 * h  # a glowing face flattens out
            hot = tuple(min(255, int(round(v * shade))) for v in hot)
            im.putpixel((x, y), mix(cold, hot, 1 - (1 - h) ** 2.2) + (255,))
    return im


def icons():
    out = {name: ingot(ramp, layout) for name, (ramp, layout) in INGOTS.items()}
    out.update({name: billet(ramp, layout) for name, (ramp, layout) in BILLETS.items()})
    return out


def vanilla(name):
    """A vanilla item texture from the resources jar in build/moddev/artifacts, or None."""
    folder = os.path.join(HERE, '..', '..', 'build', 'moddev', 'artifacts')
    for jar in sorted(os.listdir(folder)) if os.path.isdir(folder) else ():
        if jar.endswith('minecraft-resources.jar'):
            with zipfile.ZipFile(os.path.join(folder, jar)) as z:
                with z.open(f'assets/minecraft/textures/item/{name}.png') as fh:
                    return Image.open(fh).convert('RGBA')
    return None


def check(item):
    """What can be asserted without the game."""
    alpha = lambda img: list(img.getchannel('A').getdata())  # noqa: E731
    shape = alpha(ingot(TIN))
    assert alpha(ingot(COPPER, MOTTLED)) == shape, 'the two layouts differ in outline'
    iron = vanilla('iron_ingot')
    if iron:  # vanilla's silhouette, and its tones where its own are
        assert alpha(iron) == shape, 'not the shape of vanilla ingot'
        tones = sorted({c[:3] for c in iron.getdata() if c[3]}, key=lum)
        assert list(ingot(tones).convert('RGBA').getdata()) == list(iron.getdata()), 'PLAIN is not iron\'s layout'
    for name, img in item.items():
        assert alpha(img) == shape, name
        for c in img.getdata():
            assert not (c[3] and c[1] > c[0] + 12 and c[1] > c[2] + 12), f'{name} has green, the inlet colour'
    for name, (ramp, layout) in INGOTS.items():
        assert [lum(c) for c in ramp] == sorted(lum(c) for c in ramp), f'{name}: the ramp is not dark to light'
    for name, (ramp, layout) in BILLETS.items():
        cold, hot = ingot(ramp, layout).load(), item[name].load()
        same = [(x, y) for x in range(N) for y in range(N) if cold[x, y] == hot[x, y] and cold[x, y][3]]
        changed = [(x, y) for x in range(N) for y in range(N) if cold[x, y] != hot[x, y]]
        assert all(along(x, y) > HOT_FROM for x, y in changed), name
        assert len(same) >= 0.4 * (len(same) + len(changed)), f'{name}: too little of it is cold'
        assert all(hot[x, y] == cold[x, y] for y in range(6, N) for x in range(5)), f'{name}: the near end is hot'
        tip = hot[13, 6]
        assert tip[0] > 240 and tip[1] > 170 and tip[2] < 190, f'{name}: the tip is not yellow'
    if iron:  # tin tells from iron, lead is darker than it
        body = iron.getpixel((6, 6))
        assert TIN[6][2] - TIN[6][0] >= 24 and lum(LEAD[6]) < lum(body) - 0.15


# ---- the sheet ----

def sheet(path, item):
    """Every icon in a row with vanilla's, as an inventory has them: at 8x, then at 2x and 1x on three grounds."""
    order = ['v:iron_ingot', 'tin_ingot', 'lead_ingot', 'wrought_iron', 'pig_iron', 'v:netherite_ingot',
             'v:copper_ingot', 'copper_billet', 'bronze_ingot', 'bronze_billet', 'v:gold_ingot']
    imgs = []
    for name in order:
        img = vanilla(name[2:]) if name.startswith('v:') else item[name]
        if img:
            imgs.append((name.replace('v:', 'vanilla ').replace('_', ' '), img))
    k, pad = 8, 12
    bg = (46, 46, 52, 255)
    grounds = ((139, 139, 139, 255), (198, 198, 198, 255), (40, 40, 44, 255))
    width = pad + len(imgs) * (N * k + pad)
    height = pad + 14 + N * k + pad + len(grounds) * 40 + pad + 22 + pad
    im = Image.new('RGBA', (width, height), bg)
    d = ImageDraw.Draw(im)
    y = pad
    for i, (label, img) in enumerate(imgs):
        x = pad + i * (N * k + pad)
        d.text((x, y), label, fill=(230, 230, 230))
        tile = Image.new('RGBA', (N * k, N * k), grounds[0])
        tile.alpha_composite(img.resize((N * k, N * k), Image.NEAREST))
        im.paste(tile, (x, y + 14))
    y += 14 + N * k + pad
    for ground in grounds:  # a row of slots at 2x
        for i, (_, img) in enumerate(imgs):
            cell = Image.new('RGBA', (36, 36), ground)
            cell.alpha_composite(img.resize((N * 2, N * 2), Image.NEAREST), (2, 2))
            im.paste(cell, (pad + i * 36, y))
        y += 40
    y += pad
    for g, ground in enumerate(grounds):  # and at 1x, a run a ground
        for i, (_, img) in enumerate(imgs):
            cell = Image.new('RGBA', (18, 18), ground)
            cell.alpha_composite(img, (1, 1))
            im.paste(cell, (pad + g * (len(imgs) * 18 + pad) + i * 18, y))
    im.save(path)


def main(out):
    os.makedirs(out, exist_ok=True)
    item = icons()
    check(item)
    for name, img in item.items():
        if name in BILLETS and BILLETS[name][1] is MOTTLED:
            # Copper's ingot is the game's own, so its billet is the game's texture with only the heat
            # of ours laid over it (the model's second layer): nothing of vanilla's sprite is written out.
            cold = ingot(*BILLETS[name])
            hot = Image.new('RGBA', (N, N), (0, 0, 0, 0))
            for y in range(N):
                for x in range(N):
                    if img.getpixel((x, y)) != cold.getpixel((x, y)):
                        hot.putpixel((x, y), img.getpixel((x, y)))
            hot.save(os.path.join(out, name + '_hot.png'))
            continue
        img.save(os.path.join(out, name + '.png'))
    sheet(os.path.join(out, '_ingots.png'), item)
    print('wrote', len(item), 'icons and _ingots.png to', out)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
