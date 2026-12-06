"""Charcoal burning: the clamp's stake (the collier's motty peg) and the charred stack a log becomes.

python tools/textures/charcoal.py <dir>   writes
  clamp_stake_side.png, clamp_stake_side_lit.png     (textures/block: the post's four sides)
  clamp_stake_ends.png, clamp_stake_ends_lit.png     (textures/block: its top and foot, and the lashing)
  charred_stack.png, charred_stack_top.png           (textures/block: a cube_column)
  models/block/clamp_stake.json, clamp_stake_lit.json, charred_stack.json
  models/item/clamp_stake.json (the charred stack has no item)
  blockstates/clamp_stake.json, charred_stack.json
  _charcoal.png                                      (8x sheet, ray traced; needs numpy)
The folders under <dir> mirror assets/concord, so copy each into place.

The stake is a 4 x 4 post the block's height ([6, 0, 6] to [10, 16, 10]) of rough barked pole, its foot
charred, with two lashings of hemp 0.5 px proud ([5.5, y, 5.5] to [10.5, y + 2, 10.5]). Lit, the post is
blackened and its foot and top glow through cracks. The side texture is four 4 px strips, one a face
(north, east, south, west), so the bark runs on round the corners; its rows are heights (16 - y).
The ends texture is an atlas (see ENDS).

The charred stack is a log's worth of charcoal still holding the wood's shape: black, cracked across
the grain into small blocks whose top edges catch a silver lip, and on its ends two rings split by
radial checks. Lit from the top left.
"""
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402
import forestry  # noqa: E402  the tracer, the vanilla texture reader, the json writer
from blocks import N, R, hexc, FLAME, LODGE_BARK, LODGE_WOOD  # noqa: E402
from rope_drive import HEMP  # noqa: E402

# Charcoal: near black, a touch warm (as vanilla's charcoal is), dark to light; then the silver sheen on its broken edges.
CHAR = R('#0d0b0b', '#181514', '#221e1c', '#2d2826', '#3b3532')
SILVER = R('#55565e', '#7c7e88', '#a6a8b2')
# Burnt hemp, for the lit stake's lashings.
SCORCHED = R('#141012', '#241c18', '#3a2e24')


def img_from(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


# ---- the charred stack ----

# Bands along the grain: (first column, width), and the gaps between cracks across each (summing to 16).
BANDS = [(0, 4, (5, 6, 5)), (4, 3, (6, 4, 6)), (7, 5, (4, 7, 5)), (12, 4, (5, 5, 6))]


def charred_side(seed=71):
    """The log's side: bands along the grain, split by fissures, each cracked across into blocks 4 to 7
    px tall. A crack is a dark groove; the block below it catches the light on its top edge (silver at
    the left, where the light comes from). Faint grain runs down the blocks. Tiles both ways (each
    band's cracks wrap at 16)."""
    rnd = random.Random(seed)
    px = [[CHAR[2]] * N for _ in range(N)]
    for x in range(N):  # the grain: streaks a few px long, lighter and darker, down every column
        y = rnd.randrange(N)
        for _ in range(4):
            n, c = rnd.randint(2, 6), CHAR[rnd.choice((1, 3, 3, 4))]
            for i in range(n):
                px[(y + i) % N][x] = c
            y += n + rnd.randint(1, 3)
    for x0, w, gaps in BANDS:
        start = rnd.randrange(16)
        rows, y = [], start
        for g in gaps:
            rows.append(y % N)
            y += g
        xr = x0 + w - 1  # the fissure along the grain at the band's right edge, open most of the way
        for yy in range(N):
            if rnd.random() < 0.85:
                px[yy][xr] = CHAR[0]
        for cy in rows:
            # a check across: from the fissure most of the way over, not always to the band's edge
            reach = w - 1 if rnd.random() < 0.5 else w - 2
            for k in range(reach + 1):
                x = xr - k
                px[cy][x] = CHAR[0]
                below = (cy + 1) % N
                if x != xr:
                    px[below][x] = SILVER[0] if k >= reach - 1 else CHAR[4]
    for _ in range(3):  # a few glints on the lips, as charcoal has
        x, y = rnd.randrange(N), rnd.randrange(N)
        if px[y][x] == SILVER[0]:
            px[y][x] = SILVER[1]
    return img_from(px)


SPLITS = (0.6, 2.2, 3.7, 5.1)  # the end's radial checks, as angles
RINGS = (2.7, 4.9)  # the end's two rings standing proud, as radii
RING_SHADE = hexc('#4a4541')  # a ring's side away from the light


def charred_end(seed=72):
    """The log's end: two rings standing proud round a black heart (their top left halves silver, the
    rest grey), the wood between them near black, split by four radial checks from the heart to the
    bark, and the charred bark round the edge with the corners beyond it."""
    rnd = random.Random(seed)
    px = [[CHAR[2]] * N for _ in range(N)]
    for y in range(N):
        for x in range(N):
            dx, dy = x + 0.5 - 8, y + 0.5 - 8
            a = math.atan2(dy, dx)
            r = math.hypot(dx, dy) + 0.2 * math.sin(a * 3 + 0.7)
            lit = dx + dy < -0.5
            if r > 7.3:  # the bark: rough and dark
                c = CHAR[0] if rnd.random() < 0.5 else CHAR[1]
            elif r > 6.5:  # the bark's inner edge, lit on the top left
                c = CHAR[4] if lit else CHAR[1]
            elif any(abs(r - R) < 0.5 for R in RINGS):
                c = SILVER[0] if lit else RING_SHADE
            elif any(-1.1 < r - R < -0.5 for R in RINGS):  # the soft wood inside each ring, sunk
                c = CHAR[0]
            elif r < 1.2:
                c = CHAR[0]
            else:
                c = CHAR[1] if rnd.random() < 0.75 else CHAR[2]
            px[y][x] = c
    for s in SPLITS:  # radial checks, from beside the heart to the bark
        for t in range(3, 15):
            rr = t * 0.5
            if rr > 7.0:
                continue
            x, y = int(8 + rr * math.cos(s)), int(8 + rr * math.sin(s))
            px[y][x] = CHAR[0]
    px[6][6] = SILVER[1]  # a glint on the lit side of the heart
    return img_from(px)


# ---- the stake ----

FACES = ('north', 'east', 'south', 'west')
BANDS_Y = (4.5, 12)  # the lashings' bottoms; each 2 px tall
# The ends atlas: name -> (u, v, width, height)
ENDS = {
    'lash_side': (0, 0, 16, 2),  # the lashing seen from the side, rows its two turns (u from 0 to 15 used)
    'lash_ledge': (0, 2, 5, 5),  # the lashing from above or below (only its 0.5 px rim shows)
    'top': (6, 3, 4, 4),         # the post's top
    'foot': (11, 3, 4, 4),       # the post's foot
}


def stake_side(lit, seed=81):
    """Four 4 px strips, a face each. Unlit: grey-brown bark in furrows along the pole, the left column
    of each face lit and the right in shade, the foot charred black (ragged, 3 to 4 px up) with a
    silver check or two. Lit: char all over, and ember cracks across the grain at the foot and top."""
    rnd = random.Random(seed + (100 if lit else 0))
    px = [[CHAR[2]] * N for _ in range(N)]
    char_top = [rnd.choice((11, 12, 12, 13)) for _ in range(N)]  # the row the char starts, per column
    for x in range(N):
        k = x % 4  # across the face: 0 lit edge, 3 shaded edge
        furrow = rnd.random() < 0.35
        for y in range(N):
            if not lit and y < char_top[x]:
                if k == 0:
                    c = LODGE_BARK[3] if rnd.random() < 0.7 else LODGE_BARK[2]
                elif k == 3:
                    c = LODGE_BARK[1] if rnd.random() < 0.75 else LODGE_BARK[0]
                else:
                    c = LODGE_BARK[2] if rnd.random() < 0.7 else LODGE_BARK[rnd.choice((1, 3))]
                if furrow and (y + x * 3) % 5 < 3 and k in (1, 2):
                    c = LODGE_BARK[1]
            else:
                c = CHAR[3] if k == 0 else CHAR[1] if k == 3 else CHAR[2]
                if rnd.random() < 0.2:
                    c = CHAR[rnd.choice((1, 2, 3))]
            px[y][x] = c
        if not lit and char_top[x] > 0:  # scorched brown where the char gives way to bark
            y = char_top[x] - 1
            px[y][x] = LODGE_BARK[1] if k != 3 else LODGE_BARK[0]
    # a knot on two faces
    for x, y in ((5, 8), (13, 6)):
        if not lit:
            px[y][x] = LODGE_BARK[0]
            px[y - 1][x] = LODGE_BARK[3]
    if not lit:
        for x, y in ((1, 14), (10, 13), (6, 15)):  # checks in the charred foot
            px[y][x] = CHAR[0]
            px[y + 1 if y < 15 else y - 1][x] = SILVER[0]
        return img_from(px)
    # lit: checks across the grain all the way up, a dim lip under each
    for x in range(N):
        for y in range(rnd.randrange(3), N, rnd.choice((3, 4))):
            if rnd.random() < 0.45:
                px[y][x] = CHAR[0]
                if y + 1 < N:
                    px[y + 1][x] = SILVER[0] if x % 4 == 0 else CHAR[4]
    # ember cracks across the grain: (face, row, first column in the face, length). Hottest at the foot,
    # where the clamp burns; a few at the top. Each a hot core with a dim end; the glow under it.
    cracks = [(0, 14, 0, 3), (0, 12, 2, 2), (0, 1, 1, 2), (1, 13, 1, 3), (1, 2, 0, 2),
              (2, 15, 0, 2), (2, 12, 1, 3), (2, 0, 2, 2), (3, 14, 1, 3), (3, 1, 0, 2)]
    for face, y, x0, n in cracks:
        for i in range(n):
            x = face * 4 + x0 + i
            end = i == n - 1
            px[y][x] = FLAME[3] if end else FLAME[5] if y >= 12 else FLAME[4]
        x = face * 4 + x0
        if y + 1 < N:
            px[y + 1][x] = FLAME[2]
    return img_from(px)


def stake_ends(lit, seed=82):
    """The atlas in ENDS: hemp lashing turns (scorched when lit), the post's top cut by an axe (pale
    wood, rings round a dark heart, lit top left; when lit black with a glowing ring), its charred foot."""
    rnd = random.Random(seed)
    px = [[CHAR[1]] * N for _ in range(N)]
    rope = SCORCHED if lit else HEMP[1:4]
    # lashing side: two turns, each a row; strands slant, the top turn lit
    u, v, w, h = ENDS['lash_side']
    for y in range(h):
        for x in range(w):
            strand = (x + y * 2) % 3
            c = rope[2] if strand == 0 else rope[1] if strand == 1 else rope[0]
            if y == 0 and strand != 2:
                c = rope[2] if not lit else rope[1]
            if not lit and y == 0 and strand == 0:
                c = HEMP[4]
            px[v + y][u + x] = c
    if lit:
        for x in (3, 9, 13):
            px[1][x] = FLAME[3]
        px[0][6] = FLAME[2]
    u, v, w, h = ENDS['lash_ledge']
    for y in range(h):
        for x in range(w):
            px[v + y][u + x] = rope[2] if x + y < 4 else rope[1]
    # the top
    u, v, w, h = ENDS['top']
    if lit:
        top = [[CHAR[1], CHAR[2], CHAR[2], CHAR[1]],
               [CHAR[2], FLAME[3], FLAME[4], CHAR[1]],
               [CHAR[1], FLAME[4], FLAME[5], FLAME[2]],
               [CHAR[0], CHAR[1], FLAME[2], CHAR[0]]]
    else:
        W = LODGE_WOOD
        top = [[LODGE_BARK[3], LODGE_BARK[3], LODGE_BARK[2], LODGE_BARK[2]],
               [LODGE_BARK[3], W[3], W[2], LODGE_BARK[1]],
               [LODGE_BARK[2], W[2], W[0], LODGE_BARK[1]],
               [LODGE_BARK[1], LODGE_BARK[1], LODGE_BARK[0], LODGE_BARK[0]]]
    for y in range(h):
        for x in range(w):
            px[v + y][u + x] = top[y][x]
    u, v, w, h = ENDS['foot']
    for y in range(h):
        for x in range(w):
            px[v + y][u + x] = CHAR[2] if (x + y) % 3 else CHAR[0]
    return img_from(px)


# ---- models ----

def stake_model(lit):
    sfx = '_lit' if lit else ''
    side, ends = f'concord:block/clamp_stake_side{sfx}', f'concord:block/clamp_stake_ends{sfx}'
    faces = {f: {'uv': [4 * j, 0, 4 * j + 4, 16], 'texture': '#side'} for j, f in enumerate(FACES)}
    tu, tv, tw, th = ENDS['top']
    fu, fv, fw, fh = ENDS['foot']
    faces['up'] = {'uv': [tu, tv, tu + tw, tv + th], 'texture': '#ends'}
    faces['down'] = {'uv': [fu, fv, fu + fw, fv + fh], 'texture': '#ends', 'cullface': 'down'}
    els = [{'from': [6, 0, 6], 'to': [10, 16, 10], 'faces': faces}]
    lu, lv, lw, lh = ENDS['lash_side']
    gu, gv, gw, gh = ENDS['lash_ledge']
    for i, y in enumerate(BANDS_Y):
        f = {s: {'uv': [(j * 5) % 15, lv, (j * 5) % 15 + 5, lv + lh], 'texture': '#ends'} for j, s in enumerate(FACES, i)}
        f['up'] = {'uv': [gu, gv, gu + gw, gv + gh], 'texture': '#ends'}
        f['down'] = {'uv': [gu, gv, gu + gw, gv + gh], 'texture': '#ends'}
        els.append({'from': [5.5, y, 5.5], 'to': [10.5, y + 2, 10.5], 'faces': f})
    return {'parent': 'minecraft:block/block',
            'textures': {'particle': side, 'side': side, 'ends': ends},
            'elements': els}


def check(models, made):
    """Every uv inside its texture; the side strips and the atlas regions don't overlap."""
    for key, m in models.items():
        for e in m['elements']:
            for face in e['faces'].values():
                u1, v1, u2, v2 = face['uv']
                assert 0 <= min(u1, u2) and max(u1, u2) <= 16 and 0 <= min(v1, v2) and max(v1, v2) <= 16, (key, face)
    taken = set()
    for name, (u, v, w, h) in ENDS.items():
        cells = {(u + x, v + y) for x in range(w) for y in range(h)}
        assert not cells & taken, name
        taken |= cells
    for name in ('charred_stack', 'charred_stack_top', 'clamp_stake_side', 'clamp_stake_side_lit'):
        assert made[name].size == (N, N)


# ---- the preview ----

GUI = {'rotation': [30, 225, 0], 'translation': [0, 0, 0], 'scale': [0.8, 0.8, 0.8]}


def label(im, text, at):
    ImageDraw.Draw(im).text(at, text, fill=(230, 230, 230))


def preview(path, models, made):
    tex = forestry.textures(made)
    cube = forestry.cube_model
    stack = cube('concord:block/charred_stack', 'concord:block/charred_stack_top')
    oak = cube('minecraft:block/oak_log', 'minecraft:block/oak_log_top')
    coal = cube('minecraft:block/coal_block', 'minecraft:block/coal_block')
    basalt = cube('minecraft:block/basalt_side', 'minecraft:block/basalt_top')
    bg = (46, 46, 52, 255)
    pad, k = 10, 8
    flats = ['clamp_stake_side', 'clamp_stake_side_lit', 'clamp_stake_ends', 'clamp_stake_ends_lit',
             'charred_stack', 'charred_stack_top']
    flat_imgs = [made[n].resize((N * k, N * k), Image.NEAREST) for n in flats]
    stakes = [forestry.trace([(models['clamp_stake'], tex, (0, 0, 0), None)], k=k),
              forestry.trace([(models['clamp_stake_lit'], tex, (0, 0, 0), None)], k=k),
              forestry.trace([(models['clamp_stake_lit'], tex, (0, 0, 0), None)], view=(-1, 0.6, 1), k=k)]
    # contrast: an oak log, a charred stack, a coal block, basalt; and vanilla's charcoal item
    cubes = [forestry.trace([(m, tex, (0, 0, 0), None)], k=k) for m in (oak, stack, coal, basalt)]
    charcoal = tex('minecraft:item/charcoal').resize((N * k, N * k), Image.NEAREST)
    # a cut through a clamp: charred stacks two high round a lit stake, an oak log at the end
    scene = []
    for z in range(3):
        for y in range(2):
            for x in range(2):
                if (x, z) == (1, 1):
                    continue
                scene.append((stack, tex, (x * 16, y * 16, z * 16), None))
    scene.append((models['clamp_stake_lit'], tex, (16, 0, 16), None))
    scene.append((models['clamp_stake_lit'], tex, (16, 16, 16), None))
    scene.append((oak, tex, (16, 0, 48), None))
    scene.append((coal, tex, (0, 0, 48), None))
    clamp = forestry.trace(scene, view=(1, 0.9, -0.6), k=5)
    # side by side from the side a little higher, to check the stake's scale and the stack's tiling
    row = [(oak, (0, 0, 0)), (stack, (0, 0, -16)), (stack, (0, 16, -16)), (stack, (0, 0, -32)),
           (models['clamp_stake'], (0, 0, -48)), (models['clamp_stake_lit'], (0, 0, -64)),
           (coal, (0, 0, -80)), (basalt, (0, 0, -96))]
    line = forestry.trace([(m, tex, off, None) for m, off in row], view=(1, 0.45, -0.2), k=5)
    W = max(pad + len(flat_imgs) * (N * k + pad),
            pad + sum(s.width + pad for s in stakes) + sum(c.width + pad for c in cubes) + N * k + pad,
            pad + clamp.width + pad + line.width + pad)
    H = pad + 14 + N * k + pad + 14 + max(c.height for c in cubes + stakes) + pad + 14 + max(clamp.height, line.height) + pad
    im = Image.new('RGBA', (W, H), bg)
    y = pad
    label(im, 'stake side, side lit, ends, ends lit; charred_stack side, top', (pad, y))
    y += 14
    for i, f in enumerate(flat_imgs):
        im.paste(f, (pad + i * (N * k + pad), y))
    y += N * k + pad
    label(im, 'stake, lit, lit from behind | oak log, charred stack, coal block, basalt, charcoal', (pad, y))
    y += 14
    x = pad
    for c in stakes + cubes:
        im.alpha_composite(c, (x, y))
        x += c.width + pad
    im.alpha_composite(charcoal, (x, y + 20))
    y += max(c.height for c in cubes + stakes) + pad
    label(im, 'a clamp cut open (lit stake, an oak log and a coal block at the end) | in a line', (pad, y))
    y += 14
    im.alpha_composite(clamp, (pad, y))
    im.alpha_composite(line, (pad + clamp.width + pad, y))
    im.save(path)


# ---- main ----

def main(out):
    tb = os.path.join(out, 'textures', 'block')
    mb = os.path.join(out, 'models', 'block')
    mi = os.path.join(out, 'models', 'item')
    bs = os.path.join(out, 'blockstates')
    for d in (tb, mb, mi, bs):
        os.makedirs(d, exist_ok=True)
    made = {
        'clamp_stake_side': stake_side(False), 'clamp_stake_side_lit': stake_side(True),
        'clamp_stake_ends': stake_ends(False), 'clamp_stake_ends_lit': stake_ends(True),
        'charred_stack': charred_side(), 'charred_stack_top': charred_end(),
    }
    for name, img in made.items():
        img.save(os.path.join(tb, f'{name}.png'))
    models = {'clamp_stake': stake_model(False), 'clamp_stake_lit': stake_model(True)}
    check(models, made)
    files = {
        os.path.join(mb, 'clamp_stake.json'): models['clamp_stake'],
        os.path.join(mb, 'clamp_stake_lit.json'): models['clamp_stake_lit'],
        os.path.join(mi, 'clamp_stake.json'): {'parent': 'concord:block/clamp_stake', 'display': {'gui': GUI}},
        os.path.join(bs, 'clamp_stake.json'): {'variants': {
            'lit=false': {'model': 'concord:block/clamp_stake'},
            'lit=true': {'model': 'concord:block/clamp_stake_lit'}}},
        os.path.join(mb, 'charred_stack.json'): {'parent': 'minecraft:block/cube_column', 'textures': {
            'end': 'concord:block/charred_stack_top', 'side': 'concord:block/charred_stack'}},
        # yields only changes what breaking it gives, not its look
        os.path.join(bs, 'charred_stack.json'): {'variants': {
            'yields=false': {'model': 'concord:block/charred_stack'},
            'yields=true': {'model': 'concord:block/charred_stack'}}},
    }
    for p, obj in files.items():
        with open(p, 'w', newline='\n') as fh:
            fh.write(forestry.dump(obj))
    preview(os.path.join(out, '_charcoal.png'), models, made)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
