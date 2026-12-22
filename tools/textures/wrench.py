"""The wrench's item icon (16 x 16): an iron spanner held as vanilla's tools are.

python tools/textures/wrench.py <dir>   writes wrench.png and _wrench.png (8x)

Drawn to sit in a row with vanilla's iron tools: their slant (from the bottom left, the jaw at the top
right), their footprint (columns 2 to 14), their tones and their outline, a mid grey on the lit side and
near black on the far side, as round an iron pickaxe's head. The bar is as wide as vanilla's sword's
blade (three tones between the two outlines). The jaw opens upward at the top right, the prong on the
lit side a pixel taller. A pixel map; the model is `item/handheld`.
"""
import os
import sys

from PIL import Image

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


# Vanilla's iron tools' tones, measured from the client jar (the pickaxe's and the sword's), laid out as
# tools.py's metals are: the far outline, the lit outline, then dark to white.
IRON = [hexc(c) for c in ('#181818', '#444444', '#6b6b6b', '#969696', '#c1c1c1', '#d8d8d8', '#ffffff')]
INK = dict(zip('kudmcCh', range(7)))  # as tools.py's: into the ramp

ROWS = [
    "................",
    "................",
    ".......uu.......",
    "......uhCk..uu..",
    "......uCck.uCck.",
    "......uCckkuCck.",
    "......uCCccCcmk.",
    "......uhCccmmk..",
    ".....uhCcmmkk...",
    "....uhCcmkk.....",
    "...uhCcmk.......",
    "..uhCcmk........",
    "..uCcmk.........",
    "..kmmk..........",
    "...kk...........",
    "................",
]


def wrench():
    assert len(ROWS) == N and all(len(row) == N for row in ROWS)
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(ROWS):
        for x, ch in enumerate(row):
            if ch in INK:
                px[x, y] = IRON[INK[ch]] + (255,)
    return img


def check(img):
    """Grey all over, and inside the columns vanilla's tools keep to."""
    for r, g, b, a in img.getdata():
        assert a in (0, 255) and (not a or r == g == b), (r, g, b, a)
    x0, y0, x1, y1 = img.getbbox()
    assert x0 == 2 and y0 >= 1 and x1 <= 15 and y1 <= 15, img.getbbox()


if __name__ == '__main__':
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    img = wrench()
    check(img)
    img.save(os.path.join(out, 'wrench.png'))
    img.resize((128, 128), Image.NEAREST).save(os.path.join(out, '_wrench.png'))
