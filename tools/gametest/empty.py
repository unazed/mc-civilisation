"""The empty room game tests are built in: a structure template of nothing but air.

python tools/gametest/empty.py <x> <y> <z> <out.nbt>

Writes a gzipped structure NBT of that size. Tests set their own blocks in code (gametest/Build),
so an empty room is all they need: src/main/resources/data/concord/structure/empty.nbt is 7 9 7,
and yard.nbt (the work tests' settlement, gametest/Yard) is 17 5 17.
"""
import gzip
import struct
import sys

END, INT, STRING, LIST, COMPOUND = 0, 3, 8, 9, 10


def name(s):
    b = s.encode('utf-8')
    return struct.pack('>H', len(b)) + b


def tag(kind, key, payload):
    return bytes([kind]) + name(key) + payload


def ints(values):
    return struct.pack('>bi', INT, len(values)) + b''.join(struct.pack('>i', v) for v in values)


def compounds(items):
    return struct.pack('>bi', COMPOUND, len(items)) + b''.join(i + bytes([END]) for i in items)


def structure(x, y, z):
    air = tag(STRING, 'Name', name('minecraft:air'))
    # One block of air at each far corner, so the room's whole space is the template's.
    corners = [tag(LIST, 'pos', ints(list(p))) + tag(INT, 'state', struct.pack('>i', 0)) for p in ((0, 0, 0), (x - 1, y - 1, z - 1))]
    body = (tag(INT, 'DataVersion', struct.pack('>i', 3955))  # 1.21.1
            + tag(LIST, 'size', ints([x, y, z]))
            + tag(LIST, 'palette', compounds([air]))
            + tag(LIST, 'blocks', compounds(corners))
            + tag(LIST, 'entities', struct.pack('>bi', END, 0)))
    return bytes([COMPOUND]) + name('') + body + bytes([END])


if __name__ == '__main__':
    x, y, z = (int(v) for v in sys.argv[1:4])
    with gzip.open(sys.argv[4], 'wb') as f:
        f.write(structure(x, y, z))
