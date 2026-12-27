# Structures, machines and workshops

`structure/` (`StructureKind`, `StructureKinds`, `Machine`), `settlement/Workshops`,
`WorkshopWork`, `Processes`, `Groups`, `Fuels`; pure `sim/process` (`Recipe`, `Batches`, `Flow`,
`Tasks`), `sim/Works`. The owner's design: adding a structure should be declaring it.

## Kinds

A structure kind (`StructureKinds`) says its controller block, its station blocks (a predicate),
its room rule (NONE, ENCLOSED, EXCLUSIVE), its profession, whether it's nameable and whether it's a
Logistics node. Code asks the kind instead of checking block classes (`Accessories`,
`Naming.nameable`, `Jobs.professionAt`, `Logistics.isWorked`, `Rooms.shared`).

## Recipes and machines

- Recipes are JSON, `data/<ns>/concord/recipe/*.json` (the same shape as `chains.json`), loaded by
  `settlement/Processes`: machine, inputs, outputs (fractional counts allowed), and an effort:
  WORKER (hours of standard work), HEAT (joules at a temperature), BURN (kg of fuel), ROTATION
  (joules). Also "fluids": litres of a fluid a batch (`Recipe.Liquid`, `litres`), apart from the
  items: they come from tanks, never stockpiles, so Flow and the chains don't see them.
- One batch engine for every machine, `sim/process/Batches`; `Recipe.spec()` turns a recipe into
  its batch.
- Machines hold their own stock as block entities (`block/MachineBlockEntity`): the Quern
  (`QuernBlockEntity`), the Kneading Trough (`KneadingTroughBlockEntity`), the Oven
  (`OvenBlockEntity`), and anything a shaft drives
  (`ShaftMachineBlockEntity`: one in, one out, a fixed torque while it works). Menu and screen
  `menu/MachineMenu`, `client/MachineScreen` (drawn in code). Breaking one drops what it held.
  `structure/Machine` is the one view of a machine workshops use (holds, room, put, take, work).
- The quern: by hand, or by a shaft from below (never both). Powered, it puts 300 N·m of friction
  on the network while it has milling to do and nobody turns it (`milling_powered.json`, 1200 J a
  wheat). Its flour is then credited no labour.
- **Recipes in JEI** (`compat/jei/MachineCategory`, the owner's layout, 2026-12-11): a page a recipe
  of `Processes.all()`: inputs down the left, outputs down the right, each a slot with its amount
  beside it (items "×3" or a chance "80%", fluids in litres with what they carry), then the machine
  (a slot: asking a machine's uses brings its pages) and what a batch costs. The structures worked
  out in code (clamp, kiln, beehive oven open and sealed, condenser, tar still, boiler) have a page
  each of a typical cycle, from their own numbers (`worked()`): a new one of those wants a page there. No page has
  prose (the owner's rule): a stream lists what it carries under it with shares (`Part.carrying`), a
  page gives its temperatures ("At 450 °C", "600 °C → 100 °C"), parts it needs are slots.
  The recipes are the server's data, so the pages are there in single player only for now.
- **Nothing works by itself, and water is plumbed or carried** (the owner's design, 2026-12-11, so
  plumbing saves labour as a shaft does). A hand machine outside a workshop is worked by a player stood
  at its open screen (`MachineMenu.broadcastChanges` → `MachineBlockEntity.tend`, each tick; the quern,
  trough and washing table); in a workshop by its workers. A machine's water is *plumbed* when a pipe is
  open toward it or a tank stands against it (`FluidSlot.plumbed`, looked at every 10 s): then it fills
  itself. Not plumbed, in a workshop, its workers carry it: the board's WATER task (`Tasks`, a pail of
  10 L, `FluidSlot.PAIL`) when a slot is down to half, drawn at one of the workshop's tanks
  (`Workshops.tanks`) and poured in (`Machine.thirst`, `carried`, `pour`); a pail an hour counts as an
  item carried in `Workshops.wanted`. Not plumbed outside a workshop, it gets no water. The "dry"
  problem shows only when nothing can be done (plumbed and still short, or no water in the workshop's
  tanks). Game tests: `WorkshopTests.aWorkshopCarriesWaterToItsTrough…`.
- The kneading trough: a hand machine (trains baking), 3 flour and 0.5 L of water to a dough in
  0.03 h (`kneading.json`). It holds up to 4 L of fresh water (`Thirst.FRESH`); short of a batch's
  water it doesn't start one. That water is a `block/FluidSlot` (the fluid slot any machine can have: a fluid by id, the
  litres it holds, filled from tanks of it as above; `LiquidStores.draw`). A pipe run to the machine
  fills it too (the owner's ask, 2026-12-11, for the same choice as shaft or hand): the machine is a
  `PipeFeed`, a sink of up to 0.5 kg/s while its slot has room and the pipes carry its fluid (water:
  fresh), set each tick by `liquid/FluidPorts`; the trough on any side, the washing table on any but
  underneath. A pipe set against one opens toward it (`PipeBlock.joins`). And `Machine.dry()` is how
  the workshop hears of it. The workshop screen's problems say so ("dry"). Its own screen shows its water in a `FluidTray`
  (data 1 to 3: held, a batch's and the most it holds, mL), the batch marked, outlined red when short of one.
- The smithy (2026-12-22) is a workshop with a forge and a smith's anvil, no kind of its own. The
  forge (`ForgeBlockEntity`, on a firebox as an oven is) brings metal to a working heat: one item in,
  one out, by the item in its slot (`heating_copper.json`: a copper ingot to a copper billet, 150 kJ
  at 400 °C, copper's annealing heat, softened from a red heat so a bare firebox does). Its open
  hearth lets 60 W/K through and has little mass (8 kJ/K), so it follows its fire some 150 K behind:
  a bare firebox lit cold is four to five minutes bringing it to 400 °C, a billet then about twenty
  seconds. The anvil (`SmithsAnvilBlockEntity`) is a hand machine (trains smithing): up to two
  things in, each in its own slot in the recipe's order, one out (`forging_copper_*.json`: a billet
  and 2 sticks to a pickaxe, an axe or a hoe, an hour (the owner's call, 2026-12-27; 0.15 h before): one piece of metal a head, the owner's call). Its recipes share their inputs, so
  the workshop's pick tells it which (`Machine.recipe`); it's always on one of them, and makes one tool and waits for it to be
  taken (a tool doesn't stack). In a workshop the flow page says what it makes. On its own
  (the owner's layout, 2026-12-22) the kind of tool is picked in its screen (`pick`, kept: a kind is
  the output's tool tag, pickaxes, axes, hoes) and the metal is whatever billet is on it. Both open
  `MachineScreen` (kinds `FORGE`: the oven's flame and temperature; `ANVIL`: two slots in, and hung on
  the right of the frame a slim panel of a square a kind, the one it's on lit; not there in a
  workshop. The kinds go with the menu as the stamp battery's inputs do). Game test:
  `WorkshopTests.aWorkshopForgesACopperPickaxe`.
- The coining bench (`CoiningBenchBlockEntity`, 2026-12-22, after Coinage): a hand machine (trains smithing), a copper billet
  to 20 copper coins in 0.2 h (`striking_copper_coin.json`), each stamped with the settlement's design (economy.md,
  Currency). Its output slot holds one issue: with coins of an older design on it, it waits for them to be taken. Kind
  `COINING` of `MachineScreen`. Game test: `WorkshopTests.aWorkshopStrikesItsSettlementsCoin`.
- The tailor's bench (`TailorsBenchBlockEntity`, 2026-12-27, with Husbandry): a hand machine (trains tailoring, a work of
  its own, light), leather to clothes (`sewing_leather_*.json`: boots 4, cap 5, trousers 7, tunic 8, as crafted; a quarter
  hour a leather). All take leather, so as with an anvil the workshop's pick tells it which, and it makes one and waits for
  it to be taken. On its own the garment's picked in the anvil's side panel, head to foot. Kind `TAILOR` of `MachineScreen`:
  one slot in, one out (`MachineMenu.picks`: the kinds with that panel). No thread: villagers have no way of making string.
  The leather and the hours are both in a garment's price (economy.md). Game tests: `WorkshopTests.aWorkshopSewsATunic`,
  `aLoneTailorsBenchSewsWhatsPicked`.
- A cook's day is shared over their dishes by what goes in each (`FarmersDelight.COOK_HOURS` a thing, bowls aside): a stew counts for more than a steak.
- The oven: bakes dough to bread on a firebox's heat (heat.md). On a workshop's map each
  liquid its recipes take is a node beside the imports ("piped", from tanks: litres a game hour as
  things run, what the workshop's tanks hold), its lines in L/h; logistics never fetches it.
- The stamp battery (`StampBatteryBlock`, after Mining): a horizontal camshaft, 750 N·m while
  crushing, shaft only. Seven crushing recipes (`crushing_*.json`) and their products
  (`ConcordRegistry.CRUSHED`); its input is the tagged group `#concord:crushables`.
- The washing table (`WashingTableBlock(Entity)`, with Stamping; the owner's calls, 2026-12-11: by
  hand or by a shaft, its two outputs side by side): crushed ore raked under running water. By hand
  (trains washing, `Works.WASHING`) or shaken by a shaft from below as a quern is turned (150 N·m
  while it washes; never both), a recipe for each (`washing_cassiterite.json`, 0.05 h;
  `_powered.json`, 600 J): a crushed cassiterite and 5 L of water to 0.8 of a tin concentrate and
  0.05 of a wolframite. Part items are kept until they make a whole one (`sim/process/Yields`,
  tested), by the recipe they're on. Three slots (in, product, by-product); its water a FluidSlot of
  20 L. What it used runs off as tailings (the recipe's "fluids_out", `Recipe.Outflow`: 5 L of water
  carrying 5% silt) into a second FluidSlot, an output one (`fill`, `drain`: any machine can have one),
  which runs into the tank against its low end (`facing`) once a second, as warm as the water that
  went in (a FluidSlot keeps its water's temperature, mixing what's poured in and coming to its
  surroundings over ten minutes: `kelvin`, `stand`); with none there, or the sump
  full, it runs over the floor and is lost (the table never stops for it; runoff as pollution isn't
  built). One block is one feed on the pipes, so the low end takes no pipe: a sump tank does the
  plumbing, and pipes and its own water join on the other sides (not underneath). Its screen is the machine screen
  with the tray (`MachineMenu.Kind.WASHING`). Game test: `LiquidTests.aWashingTableWashesOreWithWaterFromATank`.
- The solar still is a workshop machine that only gives (liquids.md).
- Standard numbers: 1 wheat to 1 flour, 3 flour to 1 dough, 1 dough to 1 bread (`milling.json`,
  `kneading.json`, `baking.json`; a loaf's labour is its dough's, the dough's its flour and kneading;
  `sim/Baking` holds the reference the tests check against).

## Farmer's Delight's stations (if it's in the game)

The owner's calls (2026-12-11): its stations are Concord machines; a kitchen needs a firebox; nothing
of it gives heat for nothing. `compat/Kitchen` is the facade (as `Seasons` is), `compat/FarmersDelight`
the only class naming the mod's.

- **Heat**: Concord's data is laid over the mod's (`neoforge.mods.toml`: after it). Its
  `heat_sources` tag is replaced by `concord:firebox` alone (the tag asks for `LIT`, which a firebox
  has), so a pot or skillet heats only over a burning firebox: no stove, campfire, fire, lava or
  magma. The stove's recipe is switched off (`data/farmersdelight/recipe/stove.json`).
- **A machine that isn't ours**: `Machine.at(level, pos)` is how anything gets a machine (never
  `getBlockEntity instanceof Machine`): one of Concord's, or `Kitchen.machine`.
- **Recipes** come from the server's own (`Processes.all()` adds `Kitchen.recipes`, worked out on the
  server's thread the first time after a reload, since their ingredients are tags; `Processes.own()`
  is Concord's files alone, what JEI's pages show). Each ingredient is one item (a vanilla one if it
  takes any, else its first: the alternatives aren't groups yet), the container (a bowl a serving) an
  input too, the effort heat: the recipe's cooking time at `POT_WATTS`. A recipe whose ingredient
  leaves a bucket behind is left out.
- **The pot** cooks by the mod's own rules, and whatever its slots match: rice put in ahead of the
  rest of a fried rice would boil as plain rice. So what workers bring is kept in its *larder*
  (`ConcordRegistry.LARDER`, an attachment on the pot's block entity; dropped when the pot's broken by
  hand) and goes into the pot only as whole batches of the recipe the workshop has it on
  (`Machine.recipe`, told by `Workshops.plan`; forgotten when the server stops, so a pot takes
  nothing until its workshop's flow is next worked out). It's stocked for 16 batches.
- **The cutting board** is a hand machine (`FarmersDelight.Board`): a worker stood at it cuts one
  thing at a time, 0.01 h of standard work each, by the mod's own recipe with its chances rolled as
  the mod rolls them. Only what a knife cuts is a recipe (stripping logs and breaking up furniture
  aren't a kitchen's); no tool is asked for, as no villager's work asks for one. The board shows one
  item and has nowhere for what's cut, so both sides are kept in a larder like the pot's (up to 32 to
  cut). Its work is the board's own (below). Game test:
  `WorkshopTests.aWorkshopCutsPaniclesAtACuttingBoard`.
- **The skillet** (`FarmersDelight.Skillet`) fries the campfire's recipes (the mod's rule), one thing
  in and one out, heat for the time the skillet takes at `SKILLET_WATTS`. It holds one stack and
  throws each thing it's fried out beside it, so both sides are kept in a larder: up to 16 to fry, a
  stack put on when it's bare and over a fire, and what's thrown caught as it's thrown
  (`plated`, on the item joining the level, only for a skillet a workshop has on a recipe). Game
  test: `WorkshopTests.aWorkshopFriesBeefInASkillet`.
- **A machine left to itself goes on with what it holds** (`Workshops.begun`): one that could run
  several recipes and holds all the inputs of one is on that one, since what's "to be had" in the
  stockpiles stops counting the moment it's all been fetched (a board fetched six panicles, cut
  three, and was put on another recipe); failing that, on one it holds something made by, so that's
  carried off (what leaves a machine is what its recipe makes: six straw once stayed on a board).
- **What eating leaves comes back** (`Meals.leaves`, `Economy.Pantry.washUp`): a stew's bowl, a
  bottle (the item's crafting remainder, else what its food says eating turns it into) goes back to
  the stockpile the food came from, else another the Hall takes from, else lies at the Hall.
- **An ingredient that could be any of several items** (a tag: any raw beef, a mushroom or glow
  berries) is written as one (`pick`), and made with what there is (`Kitchen.fitted`, asked each
  time a workshop's machines are read, `Workshops.machine`): the first of its items there's a
  batch's worth of, in the machine and the settlement's stock together, one the machine holds
  already before the others (so it doesn't change over the last of something). The recipe keeps
  its id; only its inputs differ. There's no allow list for these (nothing's vetoed): not grouped imports.
- Game tests: `WorkshopTests.aWorkshopCooksBrothInAPotWithWhatThereIs` (bone broth written with glow
  berries, made with mushrooms), `…CutsPaniclesAtACuttingBoard`, `…FriesBeefInASkillet`.
- Not built: an allow list for an ingredient's alternatives; recipes whose ingredient leaves a
  bucket (milk: nothing here gives milk yet).

## The workshop

One generic machine-room controller (`WorkshopBlock`, unlocked at the Workbench; that unlock is
unconfirmed). Machines placed in its working space define it. Machines always need human tending.

- The flow (`sim/process/Flow`, `FlowTest`): each machine runs the recipe the chief picked for it
  (`ConcordData.recipes`, by machine; a tagged group's pick follows whichever member it takes), or
  one inferred: what another machine here is on a recipe for, first (`Flow.wanted`: a forge on Auto
  heats for the anvil's pick, in stock or not), else what's to be had (in stock or made inside); machines are grouped by type and
  recipe; rates in batches a game hour; each group is cut to its scarcest input.
- Lines (the owner's ask, 2026-12-05: interactive like the Logistics page, but only inside the
  workshop; between structures stays on that page): left to itself every maker of an item feeds
  every group that takes it, and an item nothing inside makes is an import. The chief's first
  edit turns that into their own list (`ConcordData.flowLines`, `Flow.Line`: a group or "in:item"
  to a group, an item), and then only those lines carry: an input with none is "nothing brings
  it in" (the group stands), an import with none isn't fetched (one can be linked for what's made
  inside too), and what a maker's lines don't take leaves only if it's exported (logistics.md). A source shares over its lines by what each taker wants, never more
  than it wants. "Lines back to auto" drops the list. Lines that no longer fit (a group gone, its
  recipe changed) are left out; a group's lines follow it when its recipe is picked.
  Edges are OK, STARVED, OVER or MISSING; problems come worst first.
  A machine with no standable cell beside it inside the working space (`Workshops.stand`) is a
  problem of its own ("reach"): nobody can load or empty it, so the task board leaves it out (it
  once had workers fetch for it and give up at its side: a sunk firebox whose stoking pit was
  outside the marks).
- The page shows no rates, and an import's can't be planned (the owner's call, 2026-12-22: too crowded; it
  once had both, with a meter of what each machine really did). The flow still works its own out, for a line's
  colour, "not enough", and how many workers are wanted.
- **Keep** (the owner's ask, 2026-12-16: a pot turned every bowl into cooked rice nobody had eaten
  yet): for each thing a workshop gives, how many the settlement keeps in stock before it stops
  making it (`ConcordData.keeps`, typed under the product's row in the Flow tab: `KeepPayload` →
  `Workshops.keep`; no limit unless set). The count is the settlement's whole stock, so two
  workshops keeping 16 of a thing stop at 16 between them. A group whose recipe makes something
  there's enough of is *held* (`Workshops.Plan.enough`, `held`): nothing more is brought to its
  machines and no hand machine of it is worked (`WorkshopWork`), and a station with a larder starts
  nothing new from it (`Machine.hold`); the recipe stays in the flow, so what's made is still
  carried off and a batch begun is finished (it can end a few over). The stock under the row goes green. Game
  test: `WorkshopTests.aWorkshopStopsMakingWhatThereIsEnoughOf`.
- Grouped imports (`settlement/Groups`): recipes whose input is in a group show as one import, and
  the chief picks members under its row (click its name; a tick each, stock, ▲▼ for priority).
  Groups: `FUEL` (every furnace fuel) and tagged groups. **Fuel's an allow list wherever a fire's fed** (the owner's rule,
  2026-12-22: never bar a burnable in code), by the same group: a workshop's side panel, and the Fuel tab
  (`WorkedScreen.fuel`) of a House, a shaft furnace and a tar still. What's allowed to begin with is the kind's
  `Freight.fuels`; `Fuels.next` picks what a firebox takes. Clamps, kilns and coke ovens aren't: what goes in is what's made.
  The fuel list on the screen is only what burns in the stockpiles drawn from (held, or a container kept for it):
  an allowed fuel no stockpile has isn't listed till one does (the owner's call).
  Kept per structure and group (`ConcordData.allowed`). Workers fetch the first allowed member the
  stores have. `GroupPayload` → `Groups.act`.
- Work (`sim/process/Tasks`, `settlement/WorkshopWork`): workers aren't given machines. A task
  exists only while its conditions hold and a free worker takes the most pressing: WORK (a hand
  machine ready with nobody at it), MOVE (an internal edge), FETCH (an import, several stops), HAUL
  (an export, by the rules). What a machine holds from a recipe it's no longer on (`Workshops.left`:
  what another of its recipes makes, or an input its own doesn't take) has no line, so it's a MOVE to
  a machine here that takes it (waiting while that's full), else a HAUL. Of two as pressing the bigger
  load goes first, so a row of forges is emptied evenly. Claims keep two workers off one task (200 ticks, renewed). It's the
  workshop's part of `WorkPlan` (villagers.md), with a body (`entity/WorkGoal`) or without
  (`Unseen`); unlike a farm's or a mine's, a haul's end has no breather after it.
- Staffing (`Workshops.wanted`): a worker a hand machine, plus one carrier for every 60 items an
  hour flowing; at least one.
- It's a Logistics node: imports from its flow, goods its flow's exports. It's never a destination
  of its own, so its lists have no "itself".
- `client/WorkshopScreen`: tabs Flow (the graph with tinted edges, a side panel), Workers, and
  Distribution once Logistics is researched. Header: machines, kW in (from its wall bearings), the worst problem.
  - The graph is machines, with the containers in a row under them. Imports and exports aren't boxes (the owner's
    ask, 2026-12-22): "in" or "out" under a box, its things on hover, amber or red where one's amiss.
  - A group's panel has its recipe (a popup: Auto or one of its machines'), for all of them, and with two or more
    machines a row each for its own (`Workshops.pick`: one picked apart gets its own box, and copies of the chief's
    lines that still fit; numbered by type and place, outlined in the world on hover).
  - Then a row for each thing it takes, with where from, and each it makes, with where to (`Good`, worked out and
    applied by `settlement/WorkshopLines`): a list with a tick a place (`Picker.ticks`; a click on a name picks
    that one alone). From: "Imports" (which stockpile is the Logistics page's), then the machines that make it and
    the containers; to: Export, the machines that take it, the containers, or "Keep here" for none. A container's
    panel has the same two lists: "Anything" till something's linked in; not its contents (the owner's call). They're the lines the graph draws (what each carries on the picked box's, or on all with Items chosen over it):
    pulling one from box to box does the same, and one clicked lists what it carries, × to stop a thing going there.
  - A machine's or a container's name is typed on it there (`ConcordData.partNames`). All of it is
    `FlowPayload` → `Workshops.edit`.

## Skills and labour

- Experience is kept per work (`sim/Works`: farming, milling, baking, studying, mining, carrying).
  A profession is a label with a `work()`. The workshop's profession is `Professions.WORKSHOP`.
- **Skill comes of the machine worked at** (the owner's call, 2026-12-16): a hand machine with no
  work named for it (`WorkshopWork.workOf`: the quern's is milling, the trough's baking, the washing
  table's washing) trains a work of its own, kept under its block's id (`Works.kept`; heavy) and
  named for the block: a cutting board's is "Cutting Board". So a station from another mod needs no
  entry. A machine nobody works by hand (a pot, a skillet: stocked and left) trains none. Anything
  that goes through a villager's works goes through `VillagerRecord.worked()`, not `Works.ALL`.
- People → Work lists only the works a villager has any time in (`AdminSnapshotPayload.Skill`).
- A processed good's labour value is its inputs plus the work (`LabourValue.Process`;
  `Economy.RecipeBook.process`; everything else by what the books say went into it: economy.md, so a new machine
  hands its recipe to `Workshops.made`). A pot or skillet's dishes are booked as they're taken out of it. What a workshop's machines make is `Economy.made`, with the
  standard work a unit (0 off a shaft, so labour per unit falls as shafts take over); its workers'
  hours are `Economy.workshopWork`. A trace with a workshop in it won't replay exactly yet.

## Order of the larger plan

Kinds, machines and recipes, process work and wall bearings are done. Next: flues and pipes as
ports, then the rest of the ore works.

## The journal

- "The smithy" (Mining, straight after the shaft furnace; Smelting): its tasks are a forge, a smith's anvil and a
  copper pickaxe held. It speaks of the lone anvil's panel and of the Flow tab's recipe and Keep.
