"""The wrench's item icon (16 x 16): an open-ended spanner on a slant, jaw to the top right. A placeholder.

python tools/textures/wrench.py <dir>   writes wrench.png and _wrench.png (8x)
"""
import os
import sys

from PIL import Image

# Iron: the outline, dark, mid, light.
INK = {'o': (0x2a, 0x2a, 0x30), 'd': (0x4c, 0x4c, 0x52), 'm': (0x7a, 0x7a, 0x82), 'l': (0xb4, 0xb4, 0xbc)}

ROWS = [
    "................",
    "..........oo....",
    ".........olo..oo",
    ".........omo.olo",
    ".........omooomo",
    ".........ommmmmo",
    "........olmmmdo.",
    ".......olmmdoo..",
    "......olmdo.....",
    ".....olmdo......",
    "....olmdo.......",
    "...olmdo........",
    "..olmdo.........",
    ".olmdo..........",
    ".omdo...........",
    "..oo............",
]


def wrench():
    assert len(ROWS) == 16 and all(len(row) == 16 for row in ROWS)
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(ROWS):
        for x, ch in enumerate(row):
            if ch in INK:
                px[x, y] = INK[ch] + (255,)
    return img


if __name__ == '__main__':
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    img = wrench()
    img.save(os.path.join(out, 'wrench.png'))
    img.resize((128, 128), Image.NEAREST).save(os.path.join(out, '_wrench.png'))
