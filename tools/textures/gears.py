"""Item icons for the kinetic parts (16 x 16): the cogwheels face on, the shaft as vanilla's stick is
(its slant and shading, a pixel thicker and cut square at both ends, in the shaft's oak).

python tools/textures/gears.py <dir>   writes cogwheel.png, large_cogwheel.png, shaft.png and _gears.png (8x)
"""
import math
import os
import sys

from PIL import Image

# Spruce and oak, dark to light, in the tones of vanilla's planks (measured from the client jar), and the outline.
WOOD = [(0x55, 0x3a, 0x1f), (0x61, 0x4b, 0x2e), (0x70, 0x52, 0x2e), (0x7a, 0x5a, 0x34), (0x88, 0x65, 0x39)]
OAK = [(0x67, 0x50, 0x2c), (0x7e, 0x62, 0x37), (0x96, 0x74, 0x41), (0xaf, 0x8f, 0x55), (0xc2, 0x9d, 0x62)]
EDGE = (0x2b, 0x1c, 0x0f)
IRON = [(0x4c, 0x4c, 0x52), (0x7a, 0x7a, 0x82), (0xb4, 0xb4, 0xbc)]


def _unused_shade(nx, ny, base):
    """Light from the top left: base index moved up or down by the surface's lean."""
    lit = -(nx + ny) / math.sqrt(2)
    return WOOD[max(0, min(len(WOOD) - 1, base + round(lit * 1.4)))]


def cog(teeth, body, tip, hub, width=1.1, spokes=0, ring=0):
    """A gear face on: a disc (or with spokes, a rim of `ring` px) with square teeth, an iron axle in the middle."""
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = img.load()
    c = 7.5
    n = 4

    def part(x, y):
        """What's at a point: 0 nothing, 1 wood, 2 axle."""
        dx, dy = x - c, y - c
        r = math.hypot(dx, dy)
        if r < hub:
            return 2
        a = math.atan2(dy, dx)
        if r <= body:
            if not spokes or r > body - ring or r < hub + 1:
                return 1
            # Spokes: straight bars out from the hub, `width` either side.
            for k in range(spokes):
                t = k * math.pi * 2 / spokes
                if abs(-dx * math.sin(t) + dy * math.cos(t)) < width and dx * math.cos(t) + dy * math.sin(t) > 0:
                    return 1
            return 0
        if r <= tip:
            k = round(a / (math.pi * 2 / teeth))
            off = abs(math.remainder(a - k * math.pi * 2 / teeth, math.pi * 2))
            if math.sin(off) * r < width:
                return 1
        return 0

    grid = {}
    for y in range(16):
        for x in range(16):
            hits = [part(x + (i + 0.5) / n - 0.5, y + (j + 0.5) / n - 0.5) for i in range(n) for j in range(n)]
            wood = sum(h == 1 for h in hits) + sum(h == 2 for h in hits)
            grid[(x, y)] = 0 if wood < n * n / 2 else (2 if sum(h == 2 for h in hits) >= n * n / 2 else 1)
    for (x, y), v in grid.items():
        if not v:
            continue
        dx, dy = x - c, y - c
        r = math.hypot(dx, dy) or 1
        outside = [grid.get((x + ox, y + oy), 0) == 0 for ox, oy in ((1, 0), (-1, 0), (0, 1), (0, -1))]
        # The disc is oak and the teeth spruce, as the block's are.
        wood = WOOD if r > body + 0.4 else OAK
        if v == 2:
            px[x, y] = IRON[2] if dx < 0 and dy < 0 else IRON[1]
        elif any(outside) and r > body - 0.6:
            px[x, y] = EDGE  # the outline round the teeth
        elif any(outside):
            px[x, y] = OAK[0]  # the inner edge of a spoked rim, a spoke's side
        elif r < hub + 1.1:
            px[x, y] = WOOD[2]  # the boss
        else:
            lit = -(dx + dy) / (r * math.sqrt(2))
            px[x, y] = wood[2 + (lit > 0.35) - (lit < -0.35)]
    return img


# The shaft's oak in an icon, laid out as vanilla's stick's four tones (its dark outline, its shaded
# edge, its two lit tones) with one lighter, since a shaft is a pixel thicker than a stick.
ROD_OAK = [(0x3e, 0x2f, 0x18), (0x67, 0x50, 0x2c), (0xa2, 0x80, 0x4b), (0xb9, 0x95, 0x58), (0xc9, 0xa8, 0x6c)]
HOOP = [(0x2c, 0x2c, 0x30), (0x5a, 0x5a, 0x62), (0x8a, 0x8a, 0x94), (0xb8, 0xb8, 0xc2)]  # blocks.py's iron


def rod(ramp, hoops=()):
    """A shaft as vanilla draws a stick: the same slant, rows and shading (a shaded edge up and left,
    a lit middle whose tone changes row by row, a dark edge down and right, a dark foot), but 4 px
    across where the stick is 3, and both ends cut square. `hoops` are iron bands across it, a pixel
    proud each side, by how far along (0 the middle, 11 an end). Vanilla's stick is the pixels where
    x + y is 15 to 17 and |x - y| is at most 12; this is x + y from 14 to 17 and |x - y| at most 11."""
    dark, edge, mid, light, pale = ramp
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y in range(16):
        for x in range(16):
            across, along = x + y, x - y
            if not (14 <= across <= 17 and abs(along) <= 11):
                continue
            # the lit row is pale on the rows where vanilla's stick has its lighter tone
            c = (edge, pale if y in (3, 4, 6, 8, 10, 12, 13) else light, mid, dark)[across - 14]
            if along <= -10 and across >= 16:
                c = dark  # the foot, as the stick's
            px[x, y] = c
    for at in hoops:
        for y in range(16):
            for x in range(16):
                across, along = x + y, x - y
                if 13 <= across <= 18 and along in (at, at + 1):
                    px[x, y] = (HOOP[2], HOOP[3], HOOP[3], HOOP[2], HOOP[1], HOOP[0])[across - 13]
    return img


def shaft():
    return rod(ROD_OAK)


def icons():
    return {
        'cogwheel': cog(teeth=8, body=5.0, tip=7.4, hub=1.4, width=1.2),
        'large_cogwheel': cog(teeth=12, body=6.3, tip=8.0, hub=1.6, width=0.9, spokes=4, ring=1.7),
        'shaft': shaft(),
    }


def main(out):
    os.makedirs(out, exist_ok=True)
    for name, img in icons().items():
        img.save(os.path.join(out, name + '.png'))
    sheet = Image.new('RGBA', (16 * 8 * 3 + 8 * 4, 16 * 8 + 16), (0x8b, 0x8b, 0x8b, 255))
    for i, img in enumerate(icons().values()):
        sheet.alpha_composite(img.resize((128, 128), Image.NEAREST), (8 + i * 136, 8))
    sheet.save(os.path.join(out, '_gears.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
