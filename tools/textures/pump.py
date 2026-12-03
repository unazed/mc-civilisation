"""Concord pump textures: an iron body whose faces say which way the water goes.

python tools/textures/pump.py <dir> writes pump_outlet.png (arrows out of its flange), pump_inlet.png (arrows
into it), pump_side.png and pump_axle.png (an arrow from inlet to outlet, pointing right; the axle one round
its shaft's socket), their _up turns, and _pump.png at 8x. Inlet green, outlet orange, as on the tank's
chart. Copy the PNGs into src/main/resources/assets/concord/textures/block.
"""
import os, sys
from PIL import Image

N = 16


def hexc(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


IRON = [hexc(c) for c in ('#2c2c30', '#4a4a52', '#5a5a62', '#74747e', '#8a8a94')]
BRASS = [hexc(c) for c in ('#4a3410', '#7a5a1e', '#a8822e', '#cfa84a')]
WOOD = [hexc(c) for c in ('#1e140c', '#32231a', '#56402c')]
BORE = hexc('#101014')
IN, OUT = hexc('#8fd08f'), hexc('#f0a060')
IN_D, OUT_D = hexc('#4e8a4e'), hexc('#a85e2a')


def plate():
    """A cast iron plate: dark rim, a lit top-left edge, a rivet in each corner."""
    px = [[IRON[2]] * N for _ in range(N)]
    for i in range(N):
        px[0][i] = px[i][0] = IRON[3]
        px[N - 1][i] = px[i][N - 1] = IRON[0]
    for i in range(1, N - 1):
        px[1][i] = px[i][1] = IRON[2]
        px[N - 2][i] = px[i][N - 2] = IRON[1]
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        px[y][x] = IRON[4]
        px[y + 1][x] = IRON[0] if y + 1 < N - 1 else px[y + 1][x]
    return px


def disc(px, r, c, r0=0.0):
    for y in range(N):
        for x in range(N):
            d = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            if r0 <= d <= r:
                px[y][x] = c


def turn(pts, quarter):
    """Points drawn for 'up', turned by quarters clockwise about the middle."""
    out = []
    for x, y in pts:
        for _ in range(quarter):
            x, y = 15 - y, x
        out.append((x, y))
    return out


def end(outward):
    """A flanged port with four arrows: out of it, or into it."""
    px = plate()
    disc(px, 4.3, BRASS[1])
    disc(px, 3.6, BRASS[3], 2.6)
    disc(px, 2.6, BRASS[0])
    disc(px, 1.9, BORE)
    c, d = (OUT, OUT_D) if outward else (IN, IN_D)
    # Above the flange, rows 1 to 3: a triangle with its point away from the middle, or towards it.
    tip, base = (1, 3) if outward else (3, 1)
    tri = [(7, tip), (8, tip), (6, 2), (7, 2), (8, 2), (9, 2), (5, base), (6, base), (7, base), (8, base), (9, base), (10, base)]
    if not outward:
        tri = [(7, 3), (8, 3), (6, 2), (7, 2), (8, 2), (9, 2), (5, 1), (6, 1), (7, 1), (8, 1), (9, 1), (10, 1)]
    for q in range(4):
        for x, y in turn(tri, q):
            px[y][x] = c
        for x, y in turn([(5, base), (10, base)], q):
            px[y][x] = d
    return px


def arrow(px, y, x0, x1, thick=2):
    """An arrow pointing right along a row: green at its tail, orange at its head."""
    mid = (x0 + x1) // 2
    for x in range(x0, x1 - 2):
        for k in range(thick):
            px[y + k][x] = IN if x < mid else OUT
    head = x1 - 3
    for i, half in enumerate((2, 1, 0)):
        for k in range(-half, half + thick):
            px[y + k][head + i] = OUT
    px[y][x0] = IN_D
    px[y + thick - 1][x0] = IN_D


def side():
    px = plate()
    arrow(px, 7, 3, 14)
    return px


def axle():
    """The shaft's socket, with the flow's arrow above and below it."""
    px = plate()
    disc(px, 3.8, IRON[0])
    disc(px, 3.2, IRON[4], 2.4)
    disc(px, 2.4, WOOD[1])
    disc(px, 1.2, WOOD[2])
    px[7][7] = px[8][8] = WOOD[0]
    for y in (2, 12):
        arrow(px, y, 5, 12, 1)
        px[y + 1][5] = IRON[2]
    return px


def image(px):
    im = Image.new('RGBA', (N, N))
    for y in range(N):
        for x in range(N):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else '.'
    os.makedirs(out, exist_ok=True)
    tex = {'pump_outlet': image(end(True)), 'pump_inlet': image(end(False)), 'pump_side': image(side()), 'pump_axle': image(axle())}
    tex['pump_side_up'] = tex['pump_side'].rotate(90)
    tex['pump_axle_up'] = tex['pump_axle'].rotate(90)
    for name, im in tex.items():
        im.save(os.path.join(out, name + '.png'))
    k = 8
    sheet = Image.new('RGBA', (len(tex) * (N * k + 8) + 8, N * k + 16), (40, 40, 44, 255))
    for i, im in enumerate(tex.values()):
        sheet.paste(im.resize((N * k, N * k), Image.NEAREST), (8 + i * (N * k + 8), 8))
    sheet.save(os.path.join(out, '_pump.png'))
