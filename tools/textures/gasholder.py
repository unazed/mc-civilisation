"""The gasholder's tank: riveted wrought plate with a gauge strip down each side.

python tools/textures/gasholder.py <dir>   writes
  gasholder_top.png                 (top and bottom: plate, a rivet at each corner and a seam across)
  gasholder_side_0.png .. _4.png    (sides: plate, a lap seam down each edge with rivets, and in the
                                     middle a 2 px slot 12 px tall, brass from the bottom up by quarters
                                     of what its holder holds: empty, 3, 6, 9 and 12 px)

The boiler's wrought plate and brass, lit from the top left. The blockstate and models (cube_column,
one a `level`) are written by hand beside them.
"""
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from boiler import PLATE, BRASS  # noqa: E402

N = 16
SLOT = (0x0c, 0x0d, 0x12)


def plate(seed):
    rnd = random.Random(seed)
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), PLATE[2 if rnd.random() < 0.8 else 3 if rnd.random() < 0.5 else 1] + (255,))
    return im


def rivet(im, x, y):
    im.putpixel((x, y), PLATE[4] + (255,))
    if x + 1 < N and y + 1 < N:
        im.putpixel((x + 1, y + 1), PLATE[0] + (255,))


def side(level):
    im = plate(7)
    for y in range(N):  # the laps: lit on the left edge, in shadow on the right
        im.putpixel((0, y), PLATE[4] + (255,))
        im.putpixel((1, y), PLATE[3] + (255,))
        im.putpixel((14, y), PLATE[1] + (255,))
        im.putpixel((15, y), PLATE[0] + (255,))
    for x in range(N):
        im.putpixel((x, 0), PLATE[3] + (255,))
        im.putpixel((x, 15), PLATE[0] + (255,))
    for y in (2, 6, 10, 13):
        rivet(im, 2, y)
        rivet(im, 12, y)
    # The gauge: a brass frame round a dark slot, filled from the bottom.
    for y in range(1, 15):
        im.putpixel((6, y), BRASS[1] + (255,))
        im.putpixel((9, y), BRASS[0] + (255,))
    for x in range(6, 10):
        im.putpixel((x, 1), BRASS[2] + (255,))
        im.putpixel((x, 14), BRASS[0] + (255,))
    for y in range(2, 14):
        full = y >= 14 - 3 * level
        im.putpixel((7, y), (BRASS[4] if full else SLOT) + (255,))
        im.putpixel((8, y), (BRASS[3] if full else SLOT) + (255,))
    return im


def top():
    im = plate(11)
    for i in range(N):
        im.putpixel((i, 0), PLATE[4] + (255,))
        im.putpixel((0, i), PLATE[4] + (255,))
        im.putpixel((i, 15), PLATE[0] + (255,))
        im.putpixel((15, i), PLATE[0] + (255,))
        im.putpixel((i, 8), PLATE[1] + (255,))
    for x, y in ((2, 2), (12, 2), (2, 12), (12, 12), (7, 5), (7, 11)):
        rivet(im, x, y)
    return im


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    top().save(os.path.join(out, 'gasholder_top.png'))
    for i in range(5):
        side(i).save(os.path.join(out, 'gasholder_side_%d.png' % i))
