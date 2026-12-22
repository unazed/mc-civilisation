"""The minerals and powders that are a kind of thing vanilla has, as item icons (16 x 16): the coals and the
coke, the ores, the native and placer gold, kaolin, the gems, and the powders, crushed ores and concentrates.

python tools/textures/lumps.py <dir>
    writes the 39 PNGs and the sheet _lumps.png (vanilla's sprites are read from the resources jar in
    build/moddev/artifacts for the sheet and the checks, when it is there). Copy what changed into
    src/main/resources/assets/concord/textures/item.

Each is vanilla's item of its kind: a coal is vanilla's coal, an ore its raw iron, raw copper or raw gold,
a gem its diamond, quartz, amethyst shard, lapis or emerald, a powder its sugar, gunpowder or glowstone
dust, a crushed ore its bone meal. The silhouette, the outline and where each tone sits are measured from
vanilla's sprite and kept here as a map of tone indices (`MAPS`) beside the tones themselves (`TONES`, for
their spacing and the check); the icon is that map in the mineral's own ramp. What sets a mineral apart
from the kind is drawn on after (`ICONS`: an icon a line).
"""
import os
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from clay import BALL  # noqa: E402  vanilla's clay ball, measured there
from ingots import hexc, lum, mix, vanilla  # noqa: E402
from minerals import P, R  # noqa: E402  the minerals' ramps

N = 16
DIGITS = '0123456789abcdef'

# ---- vanilla's sprites, measured ----
# A map says where the sprite has each of its tones, darkest 0 to lightest (a to f are 10 to 15).

MAPS = {
    # 0 the outline under and right, 2 the outline over and left; 7 and 8 the sheen.
    'coal': [
        '................',
        '................',
        '.....2222.......',
        '....256652......',
        '...24786442.....',
        '...274656542....',
        '...2334787642...',
        '..245434775460..',
        '..258645554340..',
        '..2455544453330.',
        '..2444345341410.',
        '..2134333331310.',
        '...01134133110..',
        '....011110000...',
        '.....0000.......',
        '................',
    ],
    # 0 and 1 the outline, 5 to 7 the lit top, 2 and 3 the shade below; a second lump low on the right.
    'raw_iron': [
        '................',
        '..11111.........',
        '.146654111......',
        '.167676564111...',
        '15777676766541..',
        '154577665654541.',
        '053354332234341.',
        '042343332112331.',
        '042243321111120.',
        '032221111675330.',
        '0332211155564320',
        '.032220035542110',
        '..0000..03332110',
        '.........033110.',
        '..........0000..',
        '................',
    ],
    # Two colours, their tones interleaved (PARTS): the metal, and the green crust top left and low left.
    'raw_copper': [
        '................',
        '................',
        '...222...23333..',
        '..28662227bcc93.',
        '.2aa8a687bcecb1.',
        '.2dfdaa7799b931.',
        '367a8667533591..',
        '3cb87675335551..',
        '3ccb97953353111.',
        '1bc9b95335c9b551',
        '.1b995353ceb9540',
        '.04535331bcc5460',
        '.086431119953660',
        '..0001...193300.',
        '..........000...',
        '................',
    ],
    'raw_gold': [
        '................',
        '................',
        '......1111111...',
        '....1123354221..',
        '...123434433221.',
        '..1564344334330.',
        '.16665665543220.',
        '.16655554323210.',
        '.14543433222110.',
        '.024343322234530',
        '.022433213456320',
        '..03222113322210',
        '..02321102332110',
        '...02210.021110.',
        '....000...0000..',
        '................',
    ],
    'gold_nugget': [
        '................',
        '................',
        '................',
        '................',
        '......111.......',
        '.....14540......',
        '.....155560.....',
        '.....155630.....',
        '.....166320.....',
        '......14220.....',
        '......1420......',
        '.......10.......',
        '................',
        '................',
        '................',
        '................',
    ],
    'clay_ball': BALL,
    'diamond': [
        '................',
        '................',
        '......1111......',
        '.....199981.....',
        '....19667840....',
        '...1967787640...',
        '...1969898660...',
        '..196966773430..',
        '..196867772430..',
        '..199477762330..',
        '..186633334420..',
        '...0634444340...',
        '...0534444370...',
        '....02667740....',
        '.....000000.....',
        '................',
    ],
    'quartz': [
        '.........222....',
        '........2772....',
        '.222...27781....',
        '.2771.277851....',
        '.27781288641....',
        '.2886426653122..',
        '..166325641682..',
        '...14255631461..',
        '.221325553040...',
        '.27212454303222.',
        '.18713453032662.',
        '.14871443014841.',
        '.0444043303430..',
        '..04300330330...',
        '...00..00.00....',
        '................',
    ],
    'amethyst_shard': [
        '................',
        '................',
        '.........11111..',
        '........155550..',
        '.......1355640..',
        '......15336420..',
        '.....145341220..',
        '....134542120...',
        '...133461210....',
        '..122253120.....',
        '..01232310......',
        '..0001230.......',
        '..001020........',
        '...0021.........',
        '....11..........',
        '................',
    ],
    'lapis_lazuli': [
        '................',
        '................',
        '.......22220....',
        '......2355430...',
        '.....245643130..',
        '....2454531340..',
        '....2653431450..',
        '....2556314450..',
        '...2435414450...',
        '..24653145330...',
        '..2154134430....',
        '..041145430.....',
        '..03453000......',
        '...0000.........',
        '................',
        '................',
    ],
    'emerald': [
        '................',
        '................',
        '......1111......',
        '.....196651.....',
        '....19866450....',
        '...1988664450...',
        '...1855884340...',
        '...1855874240...',
        '...1855874240...',
        '...1855774250...',
        '...1855762350...',
        '....14322370....',
        '.....143250.....',
        '......0000......',
        '................',
        '................',
    ],
    # The dusts are one heap: sugar smooth and pale, gunpowder (and redstone) speckled, glowstone between.
    'sugar': [
        '................',
        '................',
        '................',
        '.......11.......',
        '......1341......',
        '.....144420.....',
        '....14443420....',
        '...1444442120...',
        '..134432432410..',
        '..143444322120..',
        '..024443242210..',
        '...0243212210...',
        '....00122100....',
        '......0000......',
        '................',
        '................',
    ],
    'gunpowder': [
        '................',
        '................',
        '................',
        '.......33.......',
        '......3453......',
        '.....356520.....',
        '....35654620....',
        '...3555652320...',
        '..346542642510..',
        '..354565422320..',
        '..025654252210..',
        '...0254232210...',
        '....00122100....',
        '......0000......',
        '................',
        '................',
    ],
    'glowstone_dust': [
        '................',
        '................',
        '................',
        '.......11.......',
        '......1451......',
        '.....156530.....',
        '....15654630....',
        '...1555653130...',
        '..146543643620..',
        '..154565433130..',
        '..035634343320..',
        '...0354313340...',
        '....00233200....',
        '......0000......',
        '................',
        '................',
    ],
    # A ragged pile of bits, bits lying off it: 2 the shaded bits, 3 to 5 the lit ones.
    'bone_meal': [
        '................',
        '....1...........',
        '...1411....1....',
        '...155311.140...',
        '..14542341350...',
        '..132232552540..',
        '...25524542320..',
        '..1454243332330.',
        '..1542532325540.',
        '.14325443254230.',
        '..132232243230..',
        '.1405424322330..',
        '..0.0232230250..',
        '.....03330.040..',
        '......000...0...',
        '................',
    ],
}
MAPS['redstone'] = MAPS['gunpowder']  # the same heap, tone for tone

# Vanilla's own tones, dark to light: how its tones are spaced is how ours are, and with them the check
# draws each map back into vanilla's sprite.
TONES = {
    'coal': R('#101015', '#1f1721', '#1c1c1e', '#261e24', '#252525', '#2e2e2e', '#323232', '#363636', '#393e46'),
    'raw_iron': R('#3b3429', '#574d39', '#887455', '#af8e77', '#d8af93', '#e9c8b1', '#fedec8', '#fef4ed'),
    'raw_copper': R('#243b34', '#6d3421', '#2a5447', '#883f26', '#635b40', '#a54926', '#3a7463', '#946d3d',
                    '#4d8d79', '#c95e35', '#4fba98', '#e97a52', '#fc9982', '#84e2c5', '#fec3b6', '#c9faec'),
    'raw_gold': R('#6d4718', '#b26411', '#e29104', '#f7c431', '#faea2e', '#fff79d', '#fffffd'),
    'gold_nugget': R('#6e470b', '#7f520c', '#dc9613', '#e9b115', '#f8d26a', '#f9f969', '#ffffff'),
    'clay_ball': R('#373944', '#40445a', '#5e6c8d', '#757d90', '#9499a4', '#a1a7b1', '#acaebd', '#afb9d6'),
    'diamond': R('#145e53', '#11727a', '#1c919a', '#1aaaa7', '#20c5b5', '#2ce0d8', '#4aedd9', '#a1fbe8',
                 '#d5fff6', '#ffffff'),
    'quartz': R('#6f5d5a', '#897b73', '#b3a091', '#b6a48e', '#d4caba', '#ddd4c6', '#e5dfd6', '#eae5de', '#f7f5f2'),
    'amethyst_shard': R('#54398a', '#6f4fab', '#8d6acc', '#b38ef3', '#cfa0f3', '#fecbe6', '#fffdd5'),
    'lapis_lazuli': R('#052463', '#12408b', '#1a3d8f', '#1c53a8', '#345ec3', '#5a82e2', '#7497ea'),
    'emerald': R('#002d00', '#005300', '#007b18', '#009529', '#00aa2c', '#17dd62', '#41f384', '#82f6ad',
                 '#affdcd', '#dbffeb'),
    'sugar': R('#545468', '#b9b9cb', '#d5d5df', '#eaeaea', '#ffffff'),
    'gunpowder': R('#2d2d2d', '#3e3e3e', '#494949', '#505050', '#545454', '#727272', '#8a8a8a'),
    'redstone': R('#2d0000', '#340605', '#410500', '#5c0700', '#720000', '#aa0f01', '#ff0000'),
    'glowstone_dust': R('#5a391c', '#7e4821', '#8e562e', '#b47140', '#ebaa4e', '#ffbc5e', '#f9d49c'),
    'bone_meal': R('#444565', '#59557f', '#7c7a9d', '#b9b9cb', '#eaeaea', '#ffffff'),
}
# Raw copper's sixteen tones are two ramps: m the metal, c the crust, x the two where one runs into the other.
PARTS = {'raw_copper': 'cmcmxmcxcmcmmcmc'}

# ---- our ramps ----
# The minerals' own are minerals.py's P (an outline and five tones). These are the ones kept elsewhere
# or made for here.

# Coke: coking.py's silver-grey, as the coke bed has it.
COKE = R('#26282c', '#3e4146', '#585c63', '#737880', '#9196a0', '#b4b9c2', '#d4d8de')
# Salt: solar_still.py's white with grey-blue shadows.
SALT = R('#4c586e', '#8a98b0', '#b2bed0', '#d2dae6', '#ecf0f6', '#ffffff')
# Quartz sand and ash: the heaps' own greys, the sand warm.
SAND = R('#6c6a64', '#b8b4aa', '#cfcbc2', '#e0ddd6', '#eeece6', '#ffffff')
ASH = R('#3a3a3a', '#6e6c68', '#8c8a85', '#a6a39d', '#bdbab3', '#d6d3cc')
# The concentrates: the mineral's dark tones alone, with no gangue (smelting.py's and washing.py's).
COPPER_CONC = [P['malachite'][0]] + R('#06281b', '#0a3b28', '#0e5036', '#136645', '#1a8058')
TIN_CONC = [P['cassiterite'][0]] + R('#1f150f', '#2e1f16', '#3f2c1e', '#513a27', '#664b33')
# Native and placer gold: the mineral's gold a little paler and less orange, as gold with silver in it is,
# so it tells from the game's raw gold and gold nugget beside it.
PALE_GOLD = [mix(c, hexc('#f4f0c0'), t) for c, t in zip(P['gold'], (0.0, 0.08, 0.14, 0.2, 0.26, 0.3))]
# Placer gold: paler again, as washed gold is, in the outline of the wet sand it came out of.
PLACER = [hexc('#4a4034'), hexc('#7c6a50')] + [mix(c, hexc('#f4f0c0'), 0.42) for c in P['placer_gold'][2:]]
# Malachite's paler bands, chalcopyrite's tarnish, chromite's green stain: the crust on a copper lump.
MINT = [P['malachite'][1], P['malachite'][3], P['malachite'][4], hexc('#72d8a6'), P['malachite'][5],
        hexc('#d2f8e2')]
TARNISH = R('#241640', '#3a2468', '#5a3c9c', '#4a58b4', '#4c8cc4', '#a8d4ec')
STAIN = R('#0f2414', '#1c3c24', '#2c5c34', '#3c7c4c', '#5c9c64', '#84bc84')


def along(ramp, t):
    """The colour a share t of the way up a ramp."""
    f = max(0.0, min(1.0, t)) * (len(ramp) - 1)
    i = min(int(f), len(ramp) - 2)
    return mix(ramp[i], ramp[i + 1], f - i)


def fit(kind, ramp, crust=None, lo=0.0, hi=1.0):
    """Our ramp laid out as the kind's tones are: each of vanilla's tones takes the colour as far up our
    ramp (between lo and hi) as it is up vanilla's, by lightness. A kind of two colours takes two ramps."""
    tones = TONES[kind]
    parts = PARTS.get(kind, 'm' * len(tones))
    span = {}
    for p in set(parts):
        ls = [lum(c) for c, q in zip(tones, parts) if q == p] if p != 'x' else [lum(c) for c in tones]
        span[p] = (min(ls), max(ls))
    out = []
    for c, p in zip(tones, parts):
        t = lo + (hi - lo) * (lum(c) - span[p][0]) / (span[p][1] - span[p][0])
        if p == 'm':
            out.append(along(ramp, t))
        elif p == 'c':
            out.append(along(crust or ramp, t))
        else:
            out.append(mix(along(ramp, t), along(crust or ramp, t), 0.5))
    return out


def draw(tones, layout):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for y, row in enumerate(layout):
        for x, ch in enumerate(row):
            if ch != '.':
                im.putpixel((x, y), tones[DIGITS.index(ch)] + (255,))
    return im


# ---- what is drawn on ----

def inner(layout, x, y):
    """A pixel with the sprite on all four sides of it."""
    return all(0 <= y + dy < N and 0 <= x + dx < N and layout[y + dy][x + dx] != '.'
               for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))


def dots(*spots):
    """Single pixels, each (x, y, colour)."""
    def on(im, kind, tones):
        for x, y, c in spots:
            assert MAPS[kind][y][x] != '.', (kind, x, y)
            im.putpixel((x, y), c + (255,))
    return on


def bands(rows, up=2):
    """Bituminous coal's bright bands: the inner pixels of these rows a few tones up, with gaps."""
    def on(im, kind, tones):
        layout = MAPS[kind]
        for y in rows:
            for x in range(N):
                if layout[y][x] != '.' and inner(layout, x, y) and (x + y) % 5 != 0:
                    i = min(len(tones) - 1, DIGITS.index(layout[y][x]) + up)
                    im.putpixel((x, y), tones[i] + (255,))
    return on


def pores(*spots):
    """Coke's pores: a dark pit, its far lip lit."""
    def on(im, kind, tones):
        for x, y in spots:
            assert inner(MAPS[kind], x, y) and MAPS[kind][y + 1][x + 1] != '.', (x, y)
            im.putpixel((x, y), tones[0] + (255,))
            im.putpixel((x + 1, y + 1), tones[-1] + (255,))
    return on


def grains(which, colours, every=1):
    """A crushed ore's mineral among its gangue: the pixels of these tones take the mineral's colours in
    turn (every one of them, or one in so many)."""
    def on(im, kind, tones):
        layout = MAPS[kind]
        n = 0
        for y in range(N):
            for x in range(N):
                if layout[y][x] in which:
                    if n % every == 0:
                        im.putpixel((x, y), colours[(n // every) % len(colours)] + (255,))
                    n += 1
    return on


def rind(colour):
    """Jade's weathered rind: the stone's lowest inner pixels, down its shaded side."""
    def on(im, kind, tones):
        layout = MAPS[kind]
        for x in range(N):
            ys = [y for y in range(N) if layout[y][x] != '.' and inner(layout, x, y)]
            if ys and x >= 7:
                im.putpixel((x, max(ys)), colour + (255,))
    return on


APART = 6  # how far apart two icons must be in a slot

GLINT_CU = (P['malachite'][4], P['malachite'][5])
GLINT_SN = R('#b09468', '#e6d6ac')
PYRITE = R('#c8aa38', '#fff4a8')
PEA = R('#f0d8b4', '#dcb88c')  # bauxite's pale pisoliths

# An icon a line: the vanilla item it is, its ramp (fit's arguments), and what is drawn on.
ICONS = {
    # The coals. Vanilla's coal is a flat near black, its charcoal a brown black with another outline.
    'bituminous_coal': ('coal', dict(ramp=P['bituminous_coal'], hi=0.85), [bands((6, 10), up=3)]),
    'anthracite': ('coal', dict(ramp=P['anthracite']), []),
    'lignite': ('coal', dict(ramp=P['lignite']), []),
    'coke': ('coal', dict(ramp=COKE), [pores((6, 5), (9, 8), (4, 9), (8, 11), (11, 10))]),
    # The ores, each a raw lump. Iron's own four are raw iron's; the rest are spread over the three
    # lumps so that neighbours in colour differ in shape.
    'hematite': ('raw_iron', dict(ramp=P['hematite']), []),
    'magnetite': ('raw_iron', dict(ramp=P['magnetite']), []),
    'limonite': ('raw_iron', dict(ramp=P['limonite']), []),
    'siderite': ('raw_iron', dict(ramp=P['siderite']), []),
    'galena': ('raw_iron', dict(ramp=P['galena']), []),
    'cassiterite': ('raw_iron', dict(ramp=P['cassiterite']), []),
    'malachite': ('raw_copper', dict(ramp=P['malachite'], crust=MINT), []),
    'chalcopyrite': ('raw_copper', dict(ramp=P['chalcopyrite'], crust=TARNISH), []),
    'chromite': ('raw_copper', dict(ramp=P['chromite'], crust=STAIN), []),
    'wolframite': ('raw_copper', dict(ramp=P['wolframite'], crust=P['quartz']), []),
    'gold': ('raw_gold', dict(ramp=PALE_GOLD), []),
    'pentlandite': ('raw_gold', dict(ramp=P['pentlandite']), []),
    'sphalerite': ('raw_gold', dict(ramp=P['sphalerite']), []),
    'bauxite': ('raw_gold', dict(ramp=P['bauxite']),
                [dots((5, 6, PEA[0]), (6, 6, PEA[1]), (9, 5, PEA[0]), (4, 9, PEA[1]), (8, 9, PEA[0]), (12, 10, PEA[0]),
                      (5, 12, PEA[1]))]),
    'pyrolusite': ('raw_gold', dict(ramp=P['pyrolusite']), []),
    'placer_gold': ('gold_nugget', dict(ramp=PLACER), []),
    'kaolin': ('clay_ball', dict(ramp=P['kaolin']), []),
    # The gems. Ours are the rough stone: paler and colder than the game's cut diamond and nether quartz.
    'diamond': ('diamond', dict(ramp=P['diamond']), []),
    'quartz': ('quartz', dict(ramp=P['quartz']), []),
    'amethyst': ('amethyst_shard', dict(ramp=P['amethyst']), []),
    'lazurite': ('lapis_lazuli', dict(ramp=P['lazurite']),
                 [dots((7, 5, PYRITE[0]), (8, 4, PYRITE[1]), (5, 9, PYRITE[0]), (10, 7, hexc('#e8e8f0')))]),
    'jade': ('emerald', dict(ramp=P['jade']), [rind(hexc('#7a6238'))]),
    'beryl': ('emerald', dict(ramp=P['beryl']), []),
    # The powders: fine ones sugar's smooth heap, coarse ones gunpowder's or glowstone's speckled one.
    'nitre': ('sugar', dict(ramp=P['nitre'], hi=0.8), []),
    'pumice_powder': ('sugar', dict(ramp=P['pumice'], hi=0.62), []),
    'salt': ('gunpowder', dict(ramp=SALT), []),
    'ash': ('gunpowder', dict(ramp=ASH, hi=0.85), [grains('2', R('#2a2a2a', '#505050'), every=2)]),
    'quartz_sand': ('glowstone_dust', dict(ramp=SAND, hi=0.8),
                    [dots((7, 5, SAND[5]), (5, 8, SAND[5]), (9, 8, SAND[5]), (7, 10, SAND[5]), (11, 9, SAND[5]))]),
    'garnet_abrasive': ('redstone', dict(ramp=P['garnet']), []),
    'obsidian_grit': ('glowstone_dust', dict(ramp=P['obsidian']), []),
    # A crushed ore is a ragged pile of bits, pale gangue with the mineral in it; a concentrate is the
    # mineral alone washed fine, a smooth heap. So the two differ in shape as well as colour.
    'crushed_cassiterite': ('bone_meal', dict(ramp=P['quartz']), [grains('2', P['cassiterite'][2:5])]),
    'crushed_gold_ore': ('bone_meal', dict(ramp=P['quartz']), [grains('2', P['gold'][3:6], every=3)]),
    'crushed_malachite': ('bone_meal', dict(ramp=P['quartz']),
                          [grains('23', [P['malachite'][i] for i in (2, 3, 3, 4)])]),
    'copper_concentrate': ('sugar', dict(ramp=COPPER_CONC),
                           [dots((5, 8, GLINT_CU[0]), (8, 6, GLINT_CU[1]), (10, 9, GLINT_CU[0]),
                                 (6, 10, GLINT_CU[0]))]),
    'tin_concentrate': ('sugar', dict(ramp=TIN_CONC),
                        [dots((5, 8, GLINT_SN[0]), (8, 6, GLINT_SN[1]), (10, 9, GLINT_SN[0]),
                              (6, 10, GLINT_SN[0]))]),
}

# The sheet's rows: each group beside the vanilla sprite it follows (v:) and what it might be taken for.
GROUPS = [
    ('coals', ['v:coal', 'bituminous_coal', 'anthracite', 'lignite', 'coke', 'v:charcoal', 'v:flint']),
    ('ores as raw iron', ['v:raw_iron', 'hematite', 'magnetite', 'limonite', 'siderite', 'galena', 'cassiterite']),
    ('ores as raw copper', ['v:raw_copper', 'malachite', 'chalcopyrite', 'chromite', 'wolframite']),
    ('ores as raw gold, the golds', ['v:raw_gold', 'gold', 'pentlandite', 'sphalerite', 'bauxite', 'pyrolusite',
                                     'v:gold_nugget', 'placer_gold']),
    ('kaolin, gems', ['v:clay_ball', 'kaolin', 'v:diamond', 'diamond', 'v:quartz', 'quartz', 'v:amethyst_shard',
                      'amethyst', 'v:lapis_lazuli', 'lazurite', 'v:emerald', 'jade', 'beryl']),
    ('powders', ['v:sugar', 'nitre', 'pumice_powder', 'v:gunpowder', 'salt', 'ash', 'v:redstone',
                 'garnet_abrasive', 'v:glowstone_dust', 'quartz_sand', 'obsidian_grit']),
    ('crushed (bone meal) and concentrates (sugar)', ['v:bone_meal', 'crushed_cassiterite', 'crushed_gold_ore',
                                                      'crushed_malachite', 'v:sugar', 'copper_concentrate',
                                                      'tin_concentrate']),
]


def icon(name):
    kind, how, extras = ICONS[name]
    tones = fit(kind, **how)
    im = draw(tones, MAPS[kind])
    for on in extras:
        on(im, kind, tones)
    return im


def icons():
    return {name: icon(name) for name in ICONS}


def apart(a, b, ground=(139, 139, 139)):
    """How far apart two icons are in a slot: the mean over the slot of the largest difference in a channel."""
    def flat(im):
        return [tuple((c[i] * c[3] + ground[i] * (255 - c[3])) // 255 for i in range(3)) for c in im.getdata()]
    return sum(max(abs(p[i] - q[i]) for i in range(3)) for p, q in zip(flat(a), flat(b))) / (N * N)


def check(item):
    """What can be asserted without the game. Returns the pairs that are nearest each other."""
    alpha = lambda img: list(img.getchannel('A').getdata())  # noqa: E731
    seen = {}
    for kind, layout in MAPS.items():
        assert len(layout) == N and all(len(row) == N for row in layout), kind
        used = {DIGITS.index(ch) for row in layout for ch in row if ch != '.'}
        assert used == set(range(len(TONES[kind]))), f'{kind}: the map and the tones disagree'
        assert [lum(c) for c in TONES[kind]] == sorted(lum(c) for c in TONES[kind]), kind
        theirs = vanilla(kind)
        if theirs:  # the map in vanilla's own tones is vanilla's sprite
            seen[kind] = theirs
            assert list(draw(TONES[kind], layout).getdata()) == list(theirs.getdata()), f'{kind} is not as measured'
    for name, (kind, how, extras) in ICONS.items():
        assert alpha(item[name]) == alpha(draw(TONES[kind], MAPS[kind])), f'{name} is not the shape of {kind}'
        ramps = [how['ramp']] + ([how['crust']] if 'crust' in how else [])
        for ramp in ramps:
            assert [lum(c) for c in ramp] == sorted(lum(c) for c in ramp), f'{name}: a ramp is not dark to light'
        if kind in seen:
            assert apart(item[name], seen[kind]) >= APART, f'{name} is all but vanilla {kind}'
    near = []
    names = sorted(item)
    for i, a in enumerate(names):
        for b in names[i + 1:]:
            near.append((apart(item[a], item[b]), a, b))
        for kind, theirs in seen.items():
            near.append((apart(item[a], theirs), a, 'vanilla ' + kind))
    near.sort()
    assert near[0][0] >= APART, f'{near[0][1]} and {near[0][2]} are all but the same'
    return near[:12]


# ---- the sheet ----

GROUNDS = ((198, 198, 198, 255), (139, 139, 139, 255), (40, 40, 44, 255))


def sheet(path, item):
    """Each group in a row beside the vanilla sprite it follows, at 8x; under it the row in slots at 2x and
    at 1x on a light, a mid and a dark ground. Last, every icon together as an inventory has them."""
    k, pad, gap = 8, 12, 8
    cell = N * k + gap
    rows = []
    for title, names in GROUPS:
        imgs = []
        for name in names:
            img = vanilla(name[2:]) if name.startswith('v:') else item[name]
            if img:
                imgs.append((name.replace('v:', 'v. ').replace('_', ' '), img, name.startswith('v:')))
        rows.append((title, imgs))
    widest = max(len(imgs) for _, imgs in rows)
    width = pad * 2 + max(widest * cell, 3 * (widest * 36 + pad))
    band = 14 + 12 + N * k + 6 + 36 + 4 + 18 + pad
    every = [(n, im) for _, imgs in rows for n, im, v in imgs if not v]
    per = 13
    all_h = 14 + ((len(every) + per - 1) // per) * (36 + 18 + 4) + pad
    im = Image.new('RGBA', (width, pad + len(rows) * band + all_h), (46, 46, 52, 255))
    d = ImageDraw.Draw(im)
    y = pad
    for title, imgs in rows:
        d.text((pad, y), title, fill=(255, 220, 140))
        y += 14
        for i, (label, img, theirs) in enumerate(imgs):
            x = pad + i * cell
            d.text((x, y), label[:20], fill=(160, 200, 255) if theirs else (230, 230, 230))
            tile = Image.new('RGBA', (N * k, N * k), GROUNDS[1])
            tile.alpha_composite(img.resize((N * k, N * k), Image.NEAREST))
            im.paste(tile, (x, y + 12))
        y += 12 + N * k + 6
        for g, ground in enumerate(GROUNDS):  # slots at 2x, a run a ground
            for i, (_, img, _) in enumerate(imgs):
                slot = Image.new('RGBA', (36, 36), ground)
                slot.alpha_composite(img.resize((N * 2, N * 2), Image.NEAREST), (2, 2))
                im.paste(slot, (pad + g * (len(imgs) * 36 + pad) + i * 36, y))
        y += 36 + 4
        for g, ground in enumerate(GROUNDS):  # and at 1x
            for i, (_, img, _) in enumerate(imgs):
                slot = Image.new('RGBA', (18, 18), ground)
                slot.alpha_composite(img, (1, 1))
                im.paste(slot, (pad + g * (len(imgs) * 36 + pad) + i * 18, y))
        y += 18 + pad
    d.text((pad, y), 'all of them, as an inventory has them: 2x and 1x on the mid ground', fill=(255, 220, 140))
    y += 14
    for i, (_, img) in enumerate(every):
        r, c = divmod(i, per)
        slot = Image.new('RGBA', (36, 36), GROUNDS[1])
        slot.alpha_composite(img.resize((N * 2, N * 2), Image.NEAREST), (2, 2))
        im.paste(slot, (pad + c * 36, y + r * 36))
        slot = Image.new('RGBA', (18, 18), GROUNDS[1])
        slot.alpha_composite(img, (1, 1))
        im.paste(slot, (pad * 2 + per * 36 + c * 18, y + r * 18))
    im.save(path)


def main(out):
    os.makedirs(out, exist_ok=True)
    item = icons()
    near = check(item)
    for name, img in item.items():
        img.save(os.path.join(out, name + '.png'))
    sheet(os.path.join(out, '_lumps.png'), item)
    print('wrote', len(item), 'icons and _lumps.png to', out)
    print('nearest in a slot:', ', '.join(f'{a} and {b} ({d:.1f})' for d, a, b in near))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
