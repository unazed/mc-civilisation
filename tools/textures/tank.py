"""Concord tank: a sectional cast iron tank, open topped, whose blocks join into one vessel.

python tools/textures/tank.py <dir> writes, under <dir>:
- textures/block/tank/{side,top,bottom}_<mask>.png: 48 faces, one per face kind and per set of framed edges.
  The mask is four 0/1 digits for the texture's top, right, bottom and left edges, 1 where the vessel stops
  there and the face gets its frame. Sides: cast iron plate, an angle iron up each outer corner, a lipped rim
  along the top, a foot along the bottom; joined edges carry a faint bolted seam (on the left and top only,
  so each joint has one). Top: a rim round the outer edges, the inside walls dropping into the dark.
  Bottom: plate in a plain band.
- models/block/tank.json: a lone tank as a cube (the item's model, and the particle).
- models/block/tank/{side,top,bottom}_<mask>.json: one face each. Sides are the north face, turned by y.
- blockstates/tank.json: multipart, one entry per face and mask, on the face's own direction false and
  each of its four edge directions false where framed, true where joined.
- _tank.png: the faces at 4x and traced renders of a lone tank, a column of three, a 2 x 2 x 2, a
  3 x 3 x 2, and a box beside a lone tank, from above and from below.
Copy textures/, models/ and blockstates/ into src/main/resources/assets/concord. The block's state is
vanilla's six booleans (north, south, east, west, up, down): true where the same vessel carries on.

check() walks all 64 states through the written blockstate and models: each outer face gets exactly one
part, and the edges that show a frame are exactly the directions that are false. It also asserts every
pixel depends only on the edges near it, so a joined edge flows into its neighbour.
"""
import json
import os
import random
import re
import sys

from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from pump import IRON, hexc  # noqa: E402  the shared cast iron ramp

N = 16
EDGES = 't', 'r', 'b', 'l'
MASKS = [''.join(str((m >> (3 - i)) & 1) for i in range(4)) for m in range(16)]  # '0000' .. '1111'
KINDS = 'side', 'top', 'bottom'
DEPTH = 4  # how far in from an edge its frame (or seam) can reach

PLATE = IRON[2]
INSIDE = [hexc(c) for c in ('#121216', '#17171c', '#1c1c22')]  # the tarred inside, in the dark
BOLTS = (4, 12)  # along every band and seam, 8 apart across the joins


def mix(a, b, t):
    return tuple(int(p + (q - p) * t) for p, q in zip(a, b))


def grid(c=None):
    return [[c] * N for _ in range(N)]


def framed(mask):
    return {e for e, d in zip(EDGES, mask) if d == '1'}


# ---- the plate ----

def plate(seed):
    """Cast iron plate: the middle of the ramp with a sparse mottle, a few pits. Tiles both ways."""
    rnd = random.Random(seed)
    px = grid()
    for y in range(N):
        for x in range(N):
            r = rnd.random()
            c = PLATE
            if r < 0.14:
                c = mix(PLATE, IRON[1], 0.35)
            elif r < 0.22:
                c = mix(PLATE, IRON[3], 0.3)
            elif r < 0.24:
                c = mix(PLATE, IRON[1], 0.75)
            px[y][x] = c
    return px


def seams(px, joined):
    """A faint lap where the plate meets the next block's: a line one step darker, two bolts. Only on the
    left and top, so the block to the right or below draws the joint, not both."""
    if 'l' in joined:
        for y in range(N):
            px[y][0] = mix(px[y][0], IRON[1], 0.45)
        for y in BOLTS:
            px[y][1] = mix(PLATE, IRON[4], 0.55)
            px[y + 1][1] = mix(PLATE, IRON[1], 0.5)
    if 't' in joined:
        for x in range(N):
            px[0][x] = mix(px[0][x], IRON[1], 0.45)
        for x in BOLTS:
            px[1][x] = mix(PLATE, IRON[4], 0.55)
            px[2][x] = mix(PLATE, IRON[1], 0.5)


# ---- sides ----

def side(mask):
    """A wall face. The rim (top) and foot (bottom) run the whole width; the corner angles run under them."""
    f = framed(mask)
    px = plate(11)
    seams(px, set(EDGES) - f)
    # The angles stand proud: lit on their left edge, a shadow cast onto the plate right of the left one.
    if 'l' in f:
        for y in range(N):
            px[y][0], px[y][1] = IRON[4], IRON[3]
            px[y][2] = mix(px[y][2], IRON[0], 0.45)
        for y in BOLTS:
            px[y][1] = IRON[4]
            px[y + 1][1] = IRON[1]
    if 'r' in f:
        for y in range(N):
            px[y][13] = mix(px[y][13], IRON[4], 0.35)
            px[y][14], px[y][15] = IRON[3], IRON[1]
        for y in BOLTS:
            px[y][14] = IRON[4]
            px[y + 1][14] = IRON[1]
    # The foot: a flange along the bottom, its top edge catching the light.
    if 'b' in f:
        for x in range(N):
            px[13][x] = mix(px[13][x], IRON[0], 0.3)
            px[14][x], px[15][x] = IRON[3], IRON[1]
        for x in BOLTS:
            px[14][x] = IRON[4]
            px[15][x] = IRON[0]
    # The rim: a heavy lip round the open top, its shadow under it.
    if 't' in f:
        for x in range(N):
            px[0][x], px[1][x] = IRON[4], IRON[3]
            px[2][x] = mix(px[2][x], IRON[0], 0.5)
        for x in BOLTS:
            px[1][x] = IRON[4]
            px[2][x] = IRON[0]
    # Where an angle meets the rim or foot it stops under it; its own lit edge runs to the lip.
    if 't' in f and 'l' in f:
        px[2][0], px[2][1] = IRON[3], mix(IRON[3], IRON[1], 0.5)
    if 't' in f and 'r' in f:
        px[2][14], px[2][15] = mix(IRON[3], IRON[1], 0.5), IRON[1]
    return px


# ---- the top ----

def top(mask):
    """Looking down into the tank. A framed edge is the rim (2 px, one tone, bolts), then 2 px of inside
    wall: the walls on the top and left (north and west) edges face away from the light, those on the
    bottom and right catch it. Joined edges are open water, dark to the edge."""
    f = framed(mask)
    rnd = random.Random(21)
    px = grid()
    for y in range(N):
        for x in range(N):
            r = rnd.random()
            px[y][x] = INSIDE[1] if r < 0.6 else INSIDE[0] if r < 0.85 else INSIDE[2]
    # Distance in from each framed edge; the nearest decides the pixel.
    wall = {'t': (IRON[1], mix(IRON[0], INSIDE[2], 0.4)), 'l': (IRON[1], mix(IRON[0], INSIDE[2], 0.4)),
            'b': (IRON[2], mix(IRON[1], IRON[0], 0.4)), 'r': (IRON[2], mix(IRON[1], IRON[0], 0.4))}
    for y in range(N):
        for x in range(N):
            dist = {'t': y, 'b': N - 1 - y, 'l': x, 'r': N - 1 - x}
            near = sorted((dist[e], EDGES.index(e), e) for e in f)
            if not near:
                continue
            d, _, e = near[0]
            if d < 2:
                along = x if e in 'tb' else y
                px[y][x] = IRON[4] if d == 0 and along % 8 == 4 else IRON[3]
            elif d < 4:
                # Two walls meeting in a corner: the dark one wins, the corner is in its shadow.
                ties = [n[2] for n in near if n[0] == d]
                e = 't' if 't' in ties else 'l' if 'l' in ties else e
                px[y][x] = wall[e][d - 2]
    return px


# ---- the bottom ----

def bottom(mask):
    """The underside: plate with its seams, a plain band round the outer edges."""
    f = framed(mask)
    px = plate(31)
    seams(px, set(EDGES) - f)
    for y in range(N):
        for x in range(N):
            dist = {'t': y, 'b': N - 1 - y, 'l': x, 'r': N - 1 - x}
            d = min((dist[e] for e in f), default=N)
            if d == 0:
                px[y][x] = IRON[1]
            elif d == 1:
                px[y][x] = IRON[3]
            elif d == 2:
                px[y][x] = mix(px[y][x], IRON[0], 0.35)
    return px


DRAW = {'side': side, 'top': top, 'bottom': bottom}


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


# ---- models and blockstate ----

# Each face model's own face, and how its texture's edges sit in the model before any turn. Read off
# vanilla's FaceInfo: north's u runs east to west, up's v north to south, down's v south to north.
FACE = {'side': 'north', 'top': 'up', 'bottom': 'down'}
SIDE_EDGES = {'side': {'t': 'up', 'r': 'west', 'b': 'down', 'l': 'east'},
              'top': {'t': 'north', 'r': 'east', 'b': 'south', 'l': 'west'},
              'bottom': {'t': 'south', 'r': 'east', 'b': 'north', 'l': 'west'}}
TURN = ['north', 'east', 'south', 'west']  # y 90 takes each to the next


def turned(d, y):
    return TURN[(TURN.index(d) + y // 90) % 4] if d in TURN else d


def face_model(kind, mask):
    tex = f'concord:block/tank/{kind}_{mask}'
    f = FACE[kind]
    return {'parent': 'minecraft:block/block',
            'textures': {'face': tex, 'particle': 'concord:block/tank/side_1111'},
            'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16],
                          'faces': {f: {'uv': [0, 0, 16, 16], 'texture': '#face', 'cullface': f}}}]}


def lone_model():
    return {'parent': 'minecraft:block/cube_bottom_top',
            'textures': {'top': 'concord:block/tank/top_1111', 'bottom': 'concord:block/tank/bottom_1111',
                         'side': 'concord:block/tank/side_1111', 'particle': 'concord:block/tank/side_1111'}}


def blockstate():
    parts = []
    for kind in KINDS:
        turns = (0, 90, 180, 270) if kind == 'side' else (0,)
        for y in turns:
            for mask in MASKS:
                when = {turned(FACE[kind], y): 'false'}
                for e, bit in zip(EDGES, mask):
                    when[turned(SIDE_EDGES[kind][e], y)] = 'false' if bit == '1' else 'true'
                apply = {'model': f'concord:block/tank/{kind}_{mask}'}
                if y:
                    apply['y'] = y
                parts.append({'when': when, 'apply': apply})
    return {'multipart': parts}


# ---- geometry, worked out from the face's corners, independent of the tables above ----

def face_point(face, u, v):
    """Where texel corner (u, v) of a full face with uv [0, 0, 16, 16] sits in the block, from vanilla's
    FaceInfo (u0 v0 at its first vertex)."""
    if face == 'north':
        return 16 - u, 16 - v, 0
    if face == 'south':
        return u, 16 - v, 16
    if face == 'west':
        return 0, 16 - v, u
    if face == 'east':
        return 16, 16 - v, 16 - u
    if face == 'up':
        return u, 16, v
    return u, 0, 16 - v


def turn_point(p, y):
    """A point turned about the block's middle as a blockstate's y does: north goes east."""
    x, h, z = p
    for _ in range(y // 90):
        x, z = 16 - z, x
    return x, h, z


DIRS = {'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0),
        'up': (0, 1, 0), 'down': (0, -1, 0)}


def toward(p, centre):
    d = [a - b for a, b in zip(p, centre)]
    i = max(range(3), key=lambda k: abs(d[k]))
    v = [0, 0, 0]
    v[i] = 1 if d[i] > 0 else -1
    return next(k for k, w in DIRS.items() if list(w) == v)


def resolve(state, bs, models):
    """The faces a state draws: {world direction: [(texture image key, model face, y)]}."""
    out = {}
    for part in bs['multipart']:
        if all(state[k] == (v == 'true') for k, v in part['when'].items()):
            m = models[part['apply']['model']]
            y = part['apply'].get('y', 0)
            for face, spec in m['elements'][0]['faces'].items():
                centre = turn_point(face_point(face, 8, 8), y)
                world = toward(centre, (8, 8, 8))
                tex = m['textures'][spec['texture'][1:]]
                out.setdefault(world, []).append((tex, face, y))
    return out


def edge_framed(img, edge, plain):
    """Whether a texture shows a frame on an edge: its outermost line differs from the joined texture's,
    away from the corners."""
    for i in range(DEPTH, N - DEPTH):
        x, y = {'t': (i, 0), 'b': (i, N - 1), 'l': (0, i), 'r': (N - 1, i)}[edge]
        if img.getpixel((x, y)) != plain.getpixel((x, y)):
            return True
    return False


def check(tex, bs, models):
    # Every pixel depends only on the edges within DEPTH of it, so joined edges meet their neighbours.
    for kind in KINDS:
        for mask in MASKS:
            img = tex[f'{kind}_{mask}']
            for y in range(N):
                for x in range(N):
                    near = {'t': y, 'b': N - 1 - y, 'l': x, 'r': N - 1 - x}
                    m = ''.join(b if near[e] < DEPTH else '0' for e, b in zip(EDGES, mask))
                    assert img.getpixel((x, y)) == tex[f'{kind}_{m}'].getpixel((x, y)), (kind, mask, x, y)
    # All 64 states through the blockstate: each outer face one part, framed exactly where the vessel stops.
    names = list(DIRS)
    for s in range(64):
        state = {d: bool(s >> i & 1) for i, d in enumerate(names)}
        drawn = resolve(state, bs, models)
        for d in names:
            if state[d]:
                assert d not in drawn, (state, d, 'inner face drawn')
                continue
            assert len(drawn.get(d, [])) == 1, (state, d, drawn.get(d))
            key, face, yrot = drawn[d][0]
            name = key.split('/')[-1]
            kind = name.split('_')[0]
            img, plain = tex[name], tex[f'{kind}_0000']
            for e, (u, v) in {'t': (8, 0), 'r': (16, 8), 'b': (8, 16), 'l': (0, 8)}.items():
                centre = turn_point(face_point(face, 8, 8), yrot)
                world = toward(turn_point(face_point(face, u, v), yrot), centre)
                assert edge_framed(img, e, plain) == (not state[world]), (state, d, name, e, world)
        assert set(drawn) <= {d for d in names if not state[d]}


# ---- the preview ----

SHADE = {'up': 1.0, 'down': 0.5, 'north': 0.8, 'south': 0.8, 'east': 0.6, 'west': 0.6}


def states(cells):
    """Each block's state for a set of vessels: true toward a block of the same vessel."""
    out = {}
    for vessel in cells:
        for c in vessel:
            out[c] = {d: tuple(a + b for a, b in zip(c, v)) in vessel for d, v in DIRS.items()}
    return out


def render(cells, tex, bs, models, yaw, pitch, s=4):
    """An orthographic trace of tanks placed as blocks: cells is a list of vessels, each a set of (x, y, z).
    Faces against any block are culled, as cullface does."""
    import math
    allc = {c for v in cells for c in v}
    st = states(cells)
    cy, sy_ = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    cp, sp = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))

    def proj(p):
        x, y, z = p
        rx = x * cy - z * sy_
        rz = x * sy_ + z * cy
        ry = y * cp - rz * sp
        depth = y * sp + rz * cp
        return rx * s, -ry * s, depth

    quads = []
    for c, state in st.items():
        drawn = resolve(state, bs, models)
        for d, lst in drawn.items():
            n = DIRS[d]
            if tuple(a + b for a, b in zip(c, n)) in allc:
                continue
            key, face, yrot = lst[0]
            img = tex[key.split('/')[-1]]
            for v in range(N):
                for u in range(N):
                    corners = [turn_point(face_point(face, u + du, v + dv), yrot)
                               for du, dv in ((0, 0), (1, 0), (1, 1), (0, 1))]
                    pts = [proj((c[0] * 16 + p[0], c[1] * 16 + p[1], c[2] * 16 + p[2])) for p in corners]
                    col = img.getpixel((u, v))
                    k = SHADE[d]
                    quads.append((sum(p[2] for p in pts) / 4, [(p[0], p[1]) for p in pts],
                                  tuple(int(ch * k) for ch in col[:3]), n))
    # Keep only faces turned toward the viewer: the one whose normal points along -depth.
    keep = []
    for depth, pts, col, n in quads:
        (x0, y0), (x1, y1), (x2, y2) = pts[0], pts[1], pts[2]
        if (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0) < 0:
            keep.append((depth, pts, col))
    xs = [p[0] for q in keep for p in q[1]]
    ys = [p[1] for q in keep for p in q[1]]
    ox, oy = -min(xs) + 2, -min(ys) + 2
    out = Image.new('RGBA', (int(max(xs) + ox) + 3, int(max(ys) + oy) + 3), (0, 0, 0, 0))
    dr = ImageDraw.Draw(out)
    for depth, pts, col in sorted(keep, key=lambda q: -q[0]):
        dr.polygon([(x + ox, y + oy) for x, y in pts], fill=col + (255,))
    return out


def box(x0, y0, z0, w, h, d):
    return {(x, y, z) for x in range(x0, x0 + w) for y in range(y0, y0 + h) for z in range(z0, z0 + d)}


def preview(tex, bs, models, path):
    pad, k = 10, 4
    rows = [[tex[f'{kind}_{m}'] for m in MASKS] for kind in KINDS]
    W = pad + 16 * (N * k + pad)
    scenes = [[box(0, 0, 0, 1, 1, 1)], [box(0, 0, 0, 1, 3, 1)], [box(0, 0, 0, 2, 2, 2)], [box(0, 0, 0, 3, 2, 3)],
              [box(0, 0, 0, 2, 2, 2), box(2, 0, 1, 1, 1, 1)]]
    views = [render(sc, tex, bs, models, 225, -30) for sc in scenes]
    under = [render(sc, tex, bs, models, 45, 30) for sc in scenes]
    rh1 = max(v.height for v in views)
    rh2 = max(v.height for v in under)
    W = max(W, pad + sum(v.width + pad for v in views))
    H = pad + 3 * (N * k + pad) + rh1 + pad + rh2 + pad
    sheet = Image.new('RGBA', (W, H), (46, 46, 52, 255))
    for j, row in enumerate(rows):
        for i, im in enumerate(row):
            sheet.alpha_composite(im.resize((N * k, N * k), Image.NEAREST), (pad + i * (N * k + pad), pad + j * (N * k + pad)))
    y = pad + 3 * (N * k + pad)
    for line, h in ((views, rh1), (under, rh2)):
        x = pad
        for v in line:
            sheet.alpha_composite(v, (x, y + h - v.height))
            x += v.width + pad
        y += h + pad
    sheet.save(path)


def write(path, obj):
    """JSON as the other models are laid out: indented, with lists of numbers kept on one line."""
    text = json.dumps(obj, indent=2)
    text = re.sub(r'\[\s*([-\d.,\s]+?)\s*\]', lambda m: '[' + ' '.join(m.group(1).split()) + ']', text)
    with open(path, 'w', newline='\n') as fh:
        fh.write(text + '\n')


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    tex = {f'{kind}_{m}': image(DRAW[kind](m)) for kind in KINDS for m in MASKS}
    models = {f'concord:block/tank/{kind}_{m}': face_model(kind, m) for kind in KINDS for m in MASKS}
    bs = blockstate()
    check(tex, bs, models)
    for sub in ('textures/block/tank', 'models/block/tank', 'blockstates'):
        os.makedirs(os.path.join(out, sub), exist_ok=True)
    for name, im in tex.items():
        im.save(os.path.join(out, 'textures/block/tank', name + '.png'))
    for name, m in models.items():
        write(os.path.join(out, 'models/block/tank', name.split('/')[-1] + '.json'), m)
    write(os.path.join(out, 'models/block/tank.json'), lone_model())
    # The blockstate a part a line.
    with open(os.path.join(out, 'blockstates/tank.json'), 'w', newline='\n') as fh:
        lines = [json.dumps(p) for p in bs['multipart']]
        fh.write('{"multipart": [\n  ' + ',\n  '.join(lines) + '\n]}\n')
    preview(tex, bs, models, os.path.join(out, '_tank.png'))
