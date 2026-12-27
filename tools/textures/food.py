"""Food item icons: raw bread dough, and foods that come by the sack (flour so far).

python tools/textures/food.py <dir> writes each icon and _food.png (8x, on light and dark grounds).
Copy what changed into src/main/resources/assets/concord/textures/item.
"""
import math, os, random, sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from minerals import Canvas, N, R  # noqa: E402

# Outline, then shadow to highlight. Warm cream, so it doesn't read as flour (cool white) or stone.
DOUGH = R('#6a5232', '#b49a6c', '#ccb488', '#dec8a0', '#ecdcba', '#f8f0dc')
FLOUR = R('#f4f0e6', '#ffffff')
LIGHT = (-0.55, -0.65, 0.52)  # from the top left and a little in front


def dough(c):
    """A soft ball slumped on its base: a domed top, a flatter, wider bottom, a fold underneath
    on the right where it was tucked, and flour dusted on the top."""
    rng = random.Random(201)
    cx, cy, rx, ry, ry_low = 7.5, 9.4, 6.6, 6.0, 3.8
    lx, ly, lz = LIGHT
    ln = math.sqrt(lx * lx + ly * ly + lz * lz)
    shape = {}
    for y in range(N):
        for x in range(N):
            px, py = x + 0.5, y + 0.5
            dx = (px - cx) / rx
            dy = (py - cy) / (ry if py < cy else ry_low)
            r2 = dx * dx + dy * dy
            if r2 > 1:
                continue
            nz = math.sqrt(1 - r2)
            b = (dx * lx + dy * ly + nz * lz) / ln
            shape[(x, y)] = max(1, min(5, int(round(1.2 + 4 * max(0.0, b)))))
    # the underside in shadow: the bottom row of each column one step darker
    for (x, y) in list(shape):
        if (x, y + 1) not in shape:
            shape[(x, y)] = max(1, shape[(x, y)] - 1)
    # the fold: a short curved crease low on the right, lit just above it
    for x, y in ((8, 12), (9, 12), (10, 11), (11, 11), (12, 10)):
        if (x, y) in shape:
            shape[(x, y)] = 1
            if (x, y - 1) in shape:
                shape[(x, y - 1)] = min(5, shape[(x, y - 1)] + 1)
    # flour dusted over the top half, not only where it shines
    top = [p for p, v in shape.items() if v >= 3 and p[1] < 9 and (p[0], p[1] - 1) in shape]
    for p in rng.sample(top, min(7, len(top))):
        shape[p] = FLOUR[0] if shape[p] < 5 else FLOUR[1]
    c.paint(shape, DOUGH)


# A sack of something (the owner's pick, 2026-12-27): the same tied sack every time, and what's spilled in
# front of it tells one from another. Digits are the cloth, r and s the string, a to e the powder.
CLOTH = R('#6b5334', '#a88c5e', '#c6ac7c', '#dbc598', '#ecdcb8')
STRING = R('#8a4f32', '#b0703f')
SACK = """
................
......0.0.......
.....03430......
.....034320.....
......rssr......
.....034210.....
....04443210....
...0444332210...
..04443332210...
..04433322110...
..04343322cd0...
..033332cdeec...
..03332cdeeedc..
...022cdeedddcb.
....00bccdcccbba
......aaaaaaaa..
"""


def sack(c, powder):
    """The sack, with a powder (darkest to lightest, five colours) spilled in front of it."""
    colours = dict(zip('01234', CLOTH)) | dict(zip('rs', STRING)) | dict(zip('abcde', powder))
    c.paint({(x, y): colours[ch] for y, row in enumerate(SACK.split()) for x, ch in enumerate(row) if ch != '.'}, powder, outline=False)


def flour(c):
    sack(c, R('#8f8674', '#b9b1a0', '#d8d1c1', '#efeadd', '#ffffff'))


ORDER = ['dough', 'flour']

if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else 'out'
    os.makedirs(out, exist_ok=True)
    S = 8
    cell = N * S + 16
    sheet = Image.new('RGB', (len(ORDER) * cell * 2, cell), (139, 139, 139))
    for i, name in enumerate(ORDER):
        c = Canvas()
        globals()[name](c)
        im = c.image()
        im.save(os.path.join(out, name + '.png'))
        big = im.resize((N * S, N * S), Image.NEAREST)
        sheet.paste(big, (i * cell + 8, 8), big)
        dark = Image.new('RGB', (cell, cell), (40, 40, 44))
        dark.paste(big, (8, 8), big)
        sheet.paste(dark, ((len(ORDER) + i) * cell, 0))
    sheet.save(os.path.join(out, '_food.png'))
