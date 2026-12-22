"""The iron bloom, cold and hot, as item icons (16 x 16): iron_bloom and hot_iron_bloom_heat.

python tools/textures/bloom.py <dir>
    writes the two PNGs and the sheet _bloom.png (vanilla's sprites are read from the resources jar in
    build/moddev/artifacts for the sheet and the checks, when it is there; the mod's own from the
    assets folder). Copy what changed into src/main/resources/assets/concord/textures/item.

A bloom is a lump in the manner of vanilla's raw iron: its size, its lighter outline over and left and dark
one under and right, its lit top and shaded foot, in tones spaced as raw iron's are (lumps.py's `TONES`).
The outline is its own, one squat spongy mass, since six ores already wear raw iron's. Pits, black slag and
glints of bare metal are drawn in. The hot bloom is this icon with the heat laid over it by the model.
"""
import os
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from ingots import glow, lum, mix, vanilla  # noqa: E402  the billets' heat
from lumps import APART, GROUNDS, N, R, apart, fit  # noqa: E402

ASSETS = os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'assets', 'concord', 'textures', 'item')

# Raw iron's tones: 0 and 1 the outline, 5 to 7 the lit top, 2 to 4 the sides. p a pit, g a glint of
# bare metal, s black slag and S the shine on it.
BLOOM = [
    '................',
    '................',
    '.......11111....',
    '...1111566651...',
    '..156656776541..',
    '.1567p656676541.',
    '1566765566655431',
    '156p544g55544p21',
    '04544p4gg4443321',
    '034544344p33pp10',
    '03p43322333sS210',
    '.033sS222g2ss110',
    '.003sss2122110..',
    '...00002221100..',
    '.......00000....',
    '................',
]
# Dark iron grey, between pig iron and vanilla's iron, a little cold.
IRON = R('#18191d', '#2e3035', '#484b51', '#64676e', '#83878e', '#adb1b7')
MARKS = dict(zip('pgsS', R('#17181b', '#d6dbe1', '#0d0b12', '#6a6480')))

CORE = (10.5, 7.0)  # where it is hottest, off to the right as the billets are
REACH = (8.0, 6.6)  # how far the heat gets, across and down


def colours():
    out = {str(i): c for i, c in enumerate(fit('raw_iron', IRON))}
    out.update(MARKS)
    return out


def bloom():
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    tones = colours()
    for y, row in enumerate(BLOOM):
        for x, ch in enumerate(row):
            if ch != '.':
                im.putpixel((x, y), tones[ch] + (255,))
    return im


def heat():
    """The heat alone: only the pixels it changes. The outline and the slag lag behind, as a crust does."""
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    tones = colours()
    top = lum(tones['7'])
    for y, row in enumerate(BLOOM):
        for x, ch in enumerate(row):
            if ch == '.':
                continue
            dx, dy = (x + 0.5 - CORE[0]) / REACH[0], (y + 0.5 - CORE[1]) / REACH[1]
            if dx > 0:
                dx *= 0.75  # it carries on out to the right side
            h = 1.2 - (dx * dx + dy * dy) ** 0.5
            h -= {'0': 0.34, '1': 0.26, 's': 0.45, 'S': 0.3, 'p': 0.25}.get(ch, 0)
            if h <= 0.08:
                continue
            h = min(1.0, h)
            k = min(1.0, lum(tones[ch]) / top)
            shade = 0.45 + 0.55 * k
            shade += (1 - shade) * 0.75 * h  # a glowing face flattens out
            hot = tuple(int(round(v * shade)) for v in glow(h - 0.14 * (1 - k)))
            im.putpixel((x, y), mix(tones[ch], hot, 1 - (1 - h) ** 2.2) + (255,))
    return im


def over(base, top):
    out = base.copy()
    out.alpha_composite(top)
    return out


def ours(name):
    path = os.path.join(ASSETS, name + '.png')
    return Image.open(path).convert('RGBA') if os.path.exists(path) else None


def neighbours():
    """What the bloom sits beside, and what it might be taken for."""
    out = {'v. ' + n: vanilla(n) for n in ('raw_iron', 'iron_ingot', 'coal', 'flint')}
    out.update({n: ours(n) for n in ('slag', 'hematite', 'magnetite', 'limonite', 'bronze_billet')})
    copper, hot = vanilla('copper_ingot'), ours('copper_billet_hot')
    if copper and hot:
        out['copper_billet'] = over(copper, hot)
    return {n: im for n, im in out.items() if im}


def check(cold, laid, beside):
    """What can be asserted without the game."""
    assert len(BLOOM) == N and all(len(row) == N for row in BLOOM)
    hot = over(cold, laid)
    assert hot.getchannel('A').tobytes() == cold.getchannel('A').tobytes(), 'the heat is wider than the bloom'
    changed = sum(1 for c in laid.getdata() if c[3])
    whole = sum(1 for c in cold.getdata() if c[3])
    assert 0.5 * whole < changed < 0.95 * whole, 'too much or too little of it is hot'
    for c in hot.getdata():
        assert not (c[3] and c[1] > c[0] + 12 and c[1] > c[2] + 12), 'green, the inlet colour'
    near = sorted((apart(im, theirs), a, b) for a, im in (('cold', cold), ('hot', hot))
                  for b, theirs in beside.items())
    assert near[0][0] >= 2 * APART, near[0]
    return near[:4]


def sheet(path, icons):
    """Every icon at 8x, 2x and 1x, a row a ground: light, mid, dark."""
    k, pad = 8, 10
    cell = N * k + pad
    band = N * k + 36 + 18 + 3 * pad
    im = Image.new('RGBA', (pad + len(icons) * cell, 24 + len(GROUNDS) * band), (46, 46, 52, 255))
    d = ImageDraw.Draw(im)
    for i, name in enumerate(icons):
        d.text((pad + i * cell, 7), name.replace('_', ' '), fill=(230, 230, 230))
    for g, ground in enumerate(GROUNDS):
        y = 24 + g * band
        for i, img in enumerate(icons.values()):
            for scale, x, dy, room in ((8, pad + i * cell, 0, 0), (2, pad + i * 36, N * k + 6, 2),
                                       (1, pad + i * 18, N * k + 48, 1)):
                size = N * scale
                slot = Image.new('RGBA', (size + 2 * room,) * 2, ground)
                slot.alpha_composite(img.resize((size, size), Image.NEAREST), (room, room))
                im.paste(slot, (x, y + dy))
    im.save(path)


def main(out):
    os.makedirs(out, exist_ok=True)
    cold, laid, beside = bloom(), heat(), neighbours()
    near = check(cold, laid, beside)
    cold.save(os.path.join(out, 'iron_bloom.png'))
    laid.save(os.path.join(out, 'hot_iron_bloom_heat.png'))
    sheet(os.path.join(out, '_bloom.png'), {'iron_bloom': cold, 'hot_iron_bloom': over(cold, laid), **beside})
    print('wrote 2 icons and _bloom.png to', out)
    print('nearest in a slot:', ', '.join(f'{a} and {b} ({d:.1f})' for d, a, b in near))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
