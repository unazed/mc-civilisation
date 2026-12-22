"""The firebrick and the fireclay, as item icons (16 x 16): firebrick, fireclay.

python tools/textures/clay.py <dir>
    writes the two PNGs and the sheet _clay.png (vanilla's brick, nether brick and clay ball are read from
    the resources jar in build/moddev/artifacts for the sheet and the checks, when it is there). Copy what
    changed into src/main/resources/assets/concord/textures/item.

A firebrick is vanilla's brick and fireclay vanilla's clay ball: the silhouette, the outline and where each
tone sits, measured from brick.png and clay_ball.png and kept here as maps of ramp indices, in our own
colours. The firebrick takes coking.py's firebrick (the firebricks block), fireclay minerals.py's fireclay.
"""
import os
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from coking import FIREBRICK  # noqa: E402  the firebricks block's buff
from ingots import hexc, lum, mix, vanilla  # noqa: E402
from minerals import P  # noqa: E402  fireclay's ramp, as the tuyere's nozzle has it

N = 16
ITEMS = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'item')

# Where vanilla's brick has each of its seven tones, darkest 0 to lightest 6. 0 is the outline under and
# right, 1 the outline over and left, 2 and 3 the long side in shade, 4 the near end, 5 the top, 6 its
# front rim.
BRICK = [
    '................',
    '................',
    '..........11....',
    '.......111453...',
    '....1114555553..',
    '.11145555555553.',
    '1655555555556643',
    '1465555556664330',
    '1446556664333330',
    '1444664333333320',
    '134453333333200.',
    '.134533332000...',
    '..13532000......',
    '...1100.........',
    '................',
    '................',
]
# Where vanilla's clay ball has each of its eight tones. 0 is the outline under, 1 the outline over and
# round, 2 and 3 the shade down the right and underneath, 4 to 6 the body, 7 the glints.
BALL = [
    '................',
    '................',
    '................',
    '......1111......',
    '.....135331.....',
    '....14545330....',
    '...1575675230...',
    '...1554755230...',
    '..154677433230..',
    '..145554553230..',
    '..135576523320..',
    '...1255533320...',
    '....00332300....',
    '......0000......',
    '................',
    '................',
]

# Firebrick: the block's buff. Two brown outlines under it, the block's three darker tones for the side
# and the near end, its lightest for the top, a cream rim.
BUFF = [hexc('#3a2b18'), hexc('#5e4828'), FIREBRICK[0], FIREBRICK[1], FIREBRICK[2], FIREBRICK[5],
        hexc('#f2e2b8')]
# Fireclay: the mineral's ramp, a warm grey-buff, a step paler than vanilla's clay all the way up. Its two
# outlines, its four lighter tones with one put in between, and a cream glint.
CLAY = [P['fireclay'][0], mix(P['fireclay'][0], P['fireclay'][1], 0.5), P['fireclay'][2], P['fireclay'][3],
        P['fireclay'][4], mix(P['fireclay'][4], P['fireclay'][5], 0.5), P['fireclay'][5], hexc('#ebdfc6')]

ICONS = {  # an icon a line: its ramp, its layout and the vanilla item it is
    'firebrick': (BUFF, BRICK, 'brick'),
    'fireclay': (CLAY, BALL, 'clay_ball'),
}


def draw(ramp, layout):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y, row in enumerate(layout):
        for x, ch in enumerate(row):
            if ch != '.':
                im.putpixel((x, y), ramp[int(ch)] + (255,))
    return im


def icons():
    return {name: draw(ramp, layout) for name, (ramp, layout, _) in ICONS.items()}


def far(a, b):
    """How far apart two colours are, as the largest difference in a channel."""
    return max(abs(a[i] - b[i]) for i in range(3))


def check(item):
    """What can be asserted without the game."""
    for name, (ramp, layout, kind) in ICONS.items():
        assert [lum(c) for c in ramp] == sorted(lum(c) for c in ramp), f'{name}: the ramp is not dark to light'
        for c in item[name].getdata():
            assert not (c[3] and c[1] > c[0] + 12 and c[1] > c[2] + 12), f'{name} has green, the inlet colour'
        theirs = vanilla(kind)
        if theirs:  # vanilla's silhouette, and its tones where its own are
            tones = sorted({c[:3] for c in theirs.getdata() if c[3]}, key=lum)
            assert list(draw(tones, layout).getdata()) == list(theirs.getdata()), f'{name} is not laid out as {kind}'
            assert list(item[name].getdata()) != list(theirs.getdata()), f'{name} is {kind} itself'
    top = lambda img: img.getpixel((7, 6))[:3]  # noqa: E731  the top face
    for kind in ('brick', 'nether_brick', 'gold_ingot'):
        theirs = vanilla(kind)
        if theirs:
            assert far(top(item['firebrick']), top(theirs)) >= 45, f'firebrick is too near {kind}'
    ball = vanilla('clay_ball')
    if ball:  # warm where vanilla's clay is cold, and paler
        ours, theirs = item['fireclay'].getpixel((6, 9)), ball.getpixel((6, 9))
        assert ours[0] > ours[2] + 20 and theirs[2] > theirs[0] and lum(ours) > lum(theirs)


# ---- the sheet ----

def ours(name):
    """One of Concord's other icons as it is in the repo, or None."""
    path = os.path.join(ITEMS, name + '.png')
    return Image.open(path).convert('RGBA') if os.path.exists(path) else None


def sheet(path, item):
    """Each icon beside the vanilla item it is and what it might be taken for: at 8x, then in slots at 2x
    and at 1x on three grounds."""
    order = ['v:brick', 'firebrick', 'v:nether_brick', 'c:bronze_ingot', 'v:gold_ingot', 'v:copper_ingot',
             'v:clay_ball', 'fireclay', 'c:dough', 'c:kaolin', 'v:snowball']
    imgs = []
    for name in order:
        img = vanilla(name[2:]) if name.startswith('v:') else ours(name[2:]) if name.startswith('c:') else item[name]
        if img:
            imgs.append((name.replace('v:', 'vanilla ').replace('c:', '').replace('_', ' '), img))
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
        img.save(os.path.join(out, name + '.png'))
    sheet(os.path.join(out, '_clay.png'), item)
    print('wrote', len(item), 'icons and _clay.png to', out)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
