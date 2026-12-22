"""The villagers' copper work tools, as item icons (16 x 16): copper_pick, copper_felling_axe, copper_hoe.

Smelted copper on an oak haft, held like vanilla's tools (the haft from the bottom left, the head at the
top right). One haft for all three, drawn by rule; each head is a pixel map laid over it. Light from the
top left. No green on the copper: green means an inlet.

python tools/textures/tools.py <dir>   writes the three PNGs and _tools.png (8x, with 1x and 2x thumbnails)
"""
import os
import sys

from PIL import Image

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def R(*cs):
    return [hexc(c) for c in cs]


# Copper: pipes.py's ramp (the ingot's), with a dark edge under it and a pale highlight over it.
COPPER = R('#3e1c0e', '#6e3a1e', '#8f4f2a', '#b06a3a', '#c9834c', '#e0a06a', '#f6d2a6')
# The haft: blocks.py's oak.
HAFT = R('#2e2014', '#4a3420', '#634629', '#7a5833', '#8f6a3e')

# 'k' the copper's dark edge, 'D' deep shade, 'd' shade, 'm' mid, 'c' light, 'C' lighter, 'h' the pale
# highlight. 'o' 'l' 'w' are the haft's outline, lit side and shaded side ('s' the shaded side at the
# grip), '_' clears the haft, '.' leaves it.
INK = {'k': COPPER[0], 'D': COPPER[1], 'd': COPPER[2], 'm': COPPER[3], 'c': COPPER[4], 'C': COPPER[5],
       'h': COPPER[6], 'o': HAFT[0], 'l': HAFT[4], 'w': HAFT[2], 's': HAFT[1]}

# A miner's double-pointed pick: a heavy bar bent round the haft's end, a point each way.
PICK = [
    "................",
    "....kkkkkkkkk...",
    "..kkhhhCCcccmk..",
    ".khCcmmmmmmmcmk.",
    "..kkkkkkkkkmmdk.",
    "..........kmmdk.",
    "...........kmdk.",
    "...........kmdk.",
    "...........kmdk.",
    "...........kmdk.",
    "...........kmdk.",
    "...........kdDk.",
    "...........kdk..",
    "...........kDk..",
    "............k...",
    "................",
]

# A felling axe: a chunky head across the haft's end, a deep bit to the upper left with a curved edge,
# a short poll to the lower right.
AXE = [
    "................",
    "....kkkk........",
    "...khCCckk......",
    "..khCCcmmmkk....",
    "..khCcmmmmmmkk..",
    "..khcmmmmmmmdDk.",
    "..khcmmk....kk..",
    "..khcmk.........",
    "..khdk..........",
    "...kk...........",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
]

# A hoe: a bar across the haft's end and a short blade turned down at a right angle.
HOE = [
    "................",
    ".....kkkkkkkkk..",
    "....khCCcmmmmdk.",
    "....khcmmmmmdDk.",
    "....khmkk....k..",
    "....khmk........",
    "....kcdk........",
    ".....kk.........",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
]

# name: (the head, the row the haft starts at)
TOOLS = {'copper_pick': (PICK, 5), 'copper_felling_axe': (AXE, 2), 'copper_hoe': (HOE, 4)}

K = 13  # the haft's outline is at x = K - y


def haft(px, top):
    """The haft from row `top` down: an outline, a lit pixel, a shaded one, an outline, darker at the grip."""
    for y in range(top, N):
        x0 = K - y
        for dx, ch in enumerate('olwo'):
            x = x0 + dx
            if 0 <= x < N:
                if ch == 'w' and y >= 11:
                    ch = 's'
                px[x, y] = INK[ch] + (255,)


def tool(name):
    rows, top = TOOLS[name]
    assert len(rows) == N and all(len(row) == N for row in rows), name
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = img.load()
    haft(px, top)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch == '_':
                px[x, y] = (0, 0, 0, 0)
            elif ch != '.':
                px[x, y] = INK[ch] + (255,)
    return img


def check(imgs):
    """Nothing green, and each icon has both copper and haft in it."""
    for name, img in imgs.items():
        seen = set()
        for r, g, b, a in img.getdata():
            if a:
                assert a == 255 and r > g > b, (name, (r, g, b))
                seen.add((r, g, b))
        assert seen & set(COPPER) and seen & set(HAFT), name


def sheet(imgs):
    """Each icon at 8x on a slot's grey, then at 2x and 1x on light and dark grounds."""
    pad, big = 8, N * 8
    w = pad + len(imgs) * (big + pad)
    out = Image.new('RGBA', (w, pad + big + pad + N * 2 + pad), (60, 60, 64, 255))
    for i, img in enumerate(imgs.values()):
        x = pad + i * (big + pad)
        out.paste(Image.new('RGBA', (big, big), (139, 139, 139, 255)), (x, pad))
        up = img.resize((big, big), Image.NEAREST)
        out.paste(up, (x, pad), up)
        y = pad + big + pad
        for j, ground in enumerate(((139, 139, 139, 255), (198, 198, 198, 255), (40, 40, 44, 255))):
            tx = x + j * (N * 2 + 4)
            out.paste(Image.new('RGBA', (N * 2 + 4, N * 2), ground), (tx, y))
            two = img.resize((N * 2, N * 2), Image.NEAREST)
            if j < 2:
                out.paste(two, (tx + 2, y), two)
            else:
                out.paste(img, (tx + 2, y + 8), img)
                out.paste(img, (tx + 2 + N, y + 8), img)
    return out


if __name__ == '__main__':
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    imgs = {name: tool(name) for name in TOOLS}
    check(imgs)
    for name, img in imgs.items():
        img.save(os.path.join(out, name + '.png'))
    sheet(imgs).save(os.path.join(out, '_tools.png'))
    print('wrote', ', '.join(imgs), 'and _tools.png to', out)
