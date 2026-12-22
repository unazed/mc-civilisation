"""Concord blower textures: a fan blower, a round iron scroll casing between wooden cheeks.

python tools/textures/blower.py <dir> writes blower_<front|back|west|east|top|bottom>.png and the sheet
_blower.png (8x): the six faces, a cube from the front and one from behind, and the block set against a
wall of vanilla bricks.

The block faces north: the nozzle (a square iron outlet) is the north face, the shaft's socket the south
(BlowerBlock.axle: driven from behind only). West and east are seen from outside, so the nozzle end is on
the left of west and on the right of east; the hand's crank is on the west. The top's upper edge is north.
Light from the top left on every face. The model is a plain cube, by hand; the blockstate turns north to
`facing`.
"""
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import blocks  # noqa: E402  the wood ramps and the cube preview
import pen  # noqa: E402  the vanilla texture reader
from blocks import DARKWOOD, N, WOOD  # noqa: E402
from pump import BORE, IRON  # noqa: E402  cast iron, as the pump's
from pump import WOOD as SHAFT  # noqa: E402  the shaft's end in its socket

VOID = (20, 15, 12)  # the shade inside an open frame

FACES = ('front', 'back', 'west', 'east', 'top', 'bottom')


class T(blocks.Tex):
    """A face. With mirror set, everything is drawn flipped left to right, but still lit from the left."""

    def __init__(self, mirror=False, bg=VOID):
        super().__init__()
        self.mirror = mirror
        self.px = [[bg] * N for _ in range(N)]

    def X(self, x):
        return N - 1 - x if self.mirror else x

    def dot(self, x, y, c):
        self.set(self.X(x), y, c)

    def span(self, x0, x1):
        a, b = self.X(x0), self.X(x1)
        return min(a, b), max(a, b)

    def fill(self, x0, y0, x1, y1, c):
        a, b = self.span(x0, x1)
        for y in range(y0, y1 + 1):
            for x in range(a, b + 1):
                self.set(x, y, c)

    def box(self, x0, y0, x1, y1, ramp, lo=0, mid=2, hi=3):
        """A raised block: lit along its top and left, dark along its bottom and right."""
        a, b = self.span(x0, x1)
        for y in range(y0, y1 + 1):
            for x in range(a, b + 1):
                c = ramp[mid]
                if y == y1 or x == b:
                    c = ramp[lo]
                if y == y0 or x == a:
                    c = ramp[hi]
                self.set(x, y, c)

    def wood(self, x0, y0, x1, y1, ramp, seed, vertical=False, h=4):
        """Boards h px wide, a dark joint between them, a little grain."""
        rnd = random.Random(seed)
        a, b = self.span(x0, x1)
        for y in range(y0, y1 + 1):
            for x in range(a, b + 1):
                i = (x - a) if vertical else (y - y0)
                c = ramp[2] if rnd.random() < 0.7 else ramp[rnd.choice((1, 3))]
                if i % h == h - 1:
                    c = ramp[0]
                elif i % h == 0:
                    c = ramp[3]
                self.set(x, y, c)

    def round(self, cx, cy, r, shade, r0=0.0):
        """A disc or ring; shade(d, lit) gives the colour, lit from -1 (in shadow) to 1 (toward the light)."""
        cx = N - 1 - cx if self.mirror else cx
        for y in range(N):
            for x in range(N):
                dx, dy = x - cx, y - cy
                d = math.hypot(dx, dy)
                if r0 <= d <= r:
                    c = shade(d, -(dx + dy) / (d * 1.414) if d else 0)
                    if c:
                        self.set(x, y, c)


def socket(t, cx=7.5, cy=7.5):
    """The shaft's socket, as on the pump: a dark seat, a bright iron collar, the shaft's end in it."""
    t.round(cx, cy, 3.8, lambda d, lit: IRON[0])
    t.round(cx, cy, 3.2, lambda d, lit: IRON[4] if lit > -0.3 else IRON[3], 2.4)
    t.round(cx, cy, 2.4, lambda d, lit: SHAFT[1])
    t.round(cx, cy, 1.2, lambda d, lit: SHAFT[2])
    t.set(7, 7, SHAFT[0])
    t.set(8, 8, SHAFT[0])


def rivets(t, pts, ramp=IRON):
    for x, y in pts:
        t.dot(x, y, ramp[4])
        t.dot(x, y + 1, ramp[0])


def boards_bottom(seed):
    t = T()
    t.wood(0, 0, 15, 15, DARKWOOD, seed)
    for i in range(N):
        t.set(i, 0, DARKWOOD[3])
        t.set(0, i, DARKWOOD[3])
        t.set(i, 15, DARKWOOD[0])
        t.set(15, i, DARKWOOD[0])
    return t


# ---- the faces ----

DRUM = (2, 3, 2, 2, 1, 1, 1, 1, 1, 1, 0, 0)  # the casing edge on, a tone a row


def base(t):
    t.box(0, 12, 15, 15, DARKWOOD, 0, 2, 4)
    t.fill(1, 13, 14, 13, DARKWOOD[3])


def drum(t):
    """The casing seen edge on between its two cheeks."""
    for y in range(12):
        t.fill(2, y, 13, y, IRON[DRUM[y]])
    for x0 in (0, 14):  # the cheeks edge on
        t.box(x0, 0, x0 + 1, 11, WOOD, 0, 2, 4)
    base(t)


def front():
    t = T()
    drum(t)
    t.box(3, 3, 12, 11, IRON, 0, 3, 4)  # the outlet's flange
    t.fill(5, 5, 10, 9, BORE)
    t.fill(5, 9, 10, 9, IRON[1])  # the far lip
    t.fill(10, 5, 10, 9, IRON[1])
    rivets(t, [(4, 4), (11, 4), (4, 9), (11, 9)])
    return t


def back():
    t = T()
    drum(t)
    t.box(3, 3, 12, 11, IRON, 0, 2, 3)  # the gear case the shaft comes into
    rivets(t, [(4, 4), (11, 4)])
    socket(t)
    return t


def side(mirror, crank):
    t = T(mirror)
    t.wood(0, 0, 15, 11, DARKWOOD, 22, vertical=True)
    t.box(0, 7, 9, 11, IRON, 0, 2, 3)  # the outlet duct, off the bottom of the scroll toward the nozzle
    t.box(0, 6, 1, 11, IRON, 0, 3, 4)  # its flange
    cx, cy = 8.5, 5.5
    for y in range(12):
        for x in range(N):
            dx, dy = x - cx, y - cy
            d = math.hypot(dx, dy)
            turn = (math.degrees(math.atan2(dy, dx)) - 180) % 360  # from the tongue, over the top, round to the duct
            r = 4.5 + 1.6 * min(1.0, turn / 270)  # a scroll: it widens toward its outlet
            if d > r:
                continue
            lit = -((-dx if mirror else dx) + dy) / (d * 1.414) if d else 0
            c = IRON[2]
            if d > r - 1.1:
                c = IRON[4] if lit > 0.3 else IRON[0] if lit < -0.3 else IRON[3] if lit > 0 else IRON[1]
            if y == 11 and x < 9:
                c = IRON[0]
            t.dot(x, y, c)
    t.round(8.5, 5.5, 3.4, lambda d, lit: IRON[4] if lit < -0.3 else IRON[1] if lit > 0.3 else None, 2.6)  # the eye's lip
    t.round(8.5, 5.5, 2.6, lambda d, lit: BORE)  # the eye, where the air goes in
    t.fill(8, 5, 9, 6, IRON[4])  # the hub
    t.dot(9, 6, IRON[2])
    if crank:
        for x, y in ((10, 7), (11, 8), (12, 9)):  # the crank, down and back from the hub
            t.dot(x, y, IRON[4])
            t.dot(x, y + 1, BORE)
        t.fill(13, 9, 14, 11, WOOD[4])  # its grip
        t.fill(14, 10, 14, 11, WOOD[2])
    base(t)
    return t


def top():
    t = T()
    tones = (1, 2, 2, 3, 3, 3, 4, 3, 3, 3, 2, 2, 2, 1, 1, 0)  # the casing's crown, across the block
    for y in range(N):
        t.fill(2, y, 13, y, IRON[tones[y]])
        t.set(2, y, IRON[1])
        t.set(13, y, IRON[0])
    t.fill(5, 0, 10, 2, IRON[2])  # the duct's top, running out to the nozzle
    t.fill(5, 0, 10, 0, IRON[4])
    t.fill(5, 3, 10, 3, IRON[0])
    t.box(4, 5, 11, 12, IRON, 0, 2, 4)  # an inspection lid over the fan, a rivet in each corner
    rivets(t, [(5, 6), (10, 6), (5, 10), (10, 10)])
    t.fill(7, 8, 8, 8, IRON[4])  # a lifting handle
    t.fill(7, 9, 8, 9, IRON[0])
    rivets(t, [(3, 2), (12, 2), (3, 13), (12, 13)])  # the casing's seam to the cheeks
    for x0 in (0, 14):  # the cheeks' top edges
        t.box(x0, 0, x0 + 1, 15, WOOD, 0, 2, 4)
    return t


def bottom():
    t = boards_bottom(23)
    for y0 in (2, 11):  # two skids
        t.box(0, y0, 15, y0 + 2, DARKWOOD, 0, 3, 4)
    return t


def faces():
    return {'front': front(), 'back': back(), 'west': side(False, True), 'east': side(True, False),
            'top': top(), 'bottom': bottom()}


# ---- the sheet ----

def scene(cubes, a=3):
    """Cubes on a grid seen from the south east: (x, y, z, top, south, east)."""
    dx = a * 0.866
    spots = []
    for x, y, z, top, south, east in sorted(cubes, key=lambda c: (c[0] + c[2], c[1])):
        spots.append(((x - z) * 16 * dx, (x + z) * 8 * a - y * 16 * a, blocks.iso(top, south, east, a)))
    x0, y0 = min(s[0] for s in spots), min(s[1] for s in spots)
    w = max(s[0] + s[2].width for s in spots) - x0
    h = max(s[1] + s[2].height for s in spots) - y0
    out = Image.new('RGBA', (int(w) + 1, int(h) + 1), (0, 0, 0, 0))
    for sx, sy, cube in spots:
        out.alpha_composite(cube, (int(round(sx - x0)), int(round(sy - y0))))
    return out


def sheet(tx, k=8):
    """The sheet: its faces at 8x and 2x, two cubes, and the block at a brick wall."""
    pad = 12
    bricks = pen.vanilla('bricks') or boards_bottom(1).image()
    front_cube = blocks.iso(tx['top'].rotate(180), tx['front'], tx['west'], 6)
    back_cube = blocks.iso(tx['top'], tx['back'], tx['east'], 6)
    wall = [(x, y, 0, bricks, bricks, bricks) for x in range(3) for y in range(2)]
    floor = pen.vanilla('stone') or bricks
    wall += [(x, -1, z, floor, floor, floor) for x in range(3) for z in range(2)]
    at_wall = scene(wall + [(1, 0, 1, tx['top'], tx['back'], tx['east'])], 3)
    w = pad + len(FACES) * (N * k + pad) + front_cube.width + pad + back_cube.width + pad + at_wall.width + pad
    h = 20 + max(N * k + 14 + N * 2 + pad, front_cube.height, at_wall.height) + pad
    im = Image.new('RGBA', (w, h), (46, 46, 52, 255))
    d = ImageDraw.Draw(im)
    d.text((pad, 4), 'blower', fill=(240, 240, 240))
    x = pad
    for name in FACES:
        im.paste(tx[name].resize((N * k, N * k), Image.NEAREST), (x, 20))
        d.text((x, 22 + N * k), name, fill=(170, 170, 176))
        im.paste(tx[name].resize((N * 2, N * 2), Image.NEAREST), (x + 48, 22 + N * k))
        im.paste(tx[name], (x + 88, 22 + N * k))
        x += N * k + pad
    for cube, label in ((front_cube, 'front and west'), (back_cube, 'back and east'), (at_wall, 'against bricks')):
        im.alpha_composite(cube, (x, 20))
        d.text((x, 4), label, fill=(170, 170, 176))
        x += cube.width + pad
    return im


def check(tx):
    """Nothing green or orange: those mean inlet and outlet. The nozzle and the socket tell apart."""
    for name, img in tx.items():
        assert img.size == (N, N), name
        for r, g, b, a in img.getdata():
            assert a == 255, f'{name} has a hole'
            assert not (g > r + 12 and g > b), f'{name} has green'
            assert not (r > 200 and 90 < g < 150 and b < 70), f'{name} has orange'
    assert tx['front'].tobytes() != tx['back'].tobytes()
    assert tx['west'].tobytes() != tx['east'].tobytes()


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    tx = {name: t.image() for name, t in faces().items()}
    check(tx)
    for name, img in tx.items():
        img.save(os.path.join(out, f'blower_{name}.png'))
    im = sheet(tx)
    im.save(os.path.join(out, '_blower.png'))
    print('wrote', os.path.join(out, '_blower.png'), im.size)
