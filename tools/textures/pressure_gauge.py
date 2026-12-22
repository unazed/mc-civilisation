"""The pressure gauge's item icon (16 x 16), the tachometer's sibling.

python tools/textures/pressure_gauge.py <dir>   writes a folder that mirrors assets/concord
  textures/item/pressure_gauge.png
  models/item/pressure_gauge.json     (`item/generated`, as the tachometer's and vanilla's clock's)
  _pressure_gauge.png                 the two instruments side by side at 8x, 2x and 1x

A round instrument on vanilla's clock's outline, as kinetics.py's tachometer is, and laid out as that
one: a rim lit up and left and shaded down and right, a bezel, a cream dial, a boss in the middle. The
two tell apart by their metal and their hand. The tachometer is brass with its needle up to the right;
the gauge's case is iron (blocks.py's), its needle leans up to the left, its scale is a row of ticks
from the lower left over the top to a red last quarter, and the brass union it screws on by shows at
its foot. A pixel map.
"""
import json
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from blocks import BRASS, IRON, hexc  # noqa: E402  the shared iron and brass
import kinetics as kn  # noqa: E402  the tachometer, its dial and its red

N = 16

# o and s the lit and shaded rim, B and A the bezel, d the dial, t a tick, r the red end of the scale,
# n the needle, h its boss, u and v the union at the foot (lit, shaded).
GAUGE = (
    '......oooo......',
    '....ooBBBBoo....',
    '...oBBdttdBBo...',
    '..oBdtddddrdBo..',
    '..oBtnddddddrs..',
    '.oBdddnddddddBs.',
    '.oBtdddnddddrAs.',
    '.oBddddnnddddAs.',
    '.oBddddhhddddAs.',
    '.oBtdddhhdddrAs.',
    '.osBddddddddAAs.',
    '..sABtddddrAAs..',
    '..sAABBBBAAAAs..',
    '...sAAuuuvAss...',
    '....ssuuuvss....',
    '......ssss......',
)


def gauge():
    tones = {'o': IRON[1], 's': IRON[0], 'B': IRON[3], 'A': IRON[2], 'd': kn.DIAL, 't': hexc('#8a7c5c'),
             'r': kn.RED, 'n': hexc('#2a1a0c'), 'h': BRASS[2], 'u': BRASS[3], 'v': BRASS[1]}
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y, row in enumerate(GAUGE):
        assert len(row) == N, (y, row)
        for x, ch in enumerate(row):
            if ch != '.':
                img.putpixel((x, y), tones[ch] + (255,))
    return img


def check(img):
    """The tachometer's outline (vanilla's clock's), nothing green or orange, and a case that isn't
    the tachometer's brass."""
    tacho = kn.tachometer()
    for y in range(N):
        for x in range(N):
            assert (img.getpixel((x, y))[3] > 0) == (tacho.getpixel((x, y))[3] > 0), (x, y)
    for r, g, b, a in img.getdata():
        if a:
            assert not (g > r + 20 and g > b + 20), ('green', (r, g, b))
            assert not (r > 200 and g < 0.72 * r and b < 0.5 * r), ('orange', (r, g, b))
    assert img.getpixel((7, 0)) != tacho.getpixel((7, 0))


def sheet(img):
    tacho = kn.tachometer()
    out = Image.new('RGBA', (2 * 136 + 8, 136 + 3 * 42 + 8), (0x8b, 0x8b, 0x8b, 255))
    for i, im in enumerate((tacho, img)):
        out.alpha_composite(im.resize((128, 128), Image.NEAREST), (8 + i * 136, 8))
        for j, ground in enumerate(((0xc6, 0xc6, 0xc6, 255), (0x8b, 0x8b, 0x8b, 255), (0x28, 0x28, 0x2c, 255))):
            y = 144 + j * 42
            out.paste(Image.new('RGBA', (36, 36), ground), (8 + i * 136, y))
            out.alpha_composite(im.resize((32, 32), Image.NEAREST), (10 + i * 136, y + 2))
            out.paste(Image.new('RGBA', (20, 20), ground), (52 + i * 136, y))
            out.alpha_composite(im, (54 + i * 136, y + 2))
    return out


def main(out):
    img = gauge()
    check(img)
    for sub in ('textures/item', 'models/item'):
        os.makedirs(os.path.join(out, *sub.split('/')), exist_ok=True)
    img.save(os.path.join(out, 'textures', 'item', 'pressure_gauge.png'))
    with open(os.path.join(out, 'models', 'item', 'pressure_gauge.json'), 'w', newline='\n') as fh:
        fh.write(json.dumps({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/pressure_gauge'}}, indent=2) + '\n')
    sheet(img).save(os.path.join(out, '_pressure_gauge.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
