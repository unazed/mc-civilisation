"""The soil probe's item icon (16 x 16): a moisture meter held like a tool.

A round brass-rimmed dial at the top right, its needle in the blue (wet) arc, and a pointed steel rod
running down to the bottom left with soil on its tip. Light from the top left.

python tools/textures/soil_probe.py <dir>   writes soil_probe.png and _soil_probe.png (8x)
"""
import math
import os
import sys

from PIL import Image

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cs):
    return [hexc(c) for c in cs]


# The shared ramps, as in blocks.py.
IRON = R('#2c2c30', '#5a5a62', '#8a8a94', '#b8b8c2')
BRASS = R('#4a3410', '#7a5a1e', '#a8822e', '#cfa84a', '#ead27a')
FACE = R('#b8ae94', '#ddd5bc', '#f0ead6', '#fffcf2')
WET = R('#2e5aa8', '#5a8ad8')
SOIL = R('#2e1c0e', '#4e3219', '#6e4a28')
NEEDLE = hexc('#2a1a0c')

# The whole icon, light from the top left. 'R' the dial's brass rim (shaded by its angle), 'F' its face,
# 'g' the glass's glint, 't' the scale's ticks, 'n' the needle, 'w'/'W' the wet arc, 'c'/'C'/'D' the
# brass collar, then the rod: 'o' outline, 'l' lit, 'd' shaded, and 's'/'S' soil near the point.
ROWS = [
    ".........RRRRR..",
    "........RFFtwwR.",
    ".......RFgFFFnWR",
    ".......RFFFFnFWR",
    ".......RtFFnFFFR",
    ".......RFFFFFFFR",
    ".......RFFFFFFFR",
    ".......cRFFFFFR.",
    "......cCDRRRRR..",
    ".....olCD.......",
    "....oldo........",
    "...oldo.........",
    "..oldo..........",
    ".osSo...........",
    "oSdo............",
    "lo..............",
]
CX, CY = 11, 4  # the needle's pivot

INK = {'n': NEEDLE, 'w': WET[1], 'W': WET[0], 'g': FACE[3], 't': IRON[1], 'c': BRASS[3], 'C': BRASS[1], 'D': BRASS[0],
       'o': IRON[0], 'l': IRON[3], 'd': IRON[1], 's': SOIL[2], 'S': SOIL[1], 'k': SOIL[0]}


def rim(x, y):
    """Brass, bright where the rim faces the top left, dark at the bottom right."""
    dx, dy = x - CX, y - CY
    lit = -(dx + dy) / (math.hypot(dx, dy) * math.sqrt(2))
    return BRASS[3] if lit > 0.8 else BRASS[2] if lit > 0 else BRASS[1] if lit > -0.7 else BRASS[0]


def face(x, y):
    """Cream, shaded at the bottom right where the rim's lip shades the glass."""
    dx, dy = x - CX, y - CY
    return FACE[0] if dx + dy >= 5 else FACE[1] if dx + dy >= 3 else FACE[2]


def soil_probe():
    assert len(ROWS) == N and all(len(row) == N for row in ROWS)
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(ROWS):
        for x, ch in enumerate(row):
            c = rim(x, y) if ch == 'R' else face(x, y) if ch == 'F' else INK.get(ch)
            if c is not None:
                px[x, y] = c + (255,)
    return img


if __name__ == '__main__':
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    img = soil_probe()
    img.save(os.path.join(out, 'soil_probe.png'))
    img.resize((128, 128), Image.NEAREST).save(os.path.join(out, '_soil_probe.png'))
