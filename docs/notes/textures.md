# Textures

All drawn by scripts with Pillow; run one with an output folder, look at its sheet, and copy what
changed into `src/main/resources/assets/concord/textures`.

**Look like vanilla where it can** (the owner's rule, 2026-12-22). A thing vanilla has a kind of
(an ingot, a tool, a raw ore, a plank, a brick) takes vanilla's shape, size, outline and shading for
that kind, in its own colours, so it sits in an inventory beside vanilla's without standing out: an
ingot is vanilla's ingot, a pickaxe vanilla's pickaxe. Measure vanilla's sprite (the client jar under
`build/moddev/artifacts`) and draw to it by script; the PNG itself is never copied in. A variant of
a thing is that thing's texture with the difference drawn on (a hot billet is its metal's ingot with
one end going gradually hotter). Only what vanilla has nothing like gets a look of its own.

- `tools/textures/blocks.py`: controllers and accessories. Controllers share one signature (a dark
  oak frame, iron corner brackets, a brass plaque with the structure's emblem on all four sides
  and the top; no facing). The quern animates while it turns, the oven shows fire while baking,
  the study desk's candle flickers. Animated textures are vertical strips with a `.mcmeta`.
  The workshop is a controller like the rest (its emblem a cogwheel, on boards in vanilla's spruce
  planks' tones, so it sits with the machines' casings; `cube_bottom_top`, the model by hand; it wore
  vanilla's crafter). The workbench's and study desk's legs are `workbench_leg` and `study_desk_leg`
  (`table_leg`: the table's own wood, each 3 px post lit down its left and dark down its right, in
  shadow under the top; the faces read columns 1 to 3 and 12 to 14, rows 4 to 15); they wore
  vanilla's spruce log. `_accessories.png` traces the tables from their models.
  The kneading trough is a model of elements (`models/block/kneading_trough.json`: a tub of oak
  boards on four legs, iron corner straps, a handle at each end, a lump of dough on a floury floor;
  long along x, 9 px tall). Its textures are drawn in block space, each face reading the part of
  its texture where it sits, so the model and the script's layout comment must agree. The sheet
  `_kneading_trough.png` ray traces the model from the repo (numpy) to check them together.
- `tools/textures/forestry.py`: the Forester's Lodge and the coppice stool, with their models, blockstates and
  item models (written by the script into a folder that mirrors `assets/concord`, so copy them too). The lodge is
  a controller from blocks.py (its emblem a felling axe; a grey-brown log wall on the sides with the crossing logs'
  pale ends at the edges, a stump's rings in bark on the top and bottom), so a material can now differ by face.
  The stool is a stump of the species' vanilla log, 10 × 10 and 5 px tall ([3, 0, 3] to [13, 5, 13]) with four
  1 px roots, regrowing from its rim. Age 0 shows vanilla's log top (its middle, fresh cut); ages 1 to 3 have
  `coppice_stool/<species>_top`, the cut gone grey with the rings standing out, a dark heart and a check. Age 1
  is six shoots, age 2 six poles 3 to 5 px tall, age 3 seven poles 6 to 9 px tall with a leaf tuft on each up to
  the block's top. Poles are 1 × 1 boxes reading a column of the vanilla log; shoots and tufts are crossed planes
  (as a sapling's) reading regions of `coppice_stool/<species>_leaves` (the layout is `REGIONS`). Oak, birch and
  acacia leaves are drawn grey with tintindex 0, as vanilla's are, and need a colour handler; cherry's are pink
  with no tint. The models are cutout, without ambient occlusion. `check()` asserts every uv is inside its texture
  and reads something, tints only on leaves and never on cherry, and a model for each of the 16 states; the
  script prints each age's bounds. The item icon is a flat oak stool in leaf. The sheet `_forestry.png` has the
  lodge, all 16 states ray traced (tinted with plains, birch and savanna colours), and a row for scale: an oak
  log, an oak sapling, oak and birch stools grown, a birch sapling and a fresh oak stool.
- `tools/textures/pen.py`: the Pen, a timber feed rack. A controller (blocks.py's frame, brackets and plaque, its
  emblem a hurdle gate) on upright oak boards in the Town Hall's oak, but it has a facing: `pen_front` has no
  plaque but a hay rack (a top rail, three upright bars 2 px wide in blocks.py's WOOD with 2 px of hay between,
  a manger board along the foot with hay hanging over its lip). `pen_side` is the other three sides, `pen_top`
  boards laid flat with the plaque, `pen_bottom` boards in the frame. The model is vanilla's
  `orientable_with_bottom` (front north, turned by `facing`), by hand. `check()` asserts nothing is green or
  orange and the front differs from the side. The sheet `_pen.png` has the faces, cubes from the front left,
  front right and behind, and the block in a line of vanilla oak planks.
- `tools/textures/charcoal.py`: the charcoal clamp's two blocks, with their models, blockstates and item models
  (written by the script into a folder that mirrors `assets/concord`, so copy them too). The clamp stake (the
  collier's motty peg) is a 4 × 4 post the block's height ([6, 0, 6] to [10, 16, 10]) of rough grey-brown barked
  pole (blocks.py's lodge bark), its foot charred, with two hemp lashings (rope_drive.py's hemp) 0.5 px proud and
  2 px tall at y 4.5 and 12 ([5.5, y, 5.5] to [10.5, y + 2, 10.5]); the top an axe cut, pale wood in a bark rim.
  `lit=true` is `clamp_stake_lit`: blackened all over, the lashings scorched, ember cracks (blocks.py's flame)
  across the grain at the foot (hottest) and a few at the top, and the top glowing. `clamp_stake_side` is four
  4 px strips, one a face (north, east, south, west), rows heights, so the bark runs on round the corners;
  `clamp_stake_ends` is an atlas (`ENDS`: the lashing's side and ledge, the top, the foot). The item is the unlit
  block model, the gui scale raised to 0.8 so the post fills the slot. The charred stack is a `cube_column`, a
  log turned to charcoal: `charred_stack` slightly warm black, streaked along the grain, split by fissures into
  bands, each cracked across into blocks 4 to 7 px tall whose top edges catch a silver lip at the lit end;
  `charred_stack_top` two rings standing proud (silver top left, grey the rest) round a black heart, four radial
  checks out to a charred bark rim. Both states of `yields` use the one model. The sheet `_charcoal.png` traces
  the stake both ways and from behind, the stack beside an oak log, a coal block, basalt and vanilla's charcoal,
  a clamp cut open round a lit stake, and a line of all of them for scale.
- `tools/textures/smelting.py`: the shaft furnace's top (its side carries the controller's plaque; `PLAQUE = False` gives plain
  banded brick) and the tuyere, with their models and blockstates; slag. Its `crushed_malachite` and
  `copper_concentrate` are lumps.py's (it writes what lumps.py draws, and their item models).
- `tools/textures/kiln.py`: the brick charcoal kiln's crown and vent, with their models, blockstates and item
  models (written by the script into a folder that mirrors `assets/concord`, so copy them too). The kiln is walled
  in vanilla's bricks, so its brick is laid in vanilla's bond (mortar rows at 3, 7, 11, 15) in tones near vanilla's.
  The crown is a controller (blocks.py's frame, brackets and plaque, its emblem a domed kiln with smoke off its
  flue) on that brick, a `cube_bottom_top`: no plaque on the top but a round opening 8 px across (as wide as the
  large flue) in a ring of eight bricks, the opening's top and left edges in shadow and a dim lip bottom right;
  the bottom, the chamber's roof, the same opening sooted. The vent is vanilla's bricks but north
  (`kiln_vent_front`: a 4 × 4 air hole low on the left, an iron shutter parked right of it on two rails, a knob
  to slide it by) and south (`kiln_vent_back`: the hole, the same place through the block, sooted round and up);
  the blockstate turns north to `facing` (the outside) by y. The sheet `_kiln.png` traces both, a vent in a brick
  wall from both sides and turned every way, and the crown in a brick roof bare and with a stand-in flue.
- `tools/textures/coking.py`: the beehive coke oven's blocks and the coke, and the `firebricks` block (the
  `firebrick` item's icon is clay.py's; this script writes only its item model), with their models, blockstates and item models (written by the script into a folder that
  mirrors `assets/concord`, so copy them too). Everything is sooty firebrick, a pale buff (yellower and paler than
  the kiln's red), laid in the kiln's bond so courses run on into either; `firebricks` is the plain block (`cube_all`),
  lightly sooted. The oven (`beehive_oven`) is a controller (blocks.py's
  frame, brackets and plaque, its emblem a dome with gas burning off its top and its door aglow) on sooted firebrick,
  a `cube_bottom_top`: the top the trunnel head, a round charging hole 8 px across (as the kiln crown's, so the large
  flue sits on it) in a cast iron ring lit outside top left and in its throat bottom right, soot round it; the bottom
  the chamber's roof burnt nearly black, the hole through it. The door's front is north and its back south, the
  blockstate turns north to `facing` by y and picks `beehive_door` or `beehive_door_open` by `open`: shut, a cast
  iron door (columns 3 to 12, rows 4 to the floor) under a soldier course, an air slot near its top, two hinge straps
  and a latch; open, the door edge on over the left jamb and the opening glowing from a bed of hot coke (blocks.py's
  flame) up into the dark of the dome. `beehive_door_back` is firebrick burnt nearly black; its other faces are
  `firebricks`. The beds are layers as snow is: `models/block/{coal,coke}_bed/layers_<n>` is a box n px tall whose
  sides read the side texture's bottom n rows (uv [0, 16 - n, 16, 16]), the bottom the top texture. `coal_bed_top`
  and `_side` are lumps of bituminous coal (minerals.py's ramp) from a weighted Voronoi on the torus, so they tile
  every way: each lump lit on its top left shoulder, a dark gap where lumps meet, a glint on most. `coke_bed_top` is
  the same in silver-grey with pores; `coke_bed_side` upright fingers 3 to 5 px wide between wavering fissures (whole
  periods, so it tiles), each lit down its left edge, cracked across now and then, pitted. The item `coke` is
  lumps.py's (vanilla's coal in this script's silver-grey, pitted; the script writes what lumps.py draws). `check()` asserts the door reaches the floor
  inside the brick, the hole is at least 6 px across, every bed height's uv, and that every blockstate names a written
  model. The sheet `_coking.png` traces the oven beside the kiln crown, the door shut and open in a firebrick wall and
  turned every way from both sides, beds of coal and coke at eight heights, 3 x 3 of each at 16 and 8 for the tiling,
  the oven in a firebrick roof with a stand-in flue, the coke beside vanilla's coal and charcoal and
  `bituminous_coal`, and the firebrick and `fireclay` (as they are in the repo) beside vanilla's brick and clay
  ball, with a firebricks wall against vanilla bricks. The door's blockstate has `lit` as well, which doesn't change its model.
- `tools/textures/byproduct.py`: the by-product coke oven's offtake and heating wall, its gas cooler's gas outlet
  and tar tap, and the free-standing gas burner, with their models, blockstates and item models (written by the script into a folder that mirrors
  `assets/concord`, so copy them too). The oven's two are coking.py's firebrick with pump.py's cast iron; the
  cooler's two condenser.py's maroon paint, steel bolts and gold line. Tar is near black with a cold grey sheen, so
  it reads wet on the maroon. The offtake is a `cube_bottom_top`: the sides firebrick under a dark iron band near the
  top (rows 2 to 4, lit along its top, a rivet every 4 px so they run on round the corners); the top a pipe socket,
  a 6 px bore (the large pipe's size) in a dark iron ring lit outside top left and in its throat bottom right; the
  bottom the chamber's roof, sooted, nearly black round the opening. The heating wall is a `cube_all`: firebrick with
  a 6 x 6 iron burner plate in a mortar joint in the middle, a rivet in each corner and a 4 x 2 slot, dark, or for
  `lit=true` (`heating_wall_lit`) glowing orange to yellow (blocks.py's flame) and warming the plate round it. The
  gas outlet is a cube with the round pipe flange (`gas_outlet_front`, a 6 px bore, eight bolts) north and the plain
  flange plate (`gas_outlet_back`) south, `gas_outlet_side` (rivets round the edge, a gold panel) the rest; the
  blockstate turns north to the face opposite `facing` (engine.py's turns), so the back lies on the shell and the
  item shows the flange, uvlocked so the plates stay lit from the top left. The tar tap is a `cube_bottom_top`:
  `tar_tap_side` the hotwell's side without its fittings, tar seeping along the top edge and running down in four
  streaks of different lengths, each ending in a drop; `tar_tap_top` a cast iron grating sunk in the lid, the squares
  full of tar; the bottom `engine_iron`, as the hotwell's. The free-standing gas burner is a `cube_bottom_top` of
  cast iron (no facing, so all four sides alike): `gas_burner_side` has a moulded rim and a plinth, a sight window
  (rows 2 to 9) showing the firebrick lining, three jets on a manifold with a grille bar between each, and under it
  the gas inlet's brass union (left) and the air register, a shutter of three slots with a brass knob (right).
  `lit=true` (`gas_burner_side_lit`) burns a small blue flame on each jet (`GAS`, lighter in the cone) with a yellow
  tip, the lining warmed round them and the register's slots a dull red. `gas_burner_top` is an iron plate with
  the flue's collar round a 6 px bore (the offtake socket's sizes), `gas_burner_bottom` plain iron; both shared by
  the lit model. `check()` asserts the back meets `facing` and the flange
  the opposite face for all six, the bore is 6 px, the slot sits inside the plate, the burner's jets, bars, union
  and register don't overlap and its sides have no green, and every blockstate names a written model. The sheet
  `_byproduct.png` traces each block, offtakes in a firebrick roof with a stand-in pipe, a row of burners
  alternately lit, gas outlets on a condenser shell's side, top and end, the hotwell over a tar tap, the outlet
  facing every way from both sides, gas burners alternately lit, and a tar still on a lit gas burner beside one on
  a lit firebox. The offtake's blockstate turns its model to each `facing`.
- `tools/textures/still.py`: the tar still's blocks and pitch, with their models, blockstates and item models
  (written by the script into a folder that mirrors `assets/concord`, so copy them too). All are `cube_bottom_top`.
  The pot (`tar_still`) is a controller (blocks.py's frame, brackets and plaque, its emblem a pot still with its
  swan neck arching over and a fire under it) on dark cast iron (firebox.py's ramp), sooted toward the foot: rivets
  along the top and bottom, a charging cock (brass plug, iron lever up) on the left, a thermometer in a brass pocket
  on the right. Its top the domed lid (lit top left, a groove at its foot) in a bolted flange, the still head's stub
  in the middle, no plaque; its bottom the pot's base burnt nearly black. The worm tub (`still_worm`) is dark oak
  staves in two iron hoops; its top water (condenser.py's blue) inside the stave ends, the copper worm's top turn
  under the surface, a deeper turn fainter, the neck in over the rim top right; its bottom boards. Copper is dull
  and red so it stays clear of the outlet's orange. The receiver (`still_receiver`) is riveted cast iron with a band
  of paint and a sight glass in its cut's colour (`CUTS`: light oil, carbolic oil, creosote, anthracene oil), its
  top a tundish holding the cut; one side and top per `cut`, the bottom shared, the item model cut 0. The pitch bay
  (`pitch_bay`) is coking.py's firebrick: the top a coping round set pitch, near black with a soft sheen across its
  lit side, glints and fine cracks; the sides the bond with pitch run over the top edge; the bottom `firebricks`.
  The item `pitch` is a broken lump of three shell-like breaks (each a shallow scoop, dark under its top left edge
  and lit low on its far side), glossy with a brown sheen and a hard glint, unlike coal's flat banded faces.
  `check()` asserts every blockstate and model names something written, each receiver's band is its cut's colour,
  nothing is green, and the item's edge is clear. The sheet `_still.png` has every face, the item beside vanilla's
  coal and charcoal and the coke, each block traced, the train on a firebrick floor from both sides (firebox, pot,
  worm, receivers, bay) and receivers stacked.
- `tools/textures/barrel.py`: the barrels' item icons and the barrel stand, with their models and blockstate
  (written by the script into a folder that mirrors `assets/concord`, so copy them too). The icons are a 150 L
  barrel standing, seen a little from above, cast a ray per pixel at a solid of revolution (bulged staves, the
  head sunk inside its chime): blocks.py's oak staves, each its own tone, a dark joint between them; two hoops in
  pump.py's iron, lit along their tops; the head dark inside a lit ring of stave ends. The empty `barrel` has its
  bunghole open; each full one (`<liquid>_barrel`) is bunged and painted round its bilge in its liquid's colour
  (`LIQUIDS`, a ramp a line: water blue, tar near black with a grey sheen, light oil pale straw, carbolic oil
  amber, creosote dark brown-red, anthracene oil greenish brown; near still.py's `CUTS` but pushed apart to tell
  at a glance), so a new liquid is one line. The stand is built facing north (its store): a barrel lying along z
  on two dark oak saddles (blocks.py's DARKWOOD) with stepped chocks, its round seven boxes that never overlap,
  its back head north and a brass tap low on the front head. Faces read their textures by where they sit
  (engine.py's pos_uv; the back head as vanilla reads north, so its light stays top left): `barrel_stand_head`
  (a ring of stave ends round three boards, shaded under the ring), `_staves_side` (u = z), `_staves_top` (with
  a bung) and `_staves_bottom`, `_cradle` (grain along x), `_cradle_end`, `_brass` (a four-quarter atlas). The
  front saddle's face is `#mark`: `_mark_in`, a green triangle pointing up into the barrel (filling: the pipes
  are its inlet), or `_mark_out`, orange pointing down (emptying), the pump's colours and meaning;
  `barrel_stand_emptying` is the model with the other mark. The blockstate turns north to `facing` (y for the
  sides, x 270 up, x 90 down, so the barrel stands on end with the cradle at its side). The item is the block
  model turned half round in the gui so the tap shows. `check()` asserts the back head meets `facing` in all
  twelve states, the marks' colours, every texture named is written, and the icons keep clear of the slot's
  edge and of green and orange. The sheet `_barrel.png` has the icons at 8x and in a slot at 4x, 2x and 1x beside
  vanilla's bucket, water bucket and cauldron, the block textures, all twelve states traced from the south east,
  the filling ones from below, three stands against vanilla barrels, and the item.
- `tools/textures/food.py`: food icons. Dough: a slumped cream ball, lit from the top left, a fold
  low on the right and a dusting of flour.
- `tools/textures/minerals.py`: the minerals vanilla has nothing like, 16 x 16 (18: pyrite, cinnabar, graphite,
  sulfur, peat, halite, sylvite, gypsum, borax, fluorite, limestone, dolomite, marble, basalt, obsidian, pumice,
  mica, garnet) and the prospector's pick (held as vanilla's tools are: tools.py's haft, vanilla's stick, with a
  hammer-pick head, `HAMMER_PICK`, a square face up and left and a point down the right, in vanilla's iron
  tools' tones from wrench.py). Every mineral's ramp is still its `P` (an outline and five tones),
  which lumps.py and clay.py draw the rest from.
- `tools/textures/lumps.py`: the 39 minerals and powders that are a kind of thing vanilla has; their item models
  are `item/generated`, as they were. It took over from minerals.py's lumps and from crushed.py, which is gone.
  - `MAPS` is where each vanilla sprite has each of its tones (darkest 0, `a` to `f` for 10 to 15) and `TONES`
    those tones, both measured from the client jar. `fit` lays a mineral's ramp out as vanilla's tones are
    spaced (each vanilla tone takes the colour as far up our ramp as it is up vanilla's, by lightness; `hi`
    stops short of the ramp's glint). Raw copper is two colours, so `PARTS` splits its sixteen tones into the
    metal, the crust and two between, and a lump on it takes two ramps. `ICONS` is an icon a line: the vanilla
    item, the ramp, and what is drawn on after.
  - Coals are vanilla's coal: `bituminous_coal` dull black with two bright bands, `anthracite` blue-black with
    hard glints, `lignite` brown, `coke` silver-grey with pores (a dark pit, its far lip lit).
  - Ores are a raw lump, spread over the three so that neighbours in colour differ in shape. Raw iron:
    `hematite`, `magnetite`, `limonite`, `siderite`, `galena`, `cassiterite`. Raw copper (the mineral, with
    a second colour where vanilla has its green crust): `malachite` (paler bands), `chalcopyrite` (purple and
    blue tarnish), `chromite` (a green stain), `wolframite` (quartz). Raw gold: `gold`, `pentlandite`,
    `sphalerite`, `bauxite` (pale pisoliths dotted on), `pyrolusite`. `placer_gold` is the gold nugget.
  - `kaolin` is the clay ball (clay.py's `BALL`) in white. Gems: `diamond`, `quartz`, `amethyst` (the shard),
    `lazurite` (lapis, with pyrite and calcite flecks), `jade` and `beryl` (the emerald; jade has a brown rind
    low on its shaded side).
  - Ours sit beside the game's own, so they are tinted apart: `diamond` an icy blue-white against the game's
    teal, `quartz` a cold grey-white against nether quartz's cream, `amethyst` a deep violet against the lilac
    shard, `gold` and `placer_gold` paler and less orange than raw gold and the nugget (`PALE_GOLD`, `PLACER`,
    whose outline is wet sand).
  - Vanilla's dusts are one heap, laid out three ways. Fine powders are sugar's smooth one (`nitre` cream,
    `pumice_powder` grey), coarse ones gunpowder's or glowstone's speckled one (`salt`, `ash` with dark flecks,
    `garnet_abrasive` as redstone, `quartz_sand` with white sparkles, `obsidian_grit`). A crushed ore
    (`crushed_cassiterite`, `crushed_gold_ore`, `crushed_malachite`) is bone meal's ragged pile, pale gangue
    with the mineral in its shaded bits; a concentrate (`copper_concentrate`, `tin_concentrate`) is sugar's
    heap in the mineral's dark tones alone with four glints. So crushed and washed differ in shape.
  - `check()` asserts each map in vanilla's tones is vanilla's sprite (when the jar is there), each icon has
    its kind's silhouette, each ramp runs dark to light, and no two icons, nor an icon and a vanilla sprite it
    follows, are nearer than `APART` in a slot; the script prints the nearest pairs. Green is not asserted
    against: malachite, jade and the copper concentrate are green by nature. The sheet `_lumps.png` has each
    group in a row beside the vanilla sprite it follows at 8x, then in slots at 2x and at 1x on a light, a mid
    and a dark ground, and last all 39 together as an inventory has them.
  - `coke`, `salt`, `crushed_malachite`, `copper_concentrate` and `tin_concentrate` are also written by
    coking.py, solar_still.py, smelting.py and washing.py, which ask lumps.py for them.
- `tools/textures/washing.py`: the washing table and the tin concentrate, with their models, blockstate and item
  models (written by the script into a folder that mirrors `assets/concord`, so copy them too).
  - The washing table is built with its low (spill) end north and the blockstate turns north to `facing`. Two
    dark oak sills (blocks.py's DARKWOOD) along it with a cross sill between, an iron boss (pump.py's iron) in
    the middle of the floor with a socket under it for the shaft and a crank rod up to the deck; four legs,
    3 px at the low end and 7 under the launder; an oak beam each side, 1 px wide and stepped in three, its top
    2 px over the deck as the side rail. The deck is x 2 to 14 in three steps of 4 px along z, their tops at
    y 7, 8 and 9 (`STEPS`: elements can't lie at so shallow a slope, so the steps are the slope), with a riffle
    1 px proud across the low edge of the upper two. The launder is across the high end (z 12 to 16, y 9 to
    13): walls on three sides, a lip toward the deck 1 px lower, and water (barrel.py's blue) level with the
    lip. The table is 13 px tall at the high end and 9 at the low; x 0 and 15 are empty.
  - Its six main textures are check_valve.py's kind: the table seen from outside each face (`_spill` north,
    `_feed` south, `_east`, `_west`, `_top`, `_bottom`), drawn from the boxes (the nearest at each texel, edges
    lit top left), every face reading vanilla's default uv for where it sits. On top of that: the deck wet
    (`WET`, oak a fifth of the way to blue) with three streams (`STREAMS`, x 4, 8 and 11) that foam where they
    land and carry on down the steps', riffles' and lip's north faces; dark ore sand (`ORE`) in the row against
    each riffle's upstream side and thinning in the next; pale tailings (`TAIL`) trailing off the low step; iron
    bolts through the beams and the launder's ends.
  - A face that isn't the nearest thing in its view and has another material over it (a sill's top under the
    deck, the deck's underside over the sills) reads its own material's plain texture, a tone down:
    `washing_table_frame`, `_wood` (board joints every 4 px), `_iron`. `face_source` decides, and the script
    prints which faces those are. Faces flush with the block's edge are culled.
  - `tin_concentrate` is lumps.py's (vanilla's sugar heap in cassiterite's dark browns alone, four glints).
  - `check()` asserts the spill end meets `facing` and the launder is opposite in all four states, the height,
    every texture and uv, nothing green or orange, and the icon clear of the slot's edge. The sheet
    `_washing.png` has every texture, the table traced from both ends, above, level and below, all four
    facings, two side by side against a stone block, the item, and the icon beside `crushed_cassiterite`.
- `tools/textures/gears.py`: the shaft's and cogwheels' flat item icons: the shaft and the cogs' discs oak, the
  teeth spruce, as the blocks are. The shaft is vanilla's stick (`rod`: its slant, rows and shading, measured),
  told from a stick by being 4 px across where the stick is 3, cut square at both ends and the pale oak of the
  block; joinery.py's is the same rod in dark oak with two iron hoops a pixel proud. `WOOD` (spruce) and `OAK` are five of vanilla's planks' seven tones each;
  `WOOD` is shared by `rope_drive.py`, `large_pulley.py`, `step_up_gearbox.py` and `take_up.py`, so run those
  again after changing it.
- `tools/textures/kinetics.py`: the plain kinetic parts as one family, with their models (written by the script
  into a folder that mirrors `assets/concord`, so copy them too), and the tachometer's icon.
  - One timber: what turns on the axle's line is oak (every axle is vanilla's stripped oak log, by name, read a
    texel a pixel: joinery.py's `axle` is the box every rotor has, [6, 0, 6] to [10, 16, 10], its long faces
    the log's columns 6 to 10 and its ends the middle 4 x 4 of the end grain, so a line of shafts runs on as a
    log's side tiles; the whole log on a 4 px face squashed the grain. The script writes `shaft_rotor` too. A
    cogwheel's disc is oak boards), what holds or
    frames it is spruce (casings, teeth, paddles, stocks, sail frames). One iron, blocks.py's (the joinery
    straps'), for jaws, ratchets, nails and plates. The palettes (`OAKP`, `SPRP`, `SOAK`, `SSPR`, `STONE`,
    `WOOL`) are vanilla's own tones, measured from the client jar, and `planks`, `stripped`, `cloth` and `ashlar`
    lay them out by vanilla's rules (a plank is a light row, two going darker and a dark seam, with a butt
    joint a board) but draw them afresh: no vanilla pixel map is in the script.
  - `casing` is joinery.py's gearbox in spruce: a 2 px stripped spruce frame (posts through, rails butting, an
    oak peg in each corner where joinery has an iron strap) round a sunk panel of boards, lit from the top
    left. A bearing is the same on every block: a round block, a 1 px oak bush, a dark bore the shaft's 4 x 4
    (`bearing`). `gearbox_side` and `gearbox_end` are the casing with a bearing (boards upright, and across);
    the windmill's back, the fantail's underside and the couplings' ends read `gearbox_end`, and the plain
    step-up gearbox, the windmill's sides and the fantail's top read `casing`.
  - The clutch and freewheel are one box whose four sides read one texture drawn with the input at its top,
    turned on each face (up 0, down 180, east 90, west 270) so the top is toward `facing`. `clutch_side` shows
    a dog clutch through a window (`WIN`): the fixed jaw on the input's shaft, the sliding jaw meshed with it,
    a lever with a brass knob level with its groove; `clutch_side_off` has the sliding jaw and lever 2 px
    further from the input and the shaft bare between. The models don't tell `slipping` apart, as before.
    `freewheel_side` is a ratchet drum whose two chevrons point from the input to the output (as the check
    valve's arrow does), with its pawl; `locked` doesn't change the model, as before.
  - The wall bearing's sides stay vanilla's `stone_bricks` by name, so it is the wall it is built into;
    `wall_bearing_end` is a dressed stone in stone bricks' tones with a round iron plate, four bolts, the
    bush and bore.
  - The plain cogwheels keep their boxes (joinery.py copies the tooth bars, and the script reads them back
    from the repo's models), but their faces now read by where they sit, as the joinery ones do: `cog_face`
    the block from above, `large_cog_face` 32 x 32 over -8 to 24 (oak boards, a darker arris all round, four
    spruce battens pegged on in a # round the shaft), `cog_side` rows heights (6 to 9), `cog_teeth` joinery's
    atlas in spruce. Before, each face squeezed a whole vanilla plank texture on.
  - The water wheel: `paddle_side` is spruce boards along the axle with two battens nailed across (the block's
    ends are vanilla's spruce planks); `wheel_paddle` reads it by where it sits. `wheel_spoke` (the windmill's
    stock and the sail's hem bar too) has one tone a row (rows 0-1 the sides, 2-3 the top, its end at
    0..1, 4..5), since the renderers stretch it along its length.
  - The hub (`models/block/wheel_hub.json`, which `WheelRenderer` turns onto the axle for every axis; the
    block's own model `water_wheel` only parents it, for the item and particles) is a built-up drum, the
    owner's pick of three: the shaft's own box in vanilla's stripped oak ([6, 0, 6] to [10, 16, 10], so
    shafts meet it) through a drum of spruce staves 12 px across and 14 long (y 1 to 15), round by four
    stepped boxes (`jn.boxes(HUB)`, x and z from 2 to 14). `wheel_hub_side`'s rows are heights: staves
    along the axle, two iron hoops painted on (rows 3-4 and 11-12, a rivet a stave, a row of shadow
    under each). `wheel_hub_end` is the drum from above: eight staves round a boss, a dark arris, the
    axle's place in the middle; outside the round it is the arris's tone, so nothing is clear. Every
    face reads by where it sits. The spoke's box starts on the axle's line, so it is buried in the drum
    and comes out through the staves 6 px out (4 to 6 on the diagonals), between the hoops; nothing in
    the renderer needs to change. The model's parent is `minecraft:block/block` (it had none, so the
    item lay flat and untilted in a slot). The sheet `_wheel_hubs.png` reads the written model back and
    traces whole wheels at radius 1 and 2, the spokes leaving the drum, the hub between two shafts, on
    each axis and as the item, then the last commit's hub and the two ways not picked (`hub_others`,
    drawn for the sheet only).
  - The windmill is a `cube`: `windmill_front` north (the windshaft's end in an iron band, on the casing), the
    bearing south where the axle comes out. `sail_side` and `sail_end` are white wool laced into a spruce
    frame with a lath across; `windmill_sail` is laid out for the sail model's own uv (rows 0-6 the cloth, row
    0 against the stock, a lath every 8 px; row 7 its edge). `fantail_side` is eight vanes round an iron boss
    in a round opening. `baffle` is the frame with louvre boards, a clear row under each (cutout).
  - `tachometer` (`item/generated`; it was vanilla's clock itself) is vanilla's clock's outline in blocks.py's
    brass with a cream dial, ticks, a needle and a red top of the scale (`TACHO`, a pixel map).
  - `check()` asserts nothing is green or orange, only the baffle has holes, every model names a texture
    that exists and keeps its uv inside it, the clutch's two states differ, the hub's axle is the shaft's
    box and its drum stays inside 2 to 14 with the spoke leaving between the hoops, and (with the jar) each palette
    is in vanilla's texture and the tachometer has the clock's silhouette. The sheet `_kinetics.png` (needs
    numpy and git: "before" is the last commit) has vanilla's materials beside the script's, each block's
    faces and cube before and after, a line of shafts through a wall bearing in a stone brick wall into a
    gearbox, clutch and freewheel, a wheel, a windmill without and with its fantail (what a renderer turns
    is shaded gently, as the tracer shades by face name), and the icons at 1x, 2x and 6x.
- `tools/textures/joinery.py`: the joinery tier of the kinetic parts, and its models (rotors, block and item
  models, all written by the script, so copy them too). The rotors copy the plain rotors' tooth bars box for
  box from their models (so they mesh with plain cogs and the half-tooth offset holds), textured as cherry
  (`joinery_cog_teeth`, an atlas: top, sides, end grain). The body stays inside the plain disc (y 6 to 10) but
  is round, of stepped boxes, so every tooth shows; four clasp arms stand 0.5 px proud of each face, crossing
  in a square round the shaft, with dark windows between them and a rim of felloes. Its faces read
  `joinery_cog_face` (16 x 16, the block from above) or `joinery_large_cog_face` (32 x 32, x and z from -8 to
  24) by where they sit; `joinery_cog_side`'s rows are heights (6 to 9 the edge, 5 and 10 the arms). The shaft
  is vanilla stripped dark oak (`axle`, a 4 px strip of the log a texel a pixel, as the plain one) with two wrought iron hoops (`joinery_hoop`) 0.5 px proud at y 3.5 and 11.5, so
  they stay 8 px apart down a line; the cogs carry the same shaft. The gearbox is a `cube_column`: a dark oak
  frame round a sunk board panel, iron straps over the corners and a thin cherry bush round a bore the shaft's
  size (`gearbox(end, bearing=False)` leaves the bore out, for the step-up gearbox). Icons as gears.py's, in dark oak with cherry teeth (the shaft's is gears.py's `rod`, hooped). The rope pulley (`joinery_rope_pulley_rotor`) takes
  rope_drive.py's circles, so its disc, groove and hub are box for box the plain pulley's and the rope sits the
  same; in dark oak, the hub's sides an iron band with rivets, the joinery shaft through it, and 1 px clasp arms
  0.5 px proud of each face in a # round the hub (their sides read `joinery_cog_side`). `joinery_rope_pulley_face`,
  `_side` and `_groove` are laid out as the plain pulley's; the felloe ring is darker than the arms so the #
  reads. The sheet ray traces the plain and joinery parts side by side, cogs meshing from above and a line of
  shafts into a gearbox (vanilla textures from the resources jar in `build/moddev/artifacts` when it's there);
  `_joinery_rope_pulley.png` puts the two pulleys side by side, turned along x with a stand-in rope.
- `tools/textures/rope_drive.py`: the rope drive. The pulley's rotor (`models/block/rope_pulley_rotor.json`,
  written by the script from the same pixel circles as its textures, so copy the model too): a 14 px wooden
  disc, 4 px thick, with a V groove (the middle 2 px set in 1 px, dark), a round hub with an iron band 1 px
  proud of each face, and the vanilla stripped oak shaft through it. Its faces read their textures in block
  space: `rope_pulley_face` is the pulley from above (rim, four spokes, hub), `rope_pulley_side`'s rows are
  heights (5 and 10 the hub, 6 and 9 the flanges, 7 and 8 the groove), `rope_pulley_groove` the groove's
  walls. No light from one side on it, so nothing spins with the wheel. `textures/entity/rope.png` is the
  drive rope: three strands laid right-handed, four identical 4 px columns (one per face of the rope's
  square tube, the lay running on round the corners), repeating every 4 rows so it scrolls along v. Item
  icons: the pulley face on, and `drive_rope`, vanilla's lead (`LEAD`, where its sprite has each tone, measured)
  in the rope's hemp, whipped with tarred twine where the lead has its grey knot. The sheet ray traces the model (numpy).
- `tools/textures/large_pulley.py`: the large rope pulley, plain and joinery, with its rotors, block models,
  blockstates and item models (written by the script, so copy them too). The small pulley at twice the size,
  built along Y and turned by KineticRenderer: a disc 28 px across (x and z from -6 to 22) and 4 px thick
  (y 6 to 10), a V groove 2 px deep in its middle 2 px so the rope (1.6 px thick, 13 px out) sits in it, a
  hub 8 px across 1 px proud of each face, the shaft through it. Its textures are 32 x 32 at a texel a pixel,
  covering -8 to 24: `*_large_rope_pulley_face` the wheel from above, `_side` rows as the small one's (16 - y)
  and columns along the face, `_groove` the flanges' inner walls. The plain wheel has eight spokes painted
  on (spruce, an iron-banded hub), the joinery one dark oak with 2 px clasp arms 0.5 px proud in a # (eight
  ends to the rim; their sides read `joinery_cog_side`) and joinery.py's hooped shaft. The block model is
  the rotor (only its particle shows) and the blockstate rope_pulley's. Icons fill the slot (the small
  pulley's are 14 px). `check()` asserts the rope sits between the groove's bottom and the rims and every
  uv stays in its texture. The sheet turns both along x beside a small pulley, each with a stand-in rope.
- `tools/textures/step_up_gearbox.py`: the 2:1 step-up gearbox, plain and joinery, with its models,
  blockstates and item models. The casing is the gearbox's (kinetics.py's `casing`, which has no bore; the
  joinery's `joinery_step_up_gearbox_side` and `_end` are joinery.py's gearbox drawn with `bearing=False`,
  so no bore shows where there's no shaft), the long sides turned so the grain runs along the shaft. Each
  end is a 2 px frame flush with the block round a panel sunk 1 px; the bosses stand off the panel flush
  with the frame. The fast end (north in the model) has a small brass collar round the shaft's end, 6 px
  across; the slow end a 10 px bearing block (spruce, or cherry banded in iron) with four iron bolts. The
  bosses' textures are the end seen from outside, lit from the top left; row 0 and column 0 are their
  edges. The blockstate turns north to `fast` (x 90 down, x 270 up, y for the sides); `check()` asserts it.
  The sheet traces every blockstate from above and below and a line of shafts through each tier.
- `tools/textures/take_up.py`: the rope drive's take-up, and its model (`models/block/take_up.json`, written
  by the script, so copy it too). A cast iron plummer block on a slide: a bed with two rails, the housing
  (foot, body, an ear each side at the parting line with a steel nut, the cap and crown, a brass oil cup on
  top), a brass bushing 1 px proud of each end, and a square adjusting screw from the body through a bracket
  to a hex head at the bed's edge. The model is along Y with the base on its north (-z) side, which the
  blockstate's x=90 turns down; the script lays it out as it stands for axis=z and turns it back. The middle
  4 × 4 is clear for the shaft (`KineticRenderer` draws it); the bore is lined 0.1 px outside it so they never
  share a plane. The iron faces read `take_up_top`, `_end`, `_side` (stored turned) and `_bottom` by where they
  sit in that world view; brass and steel are small atlases. The icon is the take-up end on, a pixel map. The
  sheet ray traces the model turned for axis=z, with a stand-in shaft (`render_model` takes `up` and `shade`).
- `tools/textures/pump.py`: the pump's faces (green in, orange out, an arrow along the sides).
- `tools/textures/ports.py`: the flue port, the pipe port and the intake, with their block models (written by
  the script into a folder that mirrors `assets/concord`, so copy them too; the item is the block model and the
  blockstates are by hand). One family of iron fittings set in vanilla's materials, every face alike, since a
  pipe or flue may meet any face.
  - What they share: `ring` (a square iron ring 2 px wide, its outer line lit along the top and left and dark
    along the bottom and right, a bolt in each corner with its shadow under it), `bore` (the opening: deepest
    under its top and left edges, a lit lip at the bottom and right, as the kiln vent's hole) and `IRON`, the
    seven tones of vanilla's hopper and cauldron (measured), which flues.py draws the flues, dampers and
    valves from too.
  - The ports' walls are vanilla's own textures by name (`minecraft:block/bricks`, `stone_bricks`), so a
    resource pack's carry through. The model is two boxes in one place, the wall and then `#overlay`, as
    vanilla's grass block lays its side overlay, `cutout_mipped` so the wall keeps its mipmaps. `flue_port`
    and `pipe_port` are only the overlay, clear elsewhere: the collar (3 to 12 round a 6 px warm black bore,
    the medium flue's; 4 to 11 round a 4 px cool black bore, the medium pipe's), its shadow under and right
    of it as one flat tone (`cast_shadow`: an overlay can cover the wall, not darken it), and on the flue
    port specks of soot over the collar.
  - `intake`: the ring at the block's edge, three upright bars in vanilla's iron bars' tones with a cross bar
    behind them, clear between (the model is `minecraft:cutout`, so the water it holds shows), and a
    green arrowhead on each side of the ring pointing in: an inlet, as on the pump.
  - The kiln vent and tuyere are not overlays: their soot and shadows darken the brick under them by
    degrees, which a cutout can't, so their faces stay kiln.py's redrawn brick.
  - `check()` asserts the overlays are whole inside the collar and clear 3 px away from it, have no green or
    orange and look the same turned, the intake's edge is whole, its grille centred, and its only colour four
    green arrowheads. The sheet `_ports.png` (needs git: "before" is the last commit) has each port before,
    its overlay, and the overlay on vanilla's wall, the kiln vent, tuyere and pump inlet beside vanilla's
    stone bricks, hopper and furnace, each block alone, each port in a wall of its vanilla block beside a
    furnace and face on in a 3 x 3, the intake on gravel beside a hopper dry and holding water, and the items
    as a slot shows them at 1x and 2x on three grounds.
- `tools/textures/flues.py`: the flues, their dampers and the pipes' valves, with the flues' models, item
  models and blockstates (written by the script into a folder that mirrors `assets/concord`, so copy them
  too). The valves' models and textures are drawn here but written by pipes.py.
  - A flue is square sheet iron in ports.py's `IRON`. `flue_<size>` is the block face on with all four
    arms open, a cross, and every face of the core, arms and collars reads it by where it sits (the uvs are
    written out), so sheets and seams line up however a part is turned: the core a lapped panel with a rivet
    in each corner, an arm plain sheet lighter down its middle, a collar band at each edge. The arm model
    has a collar box 1 px long and 1 px proud at the block's edge, so two sections meet in a 2 px collar;
    its end reads `flue_<size>_end`, the rim round a sooty bore, which shows wherever an open side meets
    nothing. The item is a length standing up with a collar at each end.
  - A damper or valve not fully open is a body (a cube 2 px wider than the flue or pipe: ports.py's ring
    and bolts round a sunk plate; `flue_<size>_damper`, `valve/body_<width>`) and a handle. How far the
    handle stands out is how far open it is: 3 px at three quarters, 2 at a half, 1 at a quarter, flat on the
    body when shut, with a small red mark. Fully open has no model, as before. The damper's is a steel pull,
    a bar on a rod (`flue_<size>_pull`, an atlas); the valve's a steel handwheel on a rising brass stem
    (`valve/wheel_<4|6|8|10>` and `_shut`, read by where the wheel sits, row 0 its edge; `valve/stem`).
    These replaced flat cubes of yellow, orange, red and black concrete.
  - `handle_parts` writes the blockstate entries: the body for 0 to 3, and each step's handle on the first
    side that isn't open (up, north, south, east, west, down), turned from the model's up. With all six
    sides open there is only the body. A large flue's pull at three quarters and the widest pipes' wheels
    stand a little past the block.
  - `check()` runs every flue state through the blockstate (one body and one handle on a shut side unless
    fully open), asserts no green or orange, red only as a mark, and that every face reads drawn texels. The
    sheet `_flues.png` (needs numpy and git) has vanilla's hopper, cauldron, iron block and anvil, the
    textures, a run with a bend and an open end before and after in each size, every damper and valve step
    before and after on level runs, up a chimney and a riser, on a tee and with all sides open, each port in
    a 3 x 3 of vanilla's wall, a flue and a pipe into their ports, and the items.
- `tools/textures/check_valve.py`: the check valve, and its model, blockstate and item model (written by the
  script, so copy them too). A plain cast iron swing check (pump.py's iron) inline in a medium pipe: built with
  the outlet north, a flange 6 px across and 1 px thick flush with each end and a neck the pipe's size (6 to 10)
  to an 8 px body, rounded by a box set in 1 px at each end and one under it; on top a bonnet flange
  overhanging 1 px each side with three bolts a side, and a cover. Its six textures are the valve seen from
  outside each face (`_outlet`, `_inlet`, `_right` and `_left` with the outlet that side, `_top`, `_bottom`),
  every face reading vanilla's default uv for where it sits, and drawn from the boxes (the nearest box at each
  texel, edges lit top left), so model and textures can't disagree; faces another box covers are left out.
  A cast arrow, rubbed bright, points to the outlet on both sides, the cover and the underside, so it shows
  from every side whatever the facing. The blockstate turns north to `facing`; up is x 270 and y 180, so a
  vertical valve's bonnet is always north. `check()` reads the arrows back out of the textures through the
  written model and blockstate: in all six states they point to the outlet and show on all four sides, and
  only the outlet and inlet faces have anything flush with them. The sheet traces every facing from above
  and below, the valve between two medium pipes along z and up a vertical run, and the item.
- `tools/textures/gasholder.py`: the gasholder's top and its five sides (`gasholder_side_0` to `_4`,
  the brass gauge strip filled by quarters); its blockstate and `cube_column` models are by hand.
- `tools/textures/stop_valve.py`: the stop valve, and its two models, blockstate and item model (written by the
  script, so copy them too). A cast iron globe valve in check_valve.py's style and scale (it borrows that
  script's uv and view helpers), pump.py's iron, the boiler's red paint and brass. Built along z with the
  spindle up: the same end flanges and necks, an 8 px globe rounded by inset boxes, a square bonnet flange
  with four bolts, a gland, and a red handwheel 10 px across (an eight-sided rim on a two-spoke cross, a
  hub boss, 1 px thick at y 13, overhanging the body 1 px). Rising stem: open, the brass spindle stands
  2 px up through the hub to y 16 (a brass dot from above); shut, there is no spindle box and the hub is
  red. Faces read the views by where they sit: `_end` both ends, `_side` both sides (both drawn with the
  open spindle; the shut model has nothing there to read it), `_top` and `_bottom` drawn without the wheel
  so nothing under it reads red, and `_wheel` the wheel from above for its top and underside. The
  blockstate turns by `axis`: z as built, x by y 90, y by x 90 (the spindle north, as StopValveBlock's
  shapes have it), each `open` to `stop_valve_open` or `_shut`. The item is the open valve along x, its
  boxes turned by hand (tops and bottoms by a face rotation). `check()` asserts the ends lie along the axis,
  the spindle points where the shapes put it and only it is flush off the axis, and traces the item against
  the turned block model. The sheet traces all six states from above and below, open and shut in a medium
  run along x and up a vertical one, and the item.
- `tools/textures/tank.py`: the tank, a sectional cast iron tank, open topped, and its models and blockstate
  (written by the script, so copy `textures/block/tank`, `models/block/tank`, `models/block/tank.json` and
  `blockstates/tank.json`). Blocks of one vessel join: each outer face shows the frame only on the edges where
  the vessel stops. 48 textures, `{side,top,bottom}_<mask>` in `textures/block/tank`, the mask four digits for
  the texture's top, right, bottom and left edges (1 framed). Sides are plate (pump.py's iron, a calm mottle)
  with an angle up each outer corner, a lipped rim along the top and a foot along the bottom; a joined edge
  is a faint lap with two bolts, drawn only on the left and top so each joint has one. The top is a rim round
  the outer edges and 2 px of inside wall (dark on the north and west, catching the light on the south and
  east) into a dark inside; the bottom plate in a plain band. Every pixel depends only on the edges within
  4 px of it. One one-face model per texture (sides drawn north and turned by y); the blockstate is
  multipart, a part per face and mask on the face's own direction false and its four edge directions.
  `models/block/tank.json` is the lone tank, a cube, for the item. `check()` runs all 64 states through the
  written blockstate and models (from vanilla's FaceInfo, not the script's tables): one part per outer face,
  framed exactly toward the directions that are false. `_tank.png` traces a lone tank, a column of three,
  2 x 2 x 2, 3 x 3 x 2 and a box beside a lone tank, from above and below.
- `tools/textures/boiler.py`: the steam boiler. `boiler_shell` is wrought plate (the iron ramp shifted
  blue and a step darker, so the cast iron and brass fittings stand off it), faintly streaked as rolled,
  its edges lap seams (lit lip top and left, shadow bottom and right) with a rivet row inside each, so a
  wall of them reads as riveted plates. The fittings sit on that plate: `blowdown_valve` (a brass plug cock, an iron lever across it), `boiler_front` (the controller's
  face, the rest of it shell; `orientable`, the blockstate uvlocked so its top matches the shell beside it)
  a brass-bezelled pressure gauge with a red line on a pipe with a gauge cock, and a gauge glass half full
  of water; `boiler_feed` a cast flange with a brass check valve's hex cap; `steam_valve` the flange under
  a red handwheel; `safety_valve` a lever valve side on (pivot post, lever, brass valve, hanging weight).
  The item `fusible_plug` is a brass plug standing up, the tin core in its hex head, threads under. The
  sheet shows the shell tiled, a mock boiler wall and cubes.
- `tools/textures/firebox.py`: the firebox, a fire brick box (the oven's brick and mortar) in an iron angle
  frame. `firebox_side` has a 2 px band on all four edges, `firebox_side_mid` only top and bottom (tiles along
  x); `firebox_front` and `_on` put a cast iron door (hinged left, a brass-knobbed latch, an air register of
  two slots) in columns 3-12, its gaps and slots glowing when lit; `firebox_top` is a 2 px ring round a brick
  cap, `firebox_top_mid` the cap alone; `firebox_bottom` plain brick. The block model cuts each face into
  strips (2 px edges, the middle 12) and takes each from the lone or the joined texture, so a merged grate is
  one box with one outline: the bands are always 2 px, the middles of side, side_mid and front are the same
  outside the door, and the top's ring is one tone and the whole of top_mid the same turned by any quarter
  (the model turns its top strips; so the cap has no light from one side). `check()` asserts all of it. The
  sheet cuts a row of three, a lone one and an L shaped grate as the blockstate does.
- `tools/textures/blower.py`: the blower, a hand or shaft driven fan. A round iron scroll casing (pump.py's
  iron) between two oak cheeks on a dark oak base; a plain `cube`, the model by hand. `blower_front` (north, the
  nozzle: a square outlet flange round a dark bore) and `blower_back` (south: a gear case with the pump's shaft
  socket); `blower_west` and `_east` the scroll side on, seen from outside, widening round to a duct that runs
  out to the nozzle (left on west, right on east), a dark eye with a hub, and the hand's crank on the west;
  `blower_top` the casing's crown with a riveted inspection lid and a lifting handle, its upper edge north where
  the duct runs out; `blower_bottom` boards on two skids. The blockstate turns north to `facing`, the way the
  nozzle points. `check()` asserts nothing is green or orange and that front and back, west and east differ.
  The sheet `_blower.png` has the faces, a cube from the front and from behind, and the block at a brick wall.
- `tools/textures/engine.py`: the steam engine, and all its models, blockstates and item models (written by the
  script, so copy them too). A Victorian mill engine: cast iron painted maroon (not green, which means inlet), a
  gold line on the big panels, bright steel rods and bars, brass bands, glands and balls, the cylinders lagged in
  oak strips. Most faces read their texture by where they sit (x or z across and 16 - y down, or x and z from
  above), so `engine_bed_*`, `cylinder_*_side`/`_end` and `crosshead_guide_*` are views of the block and must agree
  with the boxes in the script; small parts read regions of the shared atlases `engine_steel`, `engine_brass`,
  `engine_iron` and `engine_paint`. The bed (shaft along x, y 90 for z): a plinth, a standard each end with the
  main bearing round a steel shaft stub, top rails, an open crank pit with the crank throw up. The small cylinder
  stands on corner feet (they land on the bed's standards either way round) with its rod 2 px down into the bed
  to the crank pin; `small_cylinder_lying` is turned by x 90 (rod south or west, pads to the floor). The large one
  fills the block and is one model turned for every axis. The cylinders' blockstates are multipart: the body by
  `axis`, then by `inlet` the valve chest (`*_cylinder_chest`, drawn on the north face) and the exhaust
  (`*_cylinder_exhaust`, drawn on the south), both turned so north goes to the inlet, so the exhaust is always
  opposite. Both sit centred on the face, where a pipe meets them. The chest is a maroon box with bolts and a
  brass boss with a dark bore (`cylinder_small_chest`, `cylinder_large_chest`; on the large one the chest stands
  1 px out of the block and the boss 2 px); the exhaust a smaller plain iron flange with a dark bore
  (`cylinder_exhaust`), grey so inlet and exhaust tell apart at a glance. The items are the body standing with
  the chest north and the exhaust south, one model each. `check()` asserts every valid axis and inlet puts the
  chest on the inlet face and the exhaust opposite. The guide
  runs along z: base, four posts, two slide bars, a brass-slippered crosshead and a 2.5 px rod the cylinder's
  rod pokes into. The governor: base plate, gear box, a frame across z, spindle, two brass balls on arms
  out in x. `flywheel_rotor` (about Y, 46 px across) has a 16-sided rim with a turned iron face, eight arms
  (models turn only by 22.5 degrees, so not six) and a hub, no light from one side; `flywheel` is its hub
  and shaft alone, the still part. The icon is the wheel face on. The sheet `_engine.png` ray traces each
  block both ways, each cylinder through its blockstate (axis y with inlet north and east, z with up and east,
  x with north) from both sides, and a two-bed engine (joinery.py's tracer).
- `tools/textures/condenser.py`: the condenser and steam trap, their models, blockstates and item models,
  in engine.py's maroon, steel bolts and gold lines (it imports them). The shell is a drum lying along
  its axis (long faces `condenser_shell`, gold lines along it, a low bolted flange at each end, so a row
  reads as one drum in rings; ends `condenser_tube_plate`, brass tube ends in a bolted ring). The water
  box is a domed bolted cover with flanged branches on its inlet face (a blue-grey neck) and the
  opposite (dull red), turned by `inlet` as the cylinder's chest is; the branches stand 3 px past the
  block. The hotwell has a gauge glass a third full and an outlet flange low down. The trap is plain
  grey cast iron (it sits on the mains): a pot [3,3,3]–[13,13,13] with a flanged stub toward `steam`.
  Run from the repo root; its `check()` asserts every branch and stub lands on the right face.
- `tools/textures/test_gear.py`: the creative test blocks' one texture for all faces (liquid and gas
  sources and sinks, the heat source, the test engine and test load). One iron frame with a sunk
  well; sources have orange arrows out of every edge, sinks green arrows in and a grate; the heater
  a glowing element. The engine is a drive gear on the shaft's end (orange, out), the load a brake
  drum with a wooden block clamped on each side (green, in). Those two are their shaft face only
  (`north` in the model, turned by `facing` in the blockstate); their other faces are `*_side`, a
  shut plate with an orange or green band.
- `tools/textures/pipes.py` (run from the repo root; with no argument it writes into `src/main/resources`
  and the lang file, with a folder it writes the same tree there instead, to compare before copying in):
  every liquid pipe's blockstate, models, loot, tags and names from `sim/flows/PipeMaterial`, the
  reducer's, the valves (flues.py's models and `textures/block/valve`, a set a width), and the textures: `block/pipe_<material>.png` (a plain noisy metal from a five-step ramp:
  wrought iron the boiler's blue plate, cast iron near black, lead a dull blue-grey, copper; a bored log
  wears vanilla's oak log). Plain on purpose: placeholders a step up from the copper block the pipes wore.
  The three metals' icons (`item/pig_iron`, `wrought_iron`, `lead_ingot`) are ingots.py's; pipes.py writes only
  their item models. Copper pipe is made of the game's own ingot, smelted in the shaft furnace.
- `tools/textures/ingots.py`: every ingot and billet icon (`tin_ingot`, `bronze_ingot`, `lead_ingot`,
  `wrought_iron`, `pig_iron`, `copper_billet_hot`, `bronze_billet`); their item models are `item/generated`, by hand.
  The copper billet's model is the game's own `item/copper_ingot` with `copper_billet_hot` (only the heated
  pixels) as a second layer, so none of vanilla's sprite is in the repo and a resource pack's ingot carries through.
  - An ingot is vanilla's ingot: `PLAIN` is where vanilla's iron ingot has each of its eight tones (0 the
    outline under and right, 2 the outline over and left, 3 and 4 the long side in shade, 5 the near end, 6
    the top, 7 its front rim), measured from the client jar, and each metal is that map in its own ramp of
    eight laid out as iron's (`INGOTS`: an icon a line). Tin is a pale silver-white gone blue, so it tells
    from iron's neutral grey; bronze tools.py's golden brown, between vanilla's copper and gold; lead
    pipes.py's dull blue-grey, darker than iron; wrought iron pipes.py's blue-black; pig iron its cast iron,
    lifted a little to stand off netherite.
  - A billet is its metal's ingot with the far (right) end at working heat (`BILLETS`: a billet a line).
    `along` is how far along the bar a pixel is (the top face as a slanted grid, the long side as the rim
    above it); from `HOT_FROM` to `HOT_TO` the metal goes through dull red, red and orange to a yellow tip
    (`HEAT`), each pixel glowing as bright as its own tone and the shaded ones lagging redder, so the
    ingot's shading carries on into the glow. Before `HOT_FROM` it is the ingot, pixel for pixel. The copper
    billet's ingot is vanilla's copper ingot: `MOTTLED` is that sprite's own layout and `COPPER` its tones,
    both measured, so the cold end is the ingot it was made from.
  - `check()` asserts vanilla's silhouette and that `PLAIN` in iron's tones is iron's ingot (when the jar is
    there), nothing green, each ramp dark to light, a billet cold over at least two fifths and at its near
    end, changed only past `HOT_FROM`, its tip yellow, tin bluer than iron and lead darker. The sheet
    `_ingots.png` is one inventory row (vanilla iron, tin, lead, wrought iron, pig iron, vanilla netherite,
    vanilla copper, the copper billet, bronze, the bronze billet, vanilla gold) at 8x, in slots at 2x on
    three grounds, and at 1x on each.
- `tools/textures/bloom.py`: the iron bloom, `iron_bloom`, and `hot_iron_bloom_heat`; their item models are
  `item/generated`, by hand. The hot bloom's model is `item/iron_bloom` with the heat (only the heated pixels)
  as a second layer, as the copper billet's is, so the two always match.
  - The bloom is a lump in vanilla raw iron's manner: about its size, its tones spaced as raw iron's are
    (lumps.py's `fit`), lit on top and dark at the foot. The outline is its own (`BLOOM`), one squat mass,
    since six ores already wear raw iron's. It is a dark iron grey, with pits, black slag low down and a few
    glints of bare metal (`MARKS`).
  - The heat is ingots.py's `glow`, hottest right of the middle (`CORE`, `REACH`) and fading to dark crust on
    the left and at the foot; the outline, pits and slag lag behind.
  - `check()` asserts the heat stays inside the bloom and leaves some of it cold, nothing green, and both icons
    well apart from every neighbour on the sheet. `_bloom.png` has them beside vanilla's raw iron, iron ingot,
    coal and flint and our slag, iron ores and billets, at 8x, 2x and 1x on three grounds.
- `tools/textures/clay.py`: the `firebrick` and `fireclay` icons; their item models are `item/generated`
  (firebrick's written by coking.py, fireclay's by hand). A firebrick is vanilla's brick and fireclay vanilla's
  clay ball: `BRICK` and `BALL` are where vanilla's sprite has each of its tones (seven and eight), measured
  from the client jar, drawn in our own ramps (`ICONS`: an icon a line). `BUFF` is coking.py's `FIREBRICK`
  (two brown outlines, the block's three darker tones for the side and near end, its lightest for the top, a
  cream rim), so item and block match; `CLAY` is minerals.py's fireclay ramp, a warm grey-buff a step paler
  than vanilla's grey-blue clay. `check()` asserts each layout in vanilla's tones is vanilla's sprite (when the
  jar is there), each ramp dark to light, nothing green, the firebrick's top well off vanilla's brick, nether
  brick and gold ingot, and fireclay warm and paler than the clay ball. The sheet `_clay.png` is one row
  (vanilla brick, firebrick, vanilla nether brick, the bronze ingot, vanilla gold and copper ingots, vanilla
  clay ball, fireclay, dough, kaolin, vanilla snowball) at 8x, in slots at 2x on three grounds, and at 1x on each.
- `tools/textures/wrench.py`: the wrench's icon, an iron spanner held as vanilla's tools are (`item/handheld`):
  their slant and footprint (columns 2 to 14), vanilla's iron tools' tones (`IRON`, measured: the far outline,
  the lit outline, five greys to white; the prospector's pick's head takes them too), a bar as wide as the
  sword's blade, the jaw opening upward at the top right. A pixel map. `check()` asserts it is grey and inside
  the footprint.
- `tools/textures/pressure_gauge.py`: the pressure gauge's icon and item model (`item/generated`; it was
  `item/handheld`), written into a folder that mirrors `assets/concord`. The tachometer's sibling: vanilla's
  clock's outline and the same dial, but an iron case, the needle up to the left, ticks round to a red last
  quarter and the brass union at its foot. `check()` asserts the tachometer's silhouette.
- `tools/textures/shaft_sheet.py`: draws nothing of its own; two sheets from the other scripts. `_shafts.png`:
  the last commit's shafts over these along x, z and y (shafts, a wall bearing, a gearbox, a cogwheel, the
  wheel's hub), the joinery tier and the pulleys. `_last_icons.png`: shaft, joinery shaft, prospector's pick,
  drive rope, wrench and pressure gauge beside the vanilla sprite each follows, at 8x, 2x and 1x on three grounds.
- `tools/textures/soil_probe.py`: the soil probe's icon, a moisture meter held like a tool: a brass-rimmed
  dial at the top right, its needle in the blue (wet) arc, and a pointed steel rod down to the bottom
  left with soil on its tip. A pixel map; the rim is shaded by its angle to the light.
- `tools/textures/tools.py`: the metals' ramps and the tools' icons. The ramps are seven tones each (a dark
  edge, five, a pale highlight): `COPPER`, `BRONZE` (a golden brown, yellower and a little darker than copper,
  well short of gold) and `TIN` (a pale silver-white, a little blue); the tools take them from here (the
  ingots have ramps of their own in ingots.py, laid out as vanilla's ingot). The copper tools (`copper_pickaxe`, `copper_axe`, `copper_hoe`: the
  Copper Pickaxe, Axe and Hoe) are held as vanilla's tools are (`item/handheld`, by hand) and drawn to vanilla's
  proportions so they sit in a row with its tools: columns 2 to 14, the haft a 3 px diagonal from the bottom left
  in the tones of vanilla's stick (measured; not blocks.py's oak), drawn by rule. Each head is a pixel map laid
  over it in pipes.py's copper (the ingot's), the size of vanilla's, with a 1 px outline (paler on the lit side,
  dark on the far side) and a pale highlight, lit from the top left: the pick a thin arc over the haft's end, the
  axe an ordinary axe (the blade to the upper left, a short poll to the lower right), the hoe a narrow blade out
  to the upper left. The bronze tools (`bronze_pickaxe`, `bronze_axe`, `bronze_hoe`) are the same maps in `BRONZE`
  (`TOOLS` names a head, its haft's row and its ramp), their models `item/handheld` by hand too. `check()`
  asserts nothing is green, each keeps vanilla's footprint, and each bronze tool has its copper twin's shape.
  Given a second folder of vanilla's item textures (unpacked from the resources jar in `build/moddev/artifacts`,
  outside the repo), the sheet `_tools.png` puts each between two of vanilla's at 8x (stone and iron for copper,
  gold and iron for bronze), and all of them in inventory rows at 2x on three grounds and at 1x.
- `tools/textures/smithy.py`: the forge and the smith's anvil, with their models, blockstates and item models
  (written by the script into a folder that mirrors `assets/concord`, so copy them too). The billets and ingots
  are ingots.py's; this script only shows them on its sheets.
  - The forge is a machine, not a controller: the oven's brick (`blocks.oven_bricks`, so it runs on from the
    firebox under it), an `orientable_with_bottom` turned and lit as the oven is (`forge`, `forge_on`).
    `forge_front` has a wide low arch (columns 2 to 13, rows 4 to 13, `MOUTH`) over a stone sill, a heap of
    charcoal in it (`HEAP`), soot above; `forge_top` a rim of eight bricks laid as a pinwheel round a sunk
    10 x 10 bed of charcoal lumps (a Voronoi: each lit on its top left shoulder, dark gaps); `forge_side` the
    bond sooted along the top, `forge_bottom` the bond a tone down. Lit, `forge_front_on` and `forge_top_on`
    are six frame strips at the oven's pace (their `.mcmeta` written too): the gaps and most lumps glow in
    blocks.py's flame, hottest in the middle, a few lumps black, the bricks round the mouth warmed; the flicker
    is a sine that comes round in the six frames.
  - The anvil is a model of six boxes, built for `facing=north` with its long axis along x, the heel west and
    the horn east; the blockstate turns it by y, so it lies across the facing as `SmithsAnvilBlock`'s shapes
    do. A stump [3, 0, 3] to [13, 8, 13]; a foot [4, 8, 5] to [12, 10, 11]; a waist [5, 10, 6] to [11, 12, 10];
    the face [0, 12, 4] to [11, 14, 12]; the horn in two steps out to x 16, its top flush with the face. Faces
    read their textures by where they sit: `smiths_anvil_side` (from the south, x across, rows heights; the
    north faces read it backwards so u stays x), `_end` (west and east, alike), `_top` (from above: the face
    rubbed bright where the hammer lands, a 2 x 2 hardy hole by the heel, the horn greyer), `_stump` (the
    stump's cut top and foot: rings, a check), `_iron` (plain, for undersides and the foot's top). The iron is
    pump.py's a step darker (`DARKIRON`), the bark blocks.py's DARKWOOD, the cut its WOOD. No transparency, so
    no render type. The item is the block model as it is.
  - `check()` asserts nothing is green, the block textures have no holes, the lit strips move and differ from
    the cold faces, every blockstate and model names something written, the anvil stays inside Java's shape
    and every uv in its texture. The sheet `_smithy.png` has
    the forge's faces and cubes cold and lit, the same on a firebox with three frames of each strip, the
    anvil's textures and its model traced four ways, and the billet beside the lead and wrought iron icons.
    The sheet `_bronze.png` has the ingots (vanilla's copper, gold and iron from the resources jar when it's
    there, bronze, tin, lead, wrought iron), then the billets and tools.py's tools, copper beside bronze: at 8x,
    in slots at 2x on three grounds, and at 1x on each.
- `tools/textures/solar_still.py`: the solar still and the salt, with the still's model, blockstate and both
  item models (written by the script into a folder that mirrors `assets/concord`, so copy them too).
  - The still is a basin still, the block's footprint and 10 px tall, with no facing: a pan of oak boards
    (blocks.py's WOOD) lined with pitch, its low wall north (3 px) and its high wall south (10 px), the west
    and east walls 3 px with a gable above. The pane is one box 0.5 px thick turned 22.5 degrees about x at
    [8, 3, 0] (the only shallow angle a model may turn by), rising from the low wall to the high one. Inside,
    from the north: the gutter of fresh water (z 1 to 3, blue), its lip (z 3 to 4), then brine (z 4 to 15,
    grey with a little green, kept clear of the inlet's green) with a pale salt crust round its edge and
    along the lining at the waterline.
  - Faces read their textures by where they sit: `solar_still_side` (north and south walls, rows heights),
    `_end` (west and east from outside, north on the left; the east faces read it mirrored), `_inside` (the
    south wall's lining, its row 6 the bare rail above the pane), `_end_inside`, `_top` (from above),
    `_bottom`, and `_glass` (the pane: a frame, two glazing bars, three lights, condensation streaks each
    running down to a bead at the low edge). `_end` and `_end_inside` are cut to the slope (clear above
    it), each gable being two flat faces, so the model is `minecraft:translucent`, which draws the cut and
    the glass.
  - The item is the block model raised 1.5 px in the gui, as it is low. The gui shows the low wall and
    gutter on the right and the east gable on the left.
  - `salt` is lumps.py's (vanilla's gunpowder heap in white with grey-blue shadows; flour is a sack, so the
    two tell apart by shape as well).
  - `check()` asserts the turned model stays in the block and under 10 px, every uv is in its texture and
    names something written, the glass is translucent, the solid textures have no holes, each gable column
    is solid up to the cut, and the salt keeps clear of the slot's edge. The script prints the bounds. The
    sheet `_solar_still.png` has the textures on a chequer, the model traced five ways (its own tracer:
    blocks.py's with turned elements and faces laid over one another far to near), and the salt on light
    and dark grounds and beside the flour at 4x, 2x and 1x.

- `tools/textures/yard.py`: the well head, the irrigation channel and the stamp battery, with their models
  and the battery's blockstate (written by the script into a folder that mirrors `assets/concord`, so copy
  them too). Vanilla's materials: `COBBLE`, `BRICK` and `MORTAR` are measured from the client jar, the oak
  and spruce are kinetics.py's, the iron blocks.py's.
  - The well head is a `cube_bottom_top`: `well_side` a kerb of cobblestone (`cobble`: stones of mixed
    sizes, lit along the top, dark joints under and right, drawn by rule) under an oak curb 4 rows tall,
    the four beams lapped as a pinwheel, so each side shows one beam's length, the next one's end grain at
    its left and an iron dog at its right. `well_top` looks down the shaft: the curb, the stone lining,
    the dark, a beam across rows 6 to 9 carrying an iron collar with a 4 px bore for the rising main.
    `well_bottom` is the same from inside the shaft, in the dark.
  - The channel is brick with a clay floor; its three models keep their boxes and only name other
    textures. The floor and underside are vanilla's `clay` by name. `channel_side`'s rows are heights: a
    coping of headers in rows 6 to 8 (`JOINTS`, the same from either side and from above), a mortar row,
    a course of stretchers. `channel_inner` (the rim's inside) is the coping in shade with damp clay at
    its foot. `channel_top` is the coping from above in rows 0 and 1 (14 and 15 for the item's far rim);
    its ends are one tone and it has no light from one side, since two rims' tops share each corner and
    the blockstate turns one of them. The water is as it was.
  - The stamp battery is now a `cube` built with the camshaft along z, the blockstate turning it by y 90
    for x (it was a `cube_column` on its side, which lays the sides' texture over). `stamp_battery_end`
    (north and south) is kinetics.py's casing with its bearing, where the shaft comes in.
    `stamp_battery_front` (east and west) is the casing's frame open on two stamps: pale oak stems 2 px
    wide (`STEMS`), the oak camshaft behind them on rows 6 to 9 (the shaft's line), an iron cam beside each
    stem and a tappet on the stem over it, an iron shoe 4 px wide at each foot over the mortar's dull iron
    lip; one stamp is lifted a pixel. `stamp_battery_top` is the casing with a guide beam along the
    camshaft and the two stems' ends; the bottom is `casing` itself. Run it again after kinetics.py's
    casing changes.
  - `check()` asserts nothing is green or orange and nothing has holes, the channel's boxes are the
    repo's, the coping's ends are one tone and read the same from both ends, the bore and camshaft are on
    the shaft's line, north and south lie along `axis`, every texture named is written or there, and
    (with the jar) the palettes are vanilla's. The sheet `_yard.png` (needs numpy and the jar) has
    vanilla's materials, each block's faces and the block before and after, the well on grass with a
    stand-in pipe, a channel run in a field dry and wet, batteries on a line of shafts by a gearbox, the
    workshop beside the Town Hall and the mine, the tables before and after, and the items as a slot
    shows them at 1x and 2x.

No block wears a vanilla texture as a placeholder now. Farmland's in-between looks are
vanilla's own texture tinted (farming.md).

- `coin.py`: the copper coin at its three levels (flat, raised, cut), which `client/CoinModel` puts a design together from;
  another metal is a line in its `METALS`. `coining.py`: the coining bench, three looks; C (the guide frame) is the one in
  the game.
- `tailoring.py`: the tailor's bench, a cutting table with a hide, shears, a reel of thread and a pincushion on it and folded
  hides on its shelf; built with coining.py's `Look`.
- `market.py`: the market (`market_side`, `_top`, `_bottom`; `cube_bottom_top`, no facing) and its counter. The market is the
  controllers' signature, its emblem a pair of scales, on oak boards in vanilla's tones under a red and linen awning (the top
  is the awning from above). The counter (`market_counter_front`, `_back`, `_side`, `_top`, `_bottom`; faces north, to the
  customers) is a body 14 px tall and a 2 px top standing a pixel proud before and behind: oak panels in a dark oak frame under
  the same cloth, and drawers over two shelves on the shopkeeper's side. The ends are flush and the stripes, frame and top
  carry on, so counters stand in a row. It writes a folder mirroring `assets/concord` with the models and blockstates, and
  `preview.png` (needs numpy).
