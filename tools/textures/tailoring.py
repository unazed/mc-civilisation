"""The tailor's bench: its textures, model, item model and blockstate.

python tools/textures/tailoring.py <dir> writes them under <dir>, mirroring assets/concord, and the sheet
_tailoring.png (needs numpy). Copy all but the sheet into src/main/resources/assets/concord.

A cutting table: a hide spread on it part cut, shears, a reel of thread and a pincushion, and folded
hides on the shelf under it. It faces north: the tailor stands there. Built with coining.py's Look.
"""
import json
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import coining  # noqa: E402
from blocks import DARKWOOD, N, WOOD  # noqa: E402
from coining import FRONT_LEFT, BACK_RIGHT, STEEL, Look, bar, check, grain, trace  # noqa: E402
from smithy import dump, scale  # noqa: E402

NAME = 'tailors_bench'
LEATHER = [(84, 40, 22), (122, 58, 33), (152, 73, 42), (176, 86, 50), (200, 108, 68)]
THREAD = [(150, 140, 118), (188, 178, 152), (214, 205, 180), (236, 229, 208)]
RED = [(92, 20, 22), (132, 30, 32), (164, 42, 42), (194, 64, 58)]


def hide(face, w, h):
    """Leather: mottled, a lit back edge, and from above a line of chalk where it's to be cut."""
    rnd = random.Random(311 + w)
    im = Image.new('RGBA', (w, h))
    for y in range(h):
        for x in range(w):
            c = LEATHER[rnd.choice((2, 2, 3, 3, 3))]
            if face == 'up':
                if x == w - 1 or y == h - 1:
                    c = LEATHER[1]
                elif x == 0 or y == 0:
                    c = LEATHER[4]
                elif w >= 6 and x == w - 3 and y % 2:
                    c = THREAD[2]
            else:
                c = LEATHER[1 if y else 2]
            im.putpixel((x, y), c + (255,))
    return im


def folds(face, w, h):
    """Folded hides, an edge a row."""
    if face == 'up':
        return hide(face, w, h)
    im = Image.new('RGBA', (w, h))
    for y in range(h):
        for x in range(w):
            im.putpixel((x, y), LEATHER[(3 if x else 4) if y % 2 == 0 else 0 if x < w - 1 else 1] + (255,))
    return im


def reel(face, w, h):
    """Thread wound on a reel, a turn a row."""
    im = Image.new('RGBA', (w, h))
    for y in range(h):
        for x in range(w):
            im.putpixel((x, y), (THREAD[2] if face == 'up' else THREAD[(3 if y % 2 == 0 else 1) - (x == w - 1)]) + (255,))
    return im


def bench():
    k = Look('bench')
    top = 12
    side, end = grain(301, WOOD, 0, 15, 4, 5), grain(302, WOOD, 2, 13, 4, 5)
    for t, posts in ((side, ((1, 2), (13, 14))), (end, ((3, 4), (11, 12)))):
        for y in range(6, N):  # the legs, in shade under the top
            for a, b in posts:
                for x in range(a, b + 1):
                    c = WOOD[4] if x == a else WOOD[1] if (x * 3 + y) % 5 == 0 else WOOD[2]
                    t.set(x, y, scale(c, 0.6 if y == 6 else 0.8 if y == 15 else 0.92))
    k.tex['side'], k.tex['end'] = side.image(), end.image()
    k.tex['top'] = grain(303, WOOD, 0, 15, 2, 13, seams=(5, 9)).image()
    k.view('the top', ((0, 10, 2), (16, top, 14)), down='top')
    for x in (1, 13):
        for z in (3, 11):
            k.view('a leg', ((x, 0, z), (x + 2, 10, z + 2)), skip=('up',), down='side')
    k.view('the shelf', ((2, 3, 4), (14, 4, 12)), ((2, 10, 4), (14, 11, 12)), down='top')
    k.part('folded hides', (3, 4, 5), (6, 3, 6), folds, sheet='leather')
    k.part('a folded hide', (10, 4, 6), (3, 2, 5), folds, sheet='leather')
    k.part('the hide', (5, top, 3), (9, 0.5, 8), hide, sheet='leather')
    k.part("the shears' blade", (6.5, top + 0.5, 4), (1, 0.5, 4), bar(STEEL), ('y', 22.5, (7, top, 7)), sheet='parts')
    k.part("the shears' blade", (6.5, top + 0.55, 4), (1, 0.5, 4), bar(STEEL), ('y', -22.5, (7, top, 7)), sheet='parts')
    k.part("the shears' bow", (5.5, top + 0.5, 8), (3, 0.6, 2), bar(DARKWOOD[1:]), sheet='parts')
    k.part("the reel's foot", (1, top, 10), (3, 1, 3), bar(DARKWOOD[1:]), sheet='parts')
    k.part('the thread', (1.5, top + 1, 10.5), (2, 2, 2), reel, sheet='parts')
    k.part("the reel's head", (1, top + 3, 10), (3, 1, 3), bar(DARKWOOD[1:]), skip=(), sheet='parts')
    k.part('the pincushion', (1.5, top, 5), (2, 1, 2), bar(RED), sheet='parts')
    k.part('a pin', (2, top + 1, 5.5), (0.5, 1, 0.5), bar(STEEL), sheet='parts')
    return k, k.model('top')


def main(out):
    coining.NAME = NAME  # Look names its textures by it
    look, model = bench()
    print(len(model['elements']), 'elements, bounds', *check(look, model))
    files = {
        f'models/block/{NAME}.json': model,
        f'models/item/{NAME}.json': {'parent': f'concord:block/{NAME}'},
        f'blockstates/{NAME}.json': {'variants': {
            f'facing={f}': {'model': f'concord:block/{NAME}', **({'y': y} if y else {})}
            for f, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270))}},
    }
    for folder in ('textures/block', 'models/block', 'models/item', 'blockstates'):
        os.makedirs(os.path.join(out, *folder.split('/')), exist_ok=True)
    for rel, obj in files.items():
        with open(os.path.join(out, *rel.split('/')), 'w', newline='\n') as fh:
            fh.write(dump(obj))
    for name, img in look.tex.items():
        img.save(os.path.join(out, 'textures', 'block', f'{NAME}_{name}.png'))
    views = [trace([(model, look.tex, (0, 0))], FRONT_LEFT, 22), trace([(model, look.tex, (0, 0))], BACK_RIGHT, 18),
             trace([(model, look.tex, (0, 0))], (0, 1, 0), 18, up=(0, 0, 1))]
    im = Image.new('RGBA', (sum(v.width + 20 for v in views) + 20, max(v.height for v in views) + 40), (92, 98, 106, 255))
    x = 20
    for v in views:
        im.alpha_composite(v, (x, 20))
        x += v.width + 20
    im.convert('RGB').save(os.path.join(out, '_tailoring.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
