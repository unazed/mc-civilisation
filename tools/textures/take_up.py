"""The rope drive's take-up: a cast iron plummer block on a slide, tensioned by a square screw.

python tools/textures/take_up.py <dir>   writes
  take_up_top.png, take_up_end.png, take_up_side.png, take_up_bottom.png   (block: the cast iron)
  take_up_brass.png, take_up_steel.png                                     (block: small parts, by region)
  take_up.json                                                              (the block model)
  take_up_item.png                                                          (item icon, end on; copy as take_up.png)
  _take_up.png                                                              (8x sheet; the model ray traced, needs numpy)
Copy the PNGs to textures/block (the icon to textures/item/take_up.png) and the model to models/block.

The model is built along Y, as the blockstate wants (axis=y as is, axis=z x=90, axis=x x=90 y=90), but it's
drawn here as it stands for axis=z: shaft along z, base on the floor, screw head out to +x (east). The x=90 turn
takes the model's north to down, so in the model the base is on the north (-z) side; for axis=y it sits against
the north wall. The middle 4 x 4 is left clear for the shaft, which KineticRenderer draws; the bore is lined
0.1 px outside it so the two never share a plane.

The iron faces read their texture by where they are, in the world as it stands for axis=z: top (x across,
z down), end (looking along the shaft: x across, y up) and side (looking across: stored turned, u = 16 - y and
v = z, because that's how the model's east and west faces read once turned). The brass and steel textures are
small atlases; each part reads its own region (see BRASS_* and STEEL_* below). Lit from the top left.
"""
import json
import math
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gears import WOOD  # noqa: E402  the shaft's end in the icon
from pump import IRON, hexc  # noqa: E402  the pump's cast iron
from blocks import BRASS  # noqa: E402  the controllers' brass

N = 16
STEEL = [hexc(c) for c in ('#3a3a42', '#6e6e7a', '#9c9ca8', '#d0d0da')]  # the screw: brighter, worked metal
RUST = [hexc('#5e3420'), hexc('#7e4628')]
OIL = hexc('#24221e')
LINER = [hexc('#3a2a10'), hexc('#5a4216')]  # brass inside the bore, dark with oil
HOLE = (5.9, 10.1)  # the bore, just outside the 4 px shaft

# ---- where things are: (lo, hi) in the world as it stands for axis=z ----

DIRS = ('up', 'down', 'north', 'south', 'east', 'west')

# A mapping is ((world axis, scale, offset) for u, the same for v): u = scale * coordinate + offset.
TOP = ((0, 1, 0), (2, 1, 0))
END = ((0, 1, 0), (1, -1, 16))
SIDE = ((1, -1, 16), (2, 1, 0))
IRON_MAP = {'up': ('top', TOP), 'down': ('bottom', TOP), 'north': ('end', END), 'south': ('end', END),
            'east': ('side', SIDE), 'west': ('side', SIDE)}


def at(lo, hi, u0, v0, ua, va):
    """An atlas region whose corner is (u0, v0): ua and va are '+x', '-y' and so on, the world axis the
    region runs along and whether from the element's low or high end."""
    def one(spec, base):
        a, s = 'xyz'.index(spec[1]), 1 if spec[0] == '+' else -1
        return (a, s, base - lo[a]) if s > 0 else (a, s, base + hi[a])
    return one(ua, u0), one(va, v0)


# Brass atlas: the collar end on at (0..6, 10..16), its rim at row 6, the liner at (0..8, 0..6),
# the oil cup's lid at (8..10, 10..12), its sides at (10..12, 10..12) facing n/s and (12..14, 10..12) facing e/w.
RING = ((0, 1, -5), (1, -1, 21))
# Steel atlas: the head's end at (0..4, 0..4), its flats at (4..6, 0..4), the shank at (6..7, 0..2),
# a nut at (8..10, 0..2).

ELEMENTS = []  # (part, material, lo, hi, {world dir: (texture, mapping)}, cullface by world dir)


def add(part, mat, lo, hi, faces, cull=None):
    ELEMENTS.append((part, mat, lo, hi, faces, cull or {}))


def iron(part, lo, hi, skip=(), liner=(), cull=None):
    faces = {d: IRON_MAP[d] for d in DIRS if d not in skip}
    for d in liner:
        ua, va = {'up': ('+x', '+z'), 'down': ('+x', '+z'), 'east': ('+y', '+z'), 'west': ('+y', '+z')}[d]
        faces[d] = ('brass', at(lo, hi, 0, 0, ua, va))
    add(part, 'iron', lo, hi, faces, cull)


def build():
    a, b = HOLE
    iron('bed', (0, 0, 3), (16, 2, 13), cull={'down': True})
    iron('rail', (1, 2, 3), (15, 3, 5), skip=('down',))
    iron('rail', (1, 2, 11), (15, 3, 13), skip=('down',))
    iron('bracket', (13, 2, 5), (14, 7, 11), skip=('down',))
    # The housing: a foot on the slide, the body under the bore, walls either side, ears at the
    # parting line, the cap and its crown.
    iron('foot', (3, 2, 5), (13, 4, 11), skip=('down',))
    iron('body', (4, 4, 5), (12, a, 11), skip=('down',), liner=('up',))
    iron('body', (4, a, 5), (a, b, 11), skip=('up', 'down'), liner=('east',))
    iron('body', (b, a, 5), (12, b, 11), skip=('up', 'down'), liner=('west',))
    iron('ear', (3, 8, 5), (4, 10, 11), skip=('east',))
    iron('ear', (12, 8, 5), (13, 10, 11), skip=('west',))
    iron('cap', (4, b, 5), (12, 12, 11), liner=('down',))
    iron('crown', (5, 12, 5), (11, 13, 11), skip=('down',))
    # The brass bushing, 1 px proud of each end: a ring round the bore.
    for z0, z1, out in ((4, 5, 'north'), (11, 12, 'south')):
        pieces = (((5, 5), (11, a), 'down', 'up'), ((5, b), (11, 11), 'up', 'down'),
                  ((5, a), (a, b), 'west', 'east'), ((b, a), (11, b), 'east', 'west'))
        for (x0, y0), (x1, y1), rim, bore in pieces:
            lo, hi = (x0, y0, z0), (x1, y1, z1)
            ua = '+x' if rim in ('up', 'down') else '+y'
            add('collar', 'brass', lo, hi, {
                out: ('brass', RING),
                rim: ('brass', at(lo, hi, 0, 6, ua, '+z')),
                bore: ('brass', at(lo, hi, 0, 0, ua, '+z')),
            })
    # The oil cup on the crown.
    lo, hi = (7, 13, 7), (9, 15, 9)
    add('cup', 'brass', lo, hi, {
        'up': ('brass', at(lo, hi, 8, 10, '+x', '+z')),
        'north': ('brass', at(lo, hi, 10, 10, '+x', '-y')), 'south': ('brass', at(lo, hi, 10, 10, '+x', '-y')),
        'east': ('brass', at(lo, hi, 12, 10, '-y', '+z')), 'west': ('brass', at(lo, hi, 12, 10, '-y', '+z')),
    })
    # The cap bolts' nuts, on the ears.
    for x in (3, 12):
        lo, hi = (x, 10, 7), (x + 1, 11, 9)
        add('nut', 'steel', lo, hi, {
            'up': ('steel', at(lo, hi, 8, 0, '+x', '+z')),
            'north': ('steel', at(lo, hi, 8, 0, '+x', '-y')), 'south': ('steel', at(lo, hi, 8, 0, '+x', '-y')),
            'east' if x > 8 else 'west': ('steel', at(lo, hi, 8, 0, '-y', '+z')),
        })
    # The adjusting screw: a square shank from the body through the bracket, and its hex head.
    lo, hi = (12, 4, 7), (13, 6, 9)
    add('shank', 'steel', lo, hi, {
        'up': ('steel', at(lo, hi, 6, 0, '+x', '+z')), 'down': ('steel', at(lo, hi, 6, 0, '+x', '+z')),
        'north': ('steel', at(lo, hi, 6, 0, '+x', '-y')), 'south': ('steel', at(lo, hi, 6, 0, '+x', '-y')),
    })
    lo, hi = (14, 3, 6), (16, 7, 10)
    add('head', 'steel', lo, hi, {
        'east': ('steel', at(lo, hi, 0, 0, '-y', '+z')),
        'up': ('steel', at(lo, hi, 4, 0, '+x', '+z')), 'down': ('steel', at(lo, hi, 4, 0, '+x', '+z')),
        'north': ('steel', at(lo, hi, 4, 0, '+x', '-y')), 'south': ('steel', at(lo, hi, 4, 0, '+x', '-y')),
    }, cull={'east': True})


build()

# ---- the model: the world for axis=z turned back by the blockstate's x=90 ----

# A world direction and the model face that x=90 turns into it.
MODEL_FACE = {'up': 'south', 'down': 'north', 'north': 'up', 'south': 'down', 'east': 'east', 'west': 'west'}
# Where vanilla's default uv takes each corner from: (model axis, 0 from / 1 to) for u1, v1, u2, v2.
UV_FROM = {
    'down': ((0, 0), (2, 1), (0, 1), (2, 0)), 'up': ((0, 0), (2, 0), (0, 1), (2, 1)),
    'north': ((0, 1), (1, 1), (0, 0), (1, 0)), 'south': ((0, 0), (1, 1), (0, 1), (1, 0)),
    'west': ((2, 0), (1, 1), (2, 1), (1, 0)), 'east': ((2, 1), (1, 1), (2, 0), (1, 0)),
}


def to_model(lo, hi):
    """World (axis=z) box to the model's: x stays, the model's y is 16 - z, its z is y."""
    return (lo[0], 16 - hi[2], lo[1]), (hi[0], 16 - lo[2], hi[1])


def model_uv(face, mlo, mhi, mapping):
    """The uv for a model face so that, once turned, it reads the texture by the world mapping."""
    world_axis = {0: (0, lambda m: m), 1: (2, lambda m: 16 - m), 2: (1, lambda m: m)}
    out = []
    for i, (ma, end) in enumerate(UV_FROM[face]):
        wa, conv = world_axis[ma]
        axis, scale, offset = mapping[i % 2]
        assert axis == wa, (face, i, axis, wa)  # the texture runs along the face, not across it
        out.append(scale * conv((mlo, mhi)[end][ma]) + offset)
    return out


def num(v):
    v = round(v, 4)
    return int(v) if float(v).is_integer() else v


def model():
    elements = []
    for part, mat, lo, hi, faces, cull in ELEMENTS:
        mlo, mhi = to_model(lo, hi)
        mf = {}
        for d, (tex, mapping) in faces.items():
            f = MODEL_FACE[d]
            mf[f] = {'uv': [num(v) for v in model_uv(f, mlo, mhi, mapping)], 'texture': '#' + tex}
            if cull.get(d):
                mf[f]['cullface'] = f
        elements.append({'__comment': part, 'from': [num(v) for v in mlo], 'to': [num(v) for v in mhi], 'faces': mf})
    return {
        'parent': 'minecraft:block/block',
        'textures': {
            'particle': 'concord:block/take_up_end',
            'top': 'concord:block/take_up_top', 'end': 'concord:block/take_up_end',
            'side': 'concord:block/take_up_side', 'bottom': 'concord:block/take_up_bottom',
            'brass': 'concord:block/take_up_brass', 'steel': 'concord:block/take_up_steel',
        },
        'elements': elements,
    }


def dump(m):
    """JSON with each element on a few lines, like the kneading trough's."""
    lines = ['{', f'  "parent": "{m["parent"]}",',
             '  "textures": ' + json.dumps(m['textures'], indent=4).replace('\n}', '\n  }') + ',', '  "elements": [']
    for i, e in enumerate(m['elements']):
        faces = ',\n'.join(f'        "{k}": {json.dumps(v)}' for k, v in e['faces'].items())
        comma = ',' if i + 1 < len(m['elements']) else ''
        lines.append(f'    {{\n      "__comment": "{e["__comment"]}",\n      "from": {json.dumps(e["from"])}, '
                     f'"to": {json.dumps(e["to"])},\n      "faces": {{\n{faces}\n      }}\n    }}{comma}')
    lines += ['  ]', '}', '']
    return '\n'.join(lines)


# ---- the iron: what's nearest in each view, then shaded by part ----

def parts_seen(view):
    """A 16 x 16 grid of the iron part nearest the viewer, in the picture's own layout (rows down):
    'top' from above (x, z), 'end' from the north (x, 16 - y), 'side' from the west (z, 16 - y)."""
    grid = [[None] * N for _ in range(N)]
    for r in range(N):
        for c in range(N):
            p, q = c + 0.5, r + 0.5
            best = None
            for part, mat, lo, hi, faces, cull in ELEMENTS:
                if mat != 'iron':
                    continue
                if view == 'top':
                    inside, depth = lo[0] <= p < hi[0] and lo[2] <= q < hi[2], -hi[1]
                elif view == 'end':
                    inside, depth = lo[0] <= p < hi[0] and lo[1] <= 16 - q < hi[1], lo[2]
                else:
                    inside, depth = lo[2] <= p < hi[2] and lo[1] <= 16 - q < hi[1], lo[0]
                if inside and (best is None or depth < best[0]):
                    best = (depth, part)
            grid[r][c] = best[1] if best else None
    return grid


SAME = {'body': 'foot', 'crown': 'cap'}  # one casting each: no edge drawn between them


def cast(grid, seed, seams=()):
    """Cast iron over a grid of parts: mottled, each part's top and left edges lit, bottom and right in
    shadow. Seams: rows (in the picture) drawn dark where two castings meet."""
    rnd = random.Random(seed)
    img = Image.new('RGBA', (N, N))
    px = img.load()
    g = lambda r, c: SAME.get(grid[r][c], grid[r][c]) if 0 <= r < N and 0 <= c < N else None
    for r in range(N):
        for c in range(N):
            me = g(r, c)
            n = rnd.random()
            col = IRON[2] if n < 0.8 else IRON[1] if n < 0.97 else IRON[3]
            if me is not None:
                above, left = g(r - 1, c) != me, g(r, c - 1) != me
                if g(r + 1, c) != me or g(r, c + 1) != me:
                    col = IRON[1]
                if above or left:
                    col = IRON[4] if above and left else IRON[3]
            px[c, r] = col + (255,)
    for r, c0, c1 in seams:
        for c in range(c0, c1):
            px[c, r] = IRON[0] + (255,)
    return img, px


def dab(px, pts, cols, rnd):
    for c, r in pts:
        px[c, r] = rnd.choice(cols) + (255,)


def iron_top():
    """From above: the bed's slot along x between the rails, holding-down bolts at its corners, the
    cap's crown with oil wept round the cup."""
    grid = parts_seen('top')
    img, px = cast(grid, 51)
    rnd = random.Random(52)
    for c in list(range(0, 3)) + list(range(13, 16)):
        px[c, 7] = IRON[0] + (255,)  # the slot the housing's bolt slides in
        px[c, 8] = OIL + (255,)
    for c, r in ((0, 3), (15, 3), (0, 12), (15, 12)):
        px[c, r] = STEEL[2] + (255,)  # holding-down bolts
    dab(px, ((7, 9), (8, 9)), (IRON[1],), rnd)  # oil wept from the cup
    dab(px, ((0, 5), (15, 11)), RUST, rnd)
    return img


def iron_end():
    """Looking along the shaft: the bed and rails, the housing round its bushing with the parting line
    at the shaft's middle, the screw's bracket on the right. A little oil run down from the bore."""
    grid = parts_seen('end')
    img, px = cast(grid, 53, seams=((7, 3, 6), (7, 10, 13)))
    rnd = random.Random(54)
    dab(px, ((7, 11), (8, 11), (8, 12)), (OIL,), rnd)  # oil run down from the bore
    dab(px, ((2, 15), (12, 15)), RUST, rnd)
    return img


def iron_side():
    """Across the shaft (stored turned: u = 16 - y, v = z): the bed, the rails' ends, the housing with
    the parting line and its cap."""
    grid = parts_seen('side')
    img, px = cast(grid, 55, seams=((7, 5, 11),))
    rnd = random.Random(56)
    dab(px, ((4, 15), (11, 15)), RUST, rnd)
    return img.transpose(Image.TRANSPOSE)


def iron_bottom():
    rnd = random.Random(57)
    img = Image.new('RGBA', (N, N))
    for r in range(N):
        for c in range(N):
            n = rnd.random()
            img.putpixel((c, r), (IRON[1] if n < 0.85 else IRON[2] if n < 0.97 else IRON[0]) + (255,))
    return img


# ---- the small parts ----

def brass():
    rnd = random.Random(61)
    img = Image.new('RGBA', (N, N))
    px = img.load()
    for r in range(N):
        for c in range(N):
            px[c, r] = BRASS[2] + (255,)
    for r in range(6):  # the liner: dark, oiled, worn bright in streaks along the shaft
        for c in range(N):
            px[c, r] = (LINER[1] if rnd.random() < 0.6 else LINER[0]) + (255,)
    for c in range(N):  # the collar's rim
        px[c, 6] = BRASS[3 if rnd.random() < 0.6 else 2] + (255,)
    # The collar end on (x 5..11, y 11..5 at u 0..6, v 10..16): lit top and left, dark bottom and right.
    for r in range(6):
        for c in range(6):
            if 1 <= r <= 4 and 1 <= c <= 4:
                col = OIL  # behind the shaft, never seen
            elif r == 0 or c == 0:
                col = BRASS[4] if (r == 0 and c < 5) or (c == 0 and r < 5) else BRASS[2]
            else:
                col = BRASS[1]
            px[c, 10 + r] = col + (255,)
    px[0, 10] = BRASS[3] + (255,)
    # The oil cup: its lid, and its sides with the lid's rim on top.
    px[8, 10], px[9, 10], px[8, 11], px[9, 11] = [c + (255,) for c in (BRASS[4], BRASS[3], BRASS[3], BRASS[2])]
    for c in (10, 11):
        px[c, 10] = BRASS[1] + (255,)
        px[c, 11] = BRASS[3] + (255,)
    for r in (10, 11):
        px[12, r] = BRASS[1] + (255,)
        px[13, r] = BRASS[3] + (255,)
    return img


def steel():
    img = Image.new('RGBA', (N, N), STEEL[1] + (255,))
    px = img.load()
    # The head's end, a hex seen across its flats: corners cut, lit top left.
    head = ['.ab.',
            'abbc',
            'abcd',
            '.cd.']
    pal = {'a': STEEL[3], 'b': STEEL[2], 'c': STEEL[1], 'd': STEEL[0], '.': STEEL[0]}
    for r, row in enumerate(head):
        for c, ch in enumerate(row):
            px[c, r] = pal[ch] + (255,)
    # Its flats, 2 along the screw by 4 across: two facets, the upper lit, and a chamfer at the outer end.
    for r, col in enumerate((STEEL[3], STEEL[2], STEEL[2], STEEL[1])):
        px[4, r] = col + (255,)
        px[5, r] = STEEL[min(3, STEEL.index(col) + 1)] + (255,)
    # The square shank: a thread.
    px[6, 0], px[6, 1] = STEEL[2] + (255,), STEEL[0] + (255,)
    # A nut.
    px[8, 0], px[9, 0], px[8, 1], px[9, 1] = [c + (255,) for c in (STEEL[3], STEEL[2], STEEL[2], STEEL[1])]
    return img


# ---- the item icon: end on ----

# Looking along the shaft, a little bolder than the model: the cup on the crown, the cap, the bushing
# round the shaft's end, the ears at the parting line, the screw's head on its bracket, the bed.
ICON = [
    '......OybO......',
    '......OYBO......',
    '....OHHHHHHO....',
    '...OHHHHHHHiO...',
    '...OHyyyyyYdO...',
    '...OiywwwwBdO...',
    '...OiywWWkBdO...',
    '..OHiywWWkBdHO..',
    '..OdiykkkkBddO..',
    '...OiYBBBBBdOTT.',
    '...OiiiiiiidOsST',
    '...OiiiiiiidOStT',
    '..OOOOOOOOOOOTT.',
    'OHsHHHHHHHHHHsHO',
    'OiiiriiiiiiiiidO',
    'OOOOOOOOOOOOOOOO',
]


def icon():
    pal = {'O': IRON[0], 'H': IRON[3], 'i': IRON[2], 'd': IRON[1], 'r': RUST[1],
           'y': BRASS[4], 'Y': BRASS[3], 'b': BRASS[2], 'B': BRASS[1], 'n': BRASS[0],
           'w': WOOD[4], 'W': WOOD[3], 'k': WOOD[2],
           's': STEEL[3], 'S': STEEL[2], 't': STEEL[1], 'T': STEEL[0]}
    img = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for r, row in enumerate(ICON):
        assert len(row) == N, r
        for c, ch in enumerate(row):
            if ch != '.':
                img.putpixel((c, r), pal[ch] + (255,))
    return img


# ---- the sheet ----

def main(out):
    os.makedirs(out, exist_ok=True)
    tex = {'top': iron_top(), 'end': iron_end(), 'side': iron_side(), 'bottom': iron_bottom(),
           'brass': brass(), 'steel': steel()}
    for k, img in tex.items():
        img.save(os.path.join(out, f'take_up_{k}.png'))
    m = model()
    with open(os.path.join(out, 'take_up.json'), 'w', newline='\n') as fh:
        fh.write(dump(m))
    ic = icon()
    ic.save(os.path.join(out, 'take_up_item.png'))

    k = 8
    flat = list(tex.values()) + [ic]
    views = []
    try:
        from blocks import render_model
        oak = Image.new('RGBA', (N, N), (0xb0, 0x90, 0x5c, 255))  # stand-in for vanilla's stripped oak
        shaft = {'from': [6, 0, 6], 'to': [10, 16, 10],
                 'faces': {f: {'uv': [0, 0, 16, 16], 'texture': '#oak'} for f in DIRS}}
        with_shaft = dict(m, elements=m['elements'] + [shaft])
        tx = dict(tex, oak=oak)
        # As placed with axis=z (x=90): world views turned into the model's frame, shaded as they end up.
        turned = {'south': 1.0, 'north': 0.5, 'up': 0.8, 'down': 0.8, 'east': 0.6, 'west': 0.6}
        w2m = lambda v: (v[0], -v[2], v[1])
        for v in ((1, 1.1, -1), (-1.2, 0.7, 1), (0.3, 3.0, -0.4), (0.02, 0.05, -1), (1, 0.1, 0.05)):
            views.append(render_model(with_shaft, tx, w2m(v), 12, up=(0, 0, 1), shade=turned))
        views.append(render_model(m, tx, w2m((1, 1.1, -1)), 12, up=(0, 0, 1), shade=turned))  # without the shaft
        views.append(render_model(with_shaft, tx, (1, 1.1, -1), 8))  # axis=y, on the north wall
    except ImportError:
        pass
    row1 = 8 + len(flat) * (N * k + 8)
    row2 = 8 + sum(v.width + 8 for v in views)
    H = 8 + N * k + 8 + (max(v.height for v in views) + 8 if views else 0)
    sheet = Image.new('RGBA', (max(row1, row2), H), (0x8b, 0x8b, 0x8b, 255))
    x = 8
    for img in flat:
        sheet.alpha_composite(img.resize((N * k, N * k), Image.NEAREST), (x, 8))
        x += N * k + 8
    x = 8
    for v in views:
        sheet.alpha_composite(v, (x, 8 + N * k + 8))
        x += v.width + 8
    sheet.save(os.path.join(out, '_take_up.png'))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
