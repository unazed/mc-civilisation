"""The struck coin, as three 16 x 16 item textures of one disc: copper_coin (its face flat), copper_coin_raised
and copper_coin_cut (its whole face at that level). client/CoinModel takes each pixel of a face from the one its
design says, so what's stamped is always in the coin's own metal.

python tools/textures/coin.py <dir>
    writes the three and the sheet _coin.png (the levels, and a sample face put together as the game does).
    Copy the three into src/main/resources/assets/concord/textures/item.

The tones are vanilla's copper ingot's, as in ingots.py. The disc is 12 across at (2, 2), its rim one pixel, its
face 10 across at (3, 3): sim/coin/CoinFace's round. Another metal is another line in METALS.
"""
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from ingots import COPPER

METALS = {'copper': COPPER}
SIZE, AT = 10, 3
# The tones of a level on the lit half, across the middle, and in shade.
LEVELS = {'': (5, 5, 4), '_raised': (7, 6, 6), '_cut': (2, 1, 1)}


def inside(x, y, across):
    r = across / 2
    return (x + .5 - r) ** 2 + (y + .5 - r) ** 2 <= r * r


def coin(ramp, level):
    im = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            fx, fy = x - AT, y - AT
            if 0 <= fx < SIZE and 0 <= fy < SIZE and inside(fx, fy, SIZE):
                d = fx + fy - (SIZE - 1)
                tone = LEVELS[level][0 if d < -2 else 1 if d < 4 else 2]
            elif inside(x - AT + 1, y - AT + 1, SIZE + 2) and 2 <= x < 14 and 2 <= y < 14:
                d = x + y - 15
                tone = 6 if d < -4 else 4 if d < 0 else 2 if d < 5 else 0
            else:
                continue
            im.putpixel((x, y), ramp[tone] + (255,))
    return im


SAMPLE = ['1111111111', '1111221111', '1112222111', '1122002211', '1220000221', '1220000221', '1122002211',
          '1112222111', '1111221111', '1111111111']


def main(out):
    os.makedirs(out, exist_ok=True)
    sheet = Image.new('RGBA', (4 * 180 + 20, 200 * len(METALS)), (139, 139, 139, 255))
    for row, (metal, ramp) in enumerate(METALS.items()):
        made = [coin(ramp, l) for l in ('_cut', '', '_raised')]
        for l, im in zip(('_cut', '', '_raised'), made):
            im.save(os.path.join(out, metal + '_coin' + l + '.png'))
        face = made[1].copy()
        for y in range(SIZE):
            for x in range(SIZE):
                if inside(x, y, SIZE):
                    face.putpixel((x + AT, y + AT), made[int(SAMPLE[y][x])].getpixel((x + AT, y + AT)))
        for i, im in enumerate([made[1], made[2], made[0], face]):
            big = im.resize((160, 160), Image.NEAREST)
            sheet.paste(big, (20 + i * 180, 20 + row * 200), big)
    sheet.save(os.path.join(out, '_coin.png'))


if __name__ == '__main__':
    main(sys.argv[1])
