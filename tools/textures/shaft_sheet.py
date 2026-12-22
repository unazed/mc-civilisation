"""Two sheets and nothing else: the shafts with their grain a texel a pixel, and the icons that follow
vanilla's stick, tools, lead and clock. It draws no texture of its own; every model and icon on it is
asked of the script that writes it, so the sheets show what those scripts would write now.

python tools/textures/shaft_sheet.py <dir>   writes (needs numpy, git and the client jar)
  _shafts.png      before (the last commit) over after, along x, z and y: three shafts, a wall bearing,
                   a shaft, a gearbox, a cogwheel, a shaft, the water wheel's hub, a shaft; the joinery
                   tier and the pulleys along x; close up, two shafts meeting and one entering a bearing
  _last_icons.png  shaft, joinery shaft, prospector's pick, drive rope, wrench and pressure gauge: the
                   vanilla sprite each follows, before and after at 8x, then at 2x and 1x on a light, a
                   mid and a dark ground

The shaft's box is joinery.py's `axle`; kinetics.py, joinery.py, rope_drive.py and large_pulley.py
write the eleven models that have it.
"""
import io
import math
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gears  # noqa: E402
import joinery as jn  # noqa: E402
import kinetics as kn  # noqa: E402
import large_pulley as lp  # noqa: E402
import minerals  # noqa: E402
import pressure_gauge  # noqa: E402
import rope_drive as rd  # noqa: E402
import wrench  # noqa: E402

N = 16
AXES = (('x', lambda: jn.rotz(-math.pi / 2), (0.7, 0.8, -1)), ('z', lambda: jn.rotx(math.pi / 2), (1, 0.8, -0.7)),
        ('y', lambda: jn.roty(0), (1, 0.45, -0.8)))
PLAIN = ('shaft_rotor', 'shaft_rotor', 'shaft_rotor', 'wall_bearing', 'shaft_rotor', 'gearbox', 'cogwheel_rotor',
         'shaft_rotor', 'wheel_hub', 'shaft_rotor')
JOINERY = ('joinery_shaft_rotor', 'joinery_shaft_rotor', 'joinery_shaft_rotor', 'joinery_gearbox', 'joinery_cogwheel_rotor',
           'joinery_shaft_rotor', 'joinery_rope_pulley_rotor', 'joinery_shaft_rotor', 'shaft_rotor', 'rope_pulley_rotor',
           'shaft_rotor')


def models():
    """Every model with a shaft in it, as its script writes it now."""
    plain = {n: jn.plain_rotor(n) for n in ('cogwheel_rotor', 'large_cogwheel_rotor')}
    return {**kn.models(plain),
            'joinery_shaft_rotor': jn.shaft_model(),
            'joinery_cogwheel_rotor': jn.cog_model(jn.SMALL, plain['cogwheel_rotor'], 'joinery_cog_face'),
            'joinery_large_cogwheel_rotor': jn.cog_model(jn.LARGE, plain['large_cogwheel_rotor'], 'joinery_large_cog_face'),
            'joinery_rope_pulley_rotor': jn.pulley_model(),
            'rope_pulley_rotor': rd.rotor_model(),
            'large_rope_pulley_rotor': lp.rotor(False),
            'joinery_large_rope_pulley_rotor': lp.rotor(True)}


def run(src, names, A, start=0):
    """Models in a line along the axis A turns Y onto."""
    import numpy as np
    return [(src.model(n), src.T, tuple(A @ np.array((0, 16 * (start + i), 0))), A) for i, n in enumerate(names)]


def column(items, gap=10):
    im = Image.new('RGBA', (max(v.width for v in items), sum(v.height for v in items) + gap * (len(items) - 1)), (0, 0, 0, 0))
    y = 0
    for v in items:
        im.alpha_composite(v, (0, y))
        y += v.height + gap
    return im


def shafts(out, before, after):
    both = ((before, 'before'), (after, 'after'))
    what = 'three shafts, wall bearing, shaft, gearbox, cogwheel, shaft, hub, shaft'
    lines = {}
    for axis, turn, view in AXES:
        lines[axis] = [kn.label(kn.shot(run(src, PLAIN, turn()), turning=True, view=view, k=5), f'{word}, axis {axis}: {what}')
                       for src, word in both]
    A, view = AXES[0][1](), AXES[0][2]
    joinery = [kn.label(kn.shot(run(src, JOINERY, A), turning=True, view=view, k=5),
                        word + ': joinery shafts, gearbox, cogwheel, shaft, pulley, shaft; a plain pulley on plain shafts')
               for src, word in both]
    close = []
    for src, word in both:
        close.append(kn.row([
            kn.label(kn.shot(run(src, ('shaft_rotor', 'shaft_rotor', 'wall_bearing'), A), turning=True, view=(-0.5, 0.7, -1), k=12),
                     word + ': two shafts meeting, into a bearing'),
            kn.label(kn.shot(run(src, ('shaft_rotor',), A), turning=True, view=(-1, 0.5, -0.6), k=14), word + ': the end'),
            kn.label(kn.shot(run(src, ('joinery_shaft_rotor', 'joinery_shaft_rotor'), A), turning=True, view=(-0.5, 0.7, -1), k=12),
                     word + ': joinery'),
            kn.label(kn.shot(run(src, ('large_rope_pulley_rotor',), A), turning=True, view=(-0.5, 0.7, -1), k=5), word + ': large pulley'),
        ], gap=16))
    rows = [kn.row(lines['x'], gap=24), kn.row(lines['z'], gap=24), kn.row(joinery, gap=24),
            kn.row(lines['y'] + [column(close, gap=24)], gap=24)]
    kn.stack(rows, os.path.join(out, '_shafts.png'))


def old_icon(name):
    return Image.open(io.BytesIO(kn.git_bytes(f'src/main/resources/assets/concord/textures/item/{name}.png'))).convert('RGBA')


def new_icons():
    c = minerals.Canvas()
    minerals.t_prospectors_pick(c)
    return {'shaft': gears.shaft(), 'joinery_shaft': jn.shaft_icon(), 'prospectors_pick': c.image(),
            'drive_rope': rd.coil_icon(), 'wrench': wrench.wrench(), 'pressure_gauge': pressure_gauge.gauge()}


FOLLOWS = {'shaft': ('stick',), 'joinery_shaft': ('stick',), 'prospectors_pick': ('iron_pickaxe',), 'drive_rope': ('lead',),
           'wrench': ('iron_hoe', 'iron_sword'), 'pressure_gauge': ('clock_00',)}
GROUNDS = ((0xc6, 0xc6, 0xc6, 255), (0x8b, 0x8b, 0x8b, 255), (0x28, 0x28, 0x2c, 255))


def icons(out):
    jar = kn.vanilla_jar()
    made = new_icons()
    rows = []
    for name, img in made.items():
        beside = [kn.vanilla_png(jar, 'item/' + n) for n in FOLLOWS[name]] if jar else []
        line = [('mc ' + n, v) for n, v in zip(FOLLOWS[name], beside)] + [('before', old_icon(name)), ('after', img)]
        if name == 'pressure_gauge':
            line.append(('tachometer', kn.tachometer()))
        tiles = [kn.label(kn.big(v, 8), t) for t, v in line]
        for ground in GROUNDS:
            small = Image.new('RGBA', (len(line) * 36, 36 + 4 + 20), (0, 0, 0, 0))
            for i, (_, v) in enumerate(line):
                small.paste(Image.new('RGBA', (34, 34), ground), (i * 36, 0))
                small.alpha_composite(kn.big(v, 2), (i * 36 + 1, 1))
                small.paste(Image.new('RGBA', (18, 18), ground), (i * 36, 40))
                small.alpha_composite(v, (i * 36 + 1, 41))
            tiles.append(small)
        rows.append(kn.label(kn.row(tiles, gap=12), name))
    kn.stack(rows, os.path.join(out, '_last_icons.png'))


def main(out):
    os.makedirs(out, exist_ok=True)
    icons(out)
    shafts(out, kn.Source(), kn.Source({}, models()))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
