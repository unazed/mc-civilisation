"""The copper and bronze tools, as item icons (16 x 16): copper_pick, copper_felling_axe, copper_hoe,
bronze_pick, bronze_axe, bronze_hoe. The bronze ones are the copper ones in another ramp.

Drawn to sit in a row with vanilla's tools: the same footprint (columns 2 to 14, a clear pixel at the
slot's edge), the same haft (a 3 px diagonal from the bottom left: a shaded pixel, a lit one, a dark one),
a head of the same size with a 1 px outline, paler on the lit side and dark on the far side. Only the
metal differs: copper or bronze, with no green on it (green means an inlet). The haft is drawn by rule; each head is
a pixel map laid over it. Light from the top left.

python tools/textures/tools.py <dir> [<vanilla dir>]
    writes the six PNGs and _tools.png. With a folder of vanilla's item textures (unpacked from the
    resources jar in build/moddev/artifacts, outside the repo), the sheet puts vanilla's tools beside them.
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
# Bronze, laid out as the copper: a golden brown, yellower and a little darker, well short of gold.
BRONZE = R('#2e1b08', '#58370f', '#7d5518', '#a07122', '#be8b2e', '#d9aa4c', '#f5dc9c')
# Tin, laid out the same: a pale silver-white, a little blue, far lighter than lead and wrought iron.
TIN = R('#3f4853', '#66717e', '#a3aebb', '#c0cad4', '#d8e0e7', '#eef3f7', '#ffffff')
# The haft: the tones of vanilla's stick, measured, so the hafts match in a row. Not blocks.py's oak.
HAFT = R('#281e0b', '#493615', '#684e1e', '#896727')

# 'u' the outline on the lit side, 'k' the outline on the far side, 'd' shade, 'm' mid, 'c' light,
# 'C' lighter, 'h' the pale highlight. '_' clears the haft, '.' leaves it.
INK = dict(zip('kudmcCh', range(7)))  # into a metal's ramp

# A pickaxe: a thin arc over the haft's end, lit along the top arm, in shade down the right one.
PICK = [
    "................",
    "................",
    "......uuuuu.....",
    ".....uhhCccu....",
    "......kkkkcc....",
    "...........ccu..",
    "............cCk.",
    "............kck.",
    "............kmk.",
    "............kdk.",
    "............kdk.",
    ".............k..",
    "................",
    "................",
    "................",
    "................",
]

# An axe: the blade to the upper left of the haft's end, its edge lit, and a short poll to the lower right.
AXE = [
    "................",
    ".........uu.....",
    "........uhCu....",
    ".......uhCcu....",
    "......uhCcc.....",
    "......khccmcm...",
    ".......kk.cmmk..",
    "...........mdk..",
    "...........kk...",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
]

# A hoe: a narrow blade from the haft's end out to the upper left, turned down a little at its tip.
HOE = [
    "................",
    ".......uuu......",
    "......uhCcu.....",
    ".......kkccu....",
    ".........kcm.k..",
    "...........mdk..",
    "...........kk...",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
]

# name: (the head, the row the haft's tip is on, the head's metal)
TOOLS = {'copper_pick': (PICK, 3, COPPER), 'copper_felling_axe': (AXE, 4, COPPER), 'copper_hoe': (HOE, 3, COPPER),
         'bronze_pick': (PICK, 3, BRONZE), 'bronze_axe': (AXE, 4, BRONZE), 'bronze_hoe': (HOE, 3, BRONZE)}

FOOT = 14  # the row of the haft's foot


def haft(px, top):
    """The haft from row `top` down to its foot: its middle pixel is at x = 16 - y."""
    for y in range(top, FOOT):
        x = N - y
        px[x - 1, y] = HAFT[1] + (255,)
        px[x, y] = (HAFT[3] if (y - FOOT) % 2 else HAFT[2]) + (255,)
        if y > top:
            px[x + 1, y] = HAFT[0] + (255,)
    px[2, FOOT] = px[3, FOOT] = HAFT[0] + (255,)


def tool(name):
    rows, top, ramp = TOOLS[name]
    assert len(rows) == N and all(len(row) == N for row in rows), name
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = img.load()
    haft(px, top)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch == '_':
                px[x, y] = (0, 0, 0, 0)
            elif ch != '.':
                px[x, y] = ramp[INK[ch]] + (255,)
    return img


def check(imgs):
    """Nothing green, its metal and haft in each, each inside vanilla's footprint, bronze shaped as copper."""
    for name, img in imgs.items():
        seen = set()
        for r, g, b, a in img.getdata():
            if a:
                assert a == 255 and r > g > b, (name, (r, g, b))
                seen.add((r, g, b))
        assert seen & set(TOOLS[name][2]) and seen & set(HAFT), name
        x0, y0, x1, y1 = img.getbbox()
        assert x0 == 2 and y0 >= 1 and x1 <= 15 and y1 == 15, (name, img.getbbox())
    for copper, bronze in (('copper_pick', 'bronze_pick'), ('copper_felling_axe', 'bronze_axe'), ('copper_hoe', 'bronze_hoe')):
        assert list(imgs[copper].getchannel('A').getdata()) == list(imgs[bronze].getchannel('A').getdata()), bronze
        assert imgs[copper].tobytes() != imgs[bronze].tobytes(), bronze


# Vanilla's tools to stand beside each of ours on the sheet.
BESIDE = {'copper_pick': ('stone_pickaxe', 'iron_pickaxe'), 'copper_felling_axe': ('stone_axe', 'iron_axe'),
          'copper_hoe': ('stone_hoe', 'iron_hoe'), 'bronze_pick': ('golden_pickaxe', 'iron_pickaxe'),
          'bronze_axe': ('golden_axe', 'iron_axe'), 'bronze_hoe': ('golden_hoe', 'iron_hoe')}
SLOT = (139, 139, 139, 255)


def vanilla(folder, name):
    path = os.path.join(folder, name + '.png') if folder else None
    return Image.open(path).convert('RGBA') if path and os.path.exists(path) else None


def sheet(imgs, folder=None):
    """A row a tool: vanilla, ours, vanilla at 8x; then inventory rows of all of them at 2x and 1x."""
    pad, big = 8, N * 8
    rows = []
    for name, img in imgs.items():
        a, b = (vanilla(folder, n) for n in BESIDE[name])
        rows.append([i for i in (a, img, b) if i is not None])
    line = [i for k in range(3) for row in rows if k < len(row) for i in [row[k]]]
    if folder is None:  # ours alone: copper then bronze, each tool beside its twin
        line = [imgs[n] for n in ('copper_pick', 'bronze_pick', 'copper_felling_axe', 'bronze_axe', 'copper_hoe', 'bronze_hoe')]
    w = pad + max(3 * (big + pad), len(line) * 36 + pad)
    h = pad + len(rows) * (big + pad) + 3 * (36 + pad) + 18 + pad
    out = Image.new('RGBA', (w, h), (60, 60, 64, 255))
    for j, row in enumerate(rows):
        for i, img in enumerate(row):
            x, y = pad + i * (big + pad), pad + j * (big + pad)
            out.paste(Image.new('RGBA', (big, big), SLOT), (x, y))
            up = img.resize((big, big), Image.NEAREST)
            out.paste(up, (x, y), up)
    y = pad + len(rows) * (big + pad)
    for ground in (SLOT, (198, 198, 198, 255), (40, 40, 44, 255)):
        for i, img in enumerate(line):
            x = pad + i * 36
            out.paste(Image.new('RGBA', (34, 34), ground), (x, y))
            two = img.resize((N * 2, N * 2), Image.NEAREST)
            out.paste(two, (x + 1, y + 1), two)
        y += 36 + pad
    for i, img in enumerate(line):
        x = pad + i * 18
        out.paste(Image.new('RGBA', (18, 18), SLOT), (x, y))
        out.paste(img, (x + 1, y + 1), img)
    return out


if __name__ == '__main__':
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    imgs = {name: tool(name) for name in TOOLS}
    check(imgs)
    for name, img in imgs.items():
        img.save(os.path.join(out, name + '.png'))
    sheet(imgs, sys.argv[2] if len(sys.argv) > 2 else None).save(os.path.join(out, '_tools.png'))
    print('wrote', ', '.join(imgs), 'and _tools.png to', out)
