"""Every liquid pipe's files, from the one table in sim/flows/PipeMaterial.java.

python tools/textures/pipes.py        (from the repo root; writes into src/main/resources, and can be run again)
python tools/textures/pipes.py <dir>  writes the same files under <dir> instead (assets/concord and data, as
                                      under src/main/resources), to look at or compare before copying in

For each material's bores it writes the blockstate, the models (models/block/pipes: a core, an arm, a
spout, and the item), the loot table, the mining tag and the name; and for the reducer the same. The
valve is flues.py's (an iron body two pixels wider than the pipe, and a handwheel on a stem that stands
lower as it shuts): one set of models a width and its textures (textures/block/valve), written here. A
pipe's width in pixels is `across` below, the same table as PipeBlock.across.

Textures (16 x 16): block/pipe_<material>.png, a plain noisy metal from a five-step ramp (a bored log
wears vanilla's oak log). The three metals' icons (item/pig_iron, wrought_iron, lead_ingot) are drawn by
ingots.py, as vanilla's ingot; only their item models are written here.
"""
import collections
import json
import os
import random
import re
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import flues  # noqa: E402  the valve

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, 'src', 'main', 'resources')  # the tags and names are read from here
RES = sys.argv[1] if __name__ == '__main__' and len(sys.argv) > 1 else SRC  # and everything written here
ASSETS = os.path.join(RES, 'assets', 'concord')
JAVA = os.path.join(ROOT, 'src', 'main', 'java', 'dev', 'concord', 'sim', 'flows', 'PipeMaterial.java')

LEGACY = {('wrought_iron', 25): 'pipe_small', ('wrought_iron', 50): 'pipe_medium', ('cast_iron', 100): 'pipe_large'}
NAMES = {'log': 'Bored-Log Pipe', 'lead': 'Lead Pipe', 'wrought_iron': 'Wrought-Iron Pipe', 'cast_iron': 'Cast-Iron Main', 'copper': 'Copper Pipe'}


def hexc(c):
    return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5))


RAMPS = {
    'wrought_iron': [hexc(c) for c in ('#22252c', '#30343d', '#3d424d', '#4a505c', '#5e6574')],
    'cast_iron': [hexc(c) for c in ('#19191c', '#242428', '#303034', '#3c3c42', '#4c4c54')],
    'lead': [hexc(c) for c in ('#4a4f58', '#5e646e', '#737a85', '#8b929d', '#a4abb5')],
    'copper': [hexc(c) for c in ('#6e3a1e', '#8f4f2a', '#b06a3a', '#c9834c', '#e0a06a')],
}
INGOTS = ('pig_iron', 'wrought_iron', 'lead_ingot')  # their icons are ingots.py's; the models are written here


def materials():
    """(key, stem, [bores mm]) for each constant of the enum, in its order."""
    out = []
    for m in re.finditer(r'^\s+[A-Z_]+\("(\w+)", "(\w+)", "[^"]+", (.*)\)[,;]\s*$', open(JAVA, encoding='utf-8').read(), re.M):
        nums = [n.strip() for n in m.group(3).split(',')]
        out.append((m.group(1), m.group(2), [int(n) for n in nums[6:]]))
    assert len(out) == 5, out
    return out


def across(key, mm):
    px = 2 if mm <= 15 else 3 if mm <= 25 else 3.5 if mm <= 40 else 4 if mm <= 50 else 5 if mm <= 80 else 6 if mm <= 100 \
        else 7.5 if mm <= 150 else 9 if mm <= 200 else 11
    return px + 2 if key == 'log' else px


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.write(json.dumps(data, indent=2, ensure_ascii=False) + '\n')


def box(lo, hi, faces='north south east west up down'):
    return {'from': lo, 'to': hi, 'faces': {f: {'texture': '#t'} for f in faces.split()}}


def model(texture, elements, item=False):
    m = collections.OrderedDict(parent='minecraft:block/block', textures={'particle': texture, 't': texture})
    if item:
        m['display'] = {'gui': {'rotation': [30, 225, 0], 'translation': [0, 0, 0], 'scale': [0.625, 0.625, 0.625]}}
    m['elements'] = elements
    return m


def tag(w):
    return str(w).replace('.', '_')


def parts(name, texture, w, core=None):
    """A pipe's models: its core (a cube its width, or wider for a fitting), an arm to the north, a spout, its item."""
    lo, hi = 8 - w / 2, 8 + w / 2
    c = core or w
    clo, chi = 8 - c / 2, 8 + c / 2
    d = os.path.join(ASSETS, 'models', 'block', 'pipes')
    write(os.path.join(d, name + '_core.json'), model(texture, [box([clo, clo, clo], [chi, chi, chi])]))
    write(os.path.join(d, name + '_arm.json'), model(texture, [box([lo, lo, 0], [hi, hi, clo], 'north east west up down')]))
    write(os.path.join(d, name + '_spout.json'), model(texture, [
        box([lo, lo, -3], [hi, lo + 1, 0]), box([lo, lo + 1, -3], [lo + 1, 8, 0]), box([hi - 1, lo + 1, -3], [hi, 8, 0]),
        box([lo, lo - 1, -3], [hi, lo, -2])]))
    item = [box([lo, 0, lo], [hi, 16, hi])]
    if core:
        item.append(box([clo, clo, clo], [chi, chi, chi]))
    write(os.path.join(ASSETS, 'models', 'item', name + '.json'), model(texture, item, True))


def valves(w):
    for name, m in flues.valve_models(w).items():
        write(os.path.join(ASSETS, 'models', 'block', 'pipes', name + '.json'), m)
    save(flues.valve_body(w), 'valve/body_' + tag(w))


def save(im, name):
    path = os.path.join(ASSETS, 'textures', 'block', name + '.png')
    os.makedirs(os.path.dirname(path), exist_ok=True)
    im.save(path)


def blockstate(name, w):
    m = 'concord:block/pipes/' + name
    out = [{'apply': {'model': m + '_core'}}]
    for side, turn in (('north', {}), ('south', {'y': 180}), ('east', {'y': 90}), ('west', {'y': 270}), ('up', {'x': 270}), ('down', {'x': 90})):
        out.append({'when': {side: 'true'}, 'apply': dict(model=m + '_arm', **turn)})
    v = 'concord:block/pipes/valve_%s_' % tag(w)
    out += flues.handle_parts('valve', v + 'body', lambda n: v + str(n))
    for side, turn in (('north', {}), ('east', {'y': 90}), ('south', {'y': 180}), ('west', {'y': 270})):
        out.append({'when': {'spout': side}, 'apply': dict(model=m + '_spout', **turn)})
    write(os.path.join(ASSETS, 'blockstates', name + '.json'), {'multipart': out})


def loot(name):
    write(os.path.join(RES, 'data', 'concord', 'loot_table', 'blocks', name + '.json'), {
        'type': 'minecraft:block',
        'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'concord:' + name}],
                   'conditions': [{'condition': 'minecraft:survives_explosion'}]}],
        'random_sequence': 'concord:blocks/' + name})


def mined(tool, names):
    rel = os.path.join('data', 'minecraft', 'tags', 'block', 'mineable', tool + '.json')
    path = os.path.join(RES, rel)
    data = json.load(open(os.path.join(SRC, rel), encoding='utf-8'))
    for n in names:
        if 'concord:' + n not in data['values']:
            data['values'].append('concord:' + n)
    write(path, data)


def metal(key, seed):
    rnd = random.Random(seed)
    ramp = RAMPS[key]
    im = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            r = rnd.random()
            im.putpixel((x, y), ramp[2 if r < 0.7 else 3 if r < 0.85 else 1] + (255,))
    return im


def main():
    names = collections.OrderedDict()
    widths = set()
    stone, wood = [], []
    for key, stem, bores in materials():
        texture = 'minecraft:block/oak_log' if key == 'log' else 'concord:block/pipe_' + key
        if key != 'log':
            save(metal(key, 'pipe ' + key), 'pipe_' + key)
        for mm in bores:
            name = LEGACY.get((key, mm), '%s_%d' % (stem, mm))
            w = across(key, mm)
            widths.add(w)
            parts(name, texture, w)
            blockstate(name, w)
            loot(name)
            (wood if key == 'log' else stone).append(name)
            names['block.concord.' + name] = '%s (%d mm)' % (NAMES[key], mm)
    # The reducer: a 4 px pipe through a 6 px collar.
    widths.add(4)
    parts('pipe_reducer', 'concord:block/pipe_wrought_iron', 4, core=6)
    blockstate('pipe_reducer', 4)
    loot('pipe_reducer')
    stone.append('pipe_reducer')
    names['block.concord.pipe_reducer'] = 'Pipe Reducer'
    for w in sorted(widths):
        valves(w)
    for name, im in flues.valve_textures().items():
        save(im, name)
    mined('pickaxe', stone)
    mined('axe', wood)
    for item in INGOTS:
        write(os.path.join(ASSETS, 'models', 'item', item + '.json'), {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/' + item}})
    names.update({
        'item.concord.pig_iron': 'Pig Iron Ingot', 'item.concord.wrought_iron': 'Wrought Iron Ingot', 'item.concord.lead_ingot': 'Lead Ingot',
        'concord.liquid.material.log': 'bored log', 'concord.liquid.material.lead': 'lead',
        'concord.liquid.material.wrought_iron': 'wrought iron', 'concord.liquid.material.cast_iron': 'cast iron',
        'concord.liquid.material.copper': 'copper',
        'concord.liquid.tip.pipe_bore': 'Bore %s mm · %s',
        'concord.liquid.tip.bursts': 'Bursts above %s kPa',
        'concord.liquid.tip.fails': 'Fails above %s °C',
        'concord.liquid.tip.reducer': 'Joins pipes of two bores: as wide inside as the narrower',
        'concord.pipe.reducer': 'A %s mm pipe meets a %s mm one through a reducer',
        'concord.screen.workbench.group.metals': 'Metals',
        'concord.screen.research.pipes': '%s, %s–%s mm',
    })
    for key, name in NAMES.items():
        names['concord.pipe.name.' + key] = name
    path = os.path.join(ASSETS, 'lang', 'en_us.json')
    lang = json.load(open(os.path.join(SRC, 'assets', 'concord', 'lang', 'en_us.json'), encoding='utf-8'), object_pairs_hook=collections.OrderedDict)
    lang.update(names)
    write(path, lang)
    print(len(stone) + len(wood), 'blocks,', len(widths), 'widths')


if __name__ == '__main__':
    main()
