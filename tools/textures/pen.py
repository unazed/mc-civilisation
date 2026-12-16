"""The Pen: the controller of a livestock pen, a stout timber feed rack that faces into the pen.

python tools/textures/pen.py <dir>   writes
  pen_front.png, pen_side.png, pen_top.png, pen_bottom.png   (textures/block)
  _pen.png                                                   (8x sheet with cube previews)
Copy the four PNGs into src/main/resources/assets/concord/textures/block.

A controller (blocks.py's dark oak frame, iron brackets and brass plaque, its emblem a hurdle gate) on
upright oak boards. It has a facing, so the front differs: no plaque there but a hay rack, a top rail
over three upright bars with hay showing between them, and a manger board along the foot with hay
hanging over its lip. The model is vanilla's orientable_with_bottom, its front north.
"""
import io
import os
import random
import sys
import zipfile

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the controller signature
from blocks import N, R  # noqa: E402

OAK = R('#5e4527', '#7f6037', '#a2824e', '#b99a62')  # the Town Hall's planks, near vanilla's oak
RACK = blocks.WOOD  # the rack's timber, darker so it stands off the hay
HAY = R('#57440f', '#8a6f1c', '#b6962c', '#d6b945', '#ecd872')  # straw yellow, kept clear of green

BARS = (3, 7, 11)  # the left column of each upright: 2 px wide, 2 px of hay between

# A hurdle gate: two posts, two rails and a brace.
EMBLEM = [
    '#......#',
    '########',
    '##.....#',
    '#.##...#',
    '#...##.#',
    '########',
    '#......#',
    '#......#',
]


def field(t, seed):
    """Upright oak boards, 4 px wide, a nail row near the top and the foot."""
    blocks.boards(t, OAK, seed, vertical=True)
    for x in range(N):
        if x % 4 == 1:
            for y in (2, 13):
                t.set(x, y, OAK[0])


def side():
    t = blocks.Tex()
    field(t, 91)
    blocks.frame(t)
    blocks.plaque(t, EMBLEM)
    return t.image()


def top():
    t = blocks.Tex()
    blocks.boards(t, OAK, 92)
    blocks.frame(t)
    blocks.plaque(t, EMBLEM)
    return t.image()


def bottom():
    t = blocks.Tex()
    blocks.boards(t, OAK, 93)
    blocks.frame(t)
    return t.image()


def front():
    t = blocks.Tex()
    rnd = random.Random(94)
    # Hay behind the rack: short stalks, dark and pale flecks, a tone down just right of each bar.
    for y in range(N):
        for x in range(N):
            k = (x * 3 + y * 5) % 7
            tone = 2 if k < 2 else 4 if k == 4 else 3
            if x - 2 in BARS:
                tone -= 1
            t.set(x, y, HAY[tone])
    # The top rail and its shadow on the hay.
    for x in range(1, 15):
        t.set(x, 1, RACK[4])
        t.set(x, 2, RACK[2] if rnd.random() < 0.7 else RACK[3])
        t.set(x, 3, HAY[1])
    # The bars, 2 px wide: lit down the left, dark down the right.
    for b in BARS:
        for y in range(3, 11):
            t.set(b, y, RACK[2] if y > 3 else RACK[1])
            t.set(b + 1, y, RACK[0])
        t.set(b, 2, RACK[4])  # the bar's head let into the rail
        t.set(b + 1, 2, RACK[1])
    # The manger board, hay hanging over its lip.
    for x in range(1, 15):
        t.set(x, 10, HAY[2] if x % 4 in (1, 2) else HAY[3])
        t.set(x, 11, RACK[4])
        t.set(x, 12, RACK[3] if rnd.random() < 0.7 else RACK[2])
        t.set(x, 13, RACK[2] if rnd.random() < 0.7 else RACK[3])
        t.set(x, 14, RACK[1])
    for y in (12, 13, 14):  # the board's joint, off the bars' lines
        t.set(6, y, RACK[0])
    for x, drop in ((2, 1), (5, 1), (9, 1), (10, 2), (13, 2)):
        for i in range(drop):
            t.set(x, 11 + i, HAY[3] if i == 0 else HAY[2])
    blocks.frame(t)
    return t.image()


def vanilla(name):
    """A vanilla block texture from the resources jar, or None when it isn't there."""
    jar = os.path.join(HERE, '..', '..', 'build', 'moddev', 'artifacts',
                       'neoforge-21.1.268-client-extra-aka-minecraft-resources.jar')
    if not os.path.exists(jar):
        return None
    with zipfile.ZipFile(jar) as z:
        return Image.open(io.BytesIO(z.read(f'assets/minecraft/textures/block/{name}.png'))).convert('RGBA')


def sheet(tx, path, k=8):
    pad = 12
    faces = [tx['front'], tx['side'], tx['top'], tx['bottom']]
    cubes = [blocks.iso(tx['top'], tx['front'], tx['side'], 6), blocks.iso(tx['top'], tx['side'], tx['front'], 6),
             blocks.iso(tx['top'], tx['side'], tx['side'], 6)]
    # A line as it stands in a fence: planks, the pen's side, its front, planks, at 4x.
    oak = vanilla('oak_planks') or tx['bottom']
    line = Image.new('RGBA', (N * 5, N))
    for i, f in enumerate((oak, tx['side'], tx['front'], tx['side'], oak)):
        line.paste(f, (i * N, 0))
    line = line.resize((line.width * 4, line.height * 4), Image.NEAREST)
    small = Image.new('RGBA', (N * 4 + 6, N))
    for i, f in enumerate(faces):
        small.paste(f, (i * (N + 2), 0))
    w = max(len(faces) * (N * k + pad), sum(c.width + pad for c in cubes)) + pad
    h = pad + N * k + pad + max(c.height for c in cubes) + pad + line.height + pad + small.height * 2 + pad + 14
    im = Image.new('RGBA', (w, h), (46, 46, 52, 255))
    d = ImageDraw.Draw(im)
    for i, f in enumerate(faces):
        im.paste(f.resize((N * k, N * k), Image.NEAREST), (pad + i * (N * k + pad), pad))
    y = pad + N * k + pad
    x = pad
    for c in cubes:
        im.alpha_composite(c, (x, y))
        x += c.width + pad
    d.text((pad, y), 'front, side, top, bottom | front left, front right, from behind', fill=(230, 230, 230))
    y += max(c.height for c in cubes) + pad
    im.alpha_composite(line, (pad, y))
    y += line.height + pad
    im.alpha_composite(small.resize((small.width * 2, small.height * 2), Image.NEAREST), (pad, y))
    im.alpha_composite(small, (pad + small.width * 2 + pad, y))
    im.save(path)


def check(tx):
    """Nothing green or orange (inlet and outlet), and the front unlike the side inside the frame."""
    for name, img in tx.items():
        for r, g, b, _ in img.getdata():
            assert not (g > r + 12 and g > b), f'{name} has green'
            assert not (r > 200 and 90 < g < 150 and b < 70), f'{name} has orange'
    a, b = tx['front'].load(), tx['side'].load()
    differ = sum(a[x, y] != b[x, y] for y in range(1, 15) for x in range(1, 15))
    assert differ > 150, 'the front reads as a side'


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    tx = {'front': front(), 'side': side(), 'top': top(), 'bottom': bottom()}
    check(tx)
    for name, img in tx.items():
        img.save(os.path.join(out, f'pen_{name}.png'))
    sheet(tx, os.path.join(out, '_pen.png'))
