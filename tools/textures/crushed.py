"""Crushed products and ash: a heap of grains in the mineral's colours. python tools/textures/crushed.py <dir>"""
import os, random, sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from minerals import Canvas, N, P, R, mound, specks  # noqa: E402


def heap(c, seed, ramp, height=7, power=0.7, grains=(), n=0, coarse=False):
    rng = random.Random(seed)
    s = mound(rng, 1, 14, 13, height, power)
    if coarse:  # grit: a lighter or darker grain here and there, so it reads as broken bits
        for p in list(s):
            if rng.random() < 0.3:
                s[p] = max(1, min(5, s[p] + rng.choice((-2, 2))))
    if grains:
        specks(rng, s, grains, n, keep_edge=False)
    c.paint(s, ramp)


def crushed_cassiterite(c):
    heap(c, 101, P['quartz'], 7, 0.7, P['cassiterite'][2:5], 34)


def crushed_gold_ore(c):
    heap(c, 102, P['quartz'], 7, 0.7, P['gold'][3:6], 12)


def quartz_sand(c):
    sand = R('#6c6a64', '#b8b4aa', '#cfcbc2', '#e0ddd6', '#eeece6', '#ffffff')
    heap(c, 103, sand, 6, 0.6, sand[4:6], 10)


def pumice_powder(c):
    heap(c, 104, P['pumice'], 5, 0.55)


def obsidian_grit(c):
    heap(c, 105, P['obsidian'], 7, 0.8, P['obsidian'][4:6], 8, coarse=True)


def garnet_abrasive(c):
    heap(c, 106, P['garnet'], 6, 0.7, P['garnet'][4:6], 10, coarse=True)


def ash(c):
    grey = R('#3a3a3a', '#6e6c68', '#8c8a85', '#a6a39d', '#bdbab3', '#d6d3cc')
    heap(c, 107, grey, 6, 0.6, R('#2a2a2a', '#505050'), 9)


ORDER = ['crushed_cassiterite', 'crushed_gold_ore', 'quartz_sand', 'pumice_powder', 'obsidian_grit', 'garnet_abrasive', 'ash']

if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else 'out'
    os.makedirs(out, exist_ok=True)
    S = 8
    sheet = Image.new('RGB', (len(ORDER) * (N * S + 8), N * S + 8), (139, 139, 139))
    for i, name in enumerate(ORDER):
        c = Canvas()
        globals()[name](c)
        im = c.image()
        im.save(os.path.join(out, name + '.png'))
        big = im.resize((N * S, N * S), Image.NEAREST)
        sheet.paste(big, (4 + i * (N * S + 8), 4), big)
    sheet.save(os.path.join(out, '_crushed.png'))
    print(len(ORDER), 'textures')
