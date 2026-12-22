"""Every liquid pipe's files, from the one table in sim/flows/PipeMaterial.java.

python tools/textures/pipes.py        (from the repo root; writes into src/main/resources, and can be run again)

For each material's bores it writes the blockstate, the models (models/block/pipes: a core, an arm, a
spout, and the item), the loot table, the mining tag and the name; and for the reducer the same. The
valve's mark (a cube two pixels wider than the pipe: yellow, orange, red, black as it shuts) is one set a
width. A pipe's width in pixels is `across` below, the same table as PipeBlock.across.

Textures (16 x 16): block/pipe_<material>.png, a plain noisy metal from a five-step ramp (a bored log
wears vanilla's oak log), and the three metals' icons item/pig_iron, wrought_iron, lead_ingot
(copper pipe is made of the game's own ingot): one bar lit from the top left, a ramp each.
"""
import collections
import json
import os
import random
import re

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
RES = os.path.join(ROOT, 'src', 'main', 'resources')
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
INGOTS = {'pig_iron': 'cast_iron', 'wrought_iron': 'wrought_iron', 'lead_ingot': 'lead'}
BAR = [
    '................',
    '................',
    '................',
    '................',
    '......oooooooo..',
    '.....oHHHHHHHdo.',
    '....oHLLLLLLdDo.',
    '...oHLLLLLLdDDo.',
    '..oooooooooDDDo.',
    '..oMMMMMMMoDDo..',
    '..oMMMMMMMoDo...',
    '..oSMMMMMSoo....',
    '..ooooooooo.....',
    '................',
    '................',
    '................',
]
SHADE = {'H': 4, 'L': 3, 'M': 2, 'd': 2, 'S': 1, 'D': 1}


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
    lo, hi = 8 - (w + 2) / 2, 8 + (w + 2) / 2
    for n, colour in enumerate(('black', 'red', 'orange', 'yellow')):
        t = 'minecraft:block/%s_concrete' % colour
        write(os.path.join(ASSETS, 'models', 'block', 'pipes', 'valve_%s_%d.json' % (tag(w), n)), model(t, [box([lo, lo, lo], [hi, hi, hi])]))


def blockstate(name, w):
    m = 'concord:block/pipes/' + name
    out = [{'apply': {'model': m + '_core'}}]
    for side, turn in (('north', {}), ('south', {'y': 180}), ('east', {'y': 90}), ('west', {'y': 270}), ('up', {'x': 270}), ('down', {'x': 90})):
        out.append({'when': {side: 'true'}, 'apply': dict(model=m + '_arm', **turn)})
    for n in (3, 2, 1, 0):
        out.append({'when': {'valve': str(n)}, 'apply': {'model': 'concord:block/pipes/valve_%s_%d' % (tag(w), n)}})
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
    path = os.path.join(RES, 'data', 'minecraft', 'tags', 'block', 'mineable', tool + '.json')
    data = json.load(open(path, encoding='utf-8'))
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


def bar(key, seed, ramp=None):
    """An ingot in a material's ramp, or in the five tones given (smithy.py's tin and bronze)."""
    rnd = random.Random(seed)
    ramp = ramp or RAMPS[key]
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(BAR):
        for x, ch in enumerate(row):
            if ch == '.':
                continue
            i = 0 if ch == 'o' else SHADE[ch]
            if ch in 'LM' and rnd.random() < 0.15:
                i -= 1
            im.putpixel((x, y), ramp[i] + (255,))
    return im


def main():
    names = collections.OrderedDict()
    widths = set()
    stone, wood = [], []
    for key, stem, bores in materials():
        texture = 'minecraft:block/oak_log' if key == 'log' else 'concord:block/pipe_' + key
        if key != 'log':
            metal(key, 'pipe ' + key).save(os.path.join(ASSETS, 'textures', 'block', 'pipe_%s.png' % key))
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
    mined('pickaxe', stone)
    mined('axe', wood)
    for item, key in INGOTS.items():
        bar(key, 'bar ' + item).save(os.path.join(ASSETS, 'textures', 'item', item + '.png'))
        write(os.path.join(ASSETS, 'models', 'item', item + '.json'), {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'concord:item/' + item}})
    names.update({
        'item.concord.pig_iron': 'Pig Iron', 'item.concord.wrought_iron': 'Wrought Iron', 'item.concord.lead_ingot': 'Lead Ingot',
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
    lang = json.load(open(path, encoding='utf-8'), object_pairs_hook=collections.OrderedDict)
    lang.update(names)
    write(path, lang)
    print(len(stone) + len(wood), 'blocks,', len(widths), 'widths')


if __name__ == '__main__':
    main()
