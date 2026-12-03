# Concord: notes for Claude

NeoForge 1.21.1 mod (NeoForge 21.1.268, Java 21): settlements, villagers, trade, a research web.
`docs/concord.html` is the design source of truth; `README.md` describes what's actually built.
Owner: Mindaugas ("mindy", he/him). These notes are for picking the project up in a new chat.

## Ground rules (from the owner)

- **GUIs: describe or mock up the layout first** and get a yes before building or changing one.
- **Build GUIs from the kit in `client/ui`**: `ShellScreen` (sidebar + pages) or `KitScreen` (a plain
  screen), `Page`, `Sidebar`, `Popup`, and `Table` for anything in rows (columns of text or `Cell`s:
  text, stepper, dropdown, toggle, link, expander, bars, rich (text with its own styling), progress
  (a bar filled so far); `form()` for a list of labelled controls), `Tabs`
  (a row of tabs over an area; the open tab is kept per key for the session), `TitleEdit` (a name that
  becomes a text box when clicked; host screens pass it keys first; `open` puts the box over any
  rect, for a typed number in a table cell), `Tree`
  (groups with children as table rows) and `Folds` (fold state; lists that can grow without limit
  start folded, `Folds.closed()`) and `Split` (draggable divider between side-by-side areas,
  remembered for the session) and `Chart` (a time chart: stacked panes by unit sharing one x
  axis, y fixed over all data, wheel zoom and drag pan, hover tooltip) and `Graph` (boxes on a grid
  joined by routed lines with arrows: drag to pan, click a box to select it and light its lines)
  and `FlatButton` (every button in the mod: `FlatButton.of(label, onPress).bounds(...).build()`,
  never vanilla's `Button.builder`). A `Split` can start at a share of the width (`.share(0.25)`).
  Only design a new component when something is sufficiently different, then add it to the kit and
  to this list.
- **Keep GUIs lean.** No obvious or explanatory filler (formulas, "materials come from the stockpiles").
  Tooltips for breakdowns are welcome.
- **Job-specific information lives in its controller's screen** (e.g. farm labour in the Farm screen),
  not in the admin menu. A villager's own share (their fields and load in People → Work) is fine.
- Don't turn discussion-only topics into code or docs unless asked.
- Say when a change needs a fresh world (`-PfreshWorld`) or a new marking tool.
- Terminology: a **plot** is one farmland block; a **field** is a connected group of plots.
- British spelling. Units written properly.
- Batch small fixes; update README/concord.html at milestones or when asked, not every commit.
- Don't add "not run/tested yet" caveats to replies: it's obvious that he runs it.

## Workflow

- **Working locally** (Claude Code on the owner's PC, Windows): edit files in place, and
  `.\gradlew.bat compileJava compileTestJava --offline -q` then `.\gradlew.bat test --offline -q` both work
  (exit 0 is clean). The device/cloud notes below are for chats that only reach the PC remotely.
  Vanilla sources for reading: `build/moddev/artifacts/neoforge-21.1.268-sources.jar` (unzip one file to a temp dir).
- Repo: `D:\Projects\mc-civilisation` on the owner's PC. The device shell path depends on which folder
  is connected (`$HOME/mnt/Projects/mc-civilisation` or `$HOME/mnt/mc-civilisation`): check `get_device_info`.
  The device shell has `java` but no `javac`, and the Gradle cache folder was denied: don't ask again.
  The owner builds and runs (`runClient`) himself.
- **Edit on the device in place** (small python read-modify-write via the device shell) where possible.
  If working on a cloud copy, stage the device file first and diff before committing it back:
  an out-of-date cloud copy once silently dropped a lang key. Files more than 7 folders deep
  (`client/ui`, `client/admin`) can't be staged: patch those on the device.
- **Syncing a cloud copy back:** compare cloud base hashes (`git rev-parse HEAD:<path>`) with the device's
  `git hash-object`, tar the changed files into `/mnt/user-data/outputs`, `device_commit_files` the tar to
  the repo root, `tar xf --overwrite` it (plain tar can't unlink without delete permission), `mv` the tar
  to `.git/stale-*.tar`, then commit on the device. `device_commit_files` won't overwrite an existing file
  that wasn't staged in this chat (stage it, pass `expectedMtimeMs`) and can't write into `.git`.
- **Before creating a file, check the name isn't taken** (a Write once replaced the teleport `Travel.java`).
- **Compile check (cloud):** `tools/check/check.sh <neoforge jar>` (the jar from `build/moddev/artifacts`;
  stage it once). javac against the jar plus `tools/check/stubs` (brigadier, DFU, serialization, netty,
  event bus, FML events, JOML, slf4j, annotations), past errors through flow analysis. Expected errors (stub gaps) are JEI's in `compat/jei` and, in `Concord`, `ConcordClient`, `KitScreen` and
  `ShellScreen`, those naming FML, GLFW or the mod container (about 37); anything else is printed and real,
  even in those files, and exit 0 means clean. The jar also holds vanilla/NeoForge `.java` sources: javac reports
  errors inside them (ignored by the script), and they're handy to unzip and read vanilla behaviour.
- **Tests:** pure-Java classes in `sim/` (and `sim/econ`), `world/`, `room/` with JUnit-style tests under
  `src/test`: `tools/check/test.sh` (a tiny JUnit stand-in in `tools/check/junit`; it runs from the repo
  root, since `ReplayTest` reads golden traces from `src/test/resources/traces`).
- **Profiling** (spark, `run/mods/spark-1.10.124-neoforge.jar`; `/spark` is the integrated server,
  `/sparkc` the client). The routine: copy the world folder in `run/saves` first and restore it before
  every run (sprinted days bring births, deaths and fuller stockpiles, so runs from different states
  don't compare); stand still at the settlement; `/spark profiler start`, `/tick sprint 3d`, then
  `/spark profiler stop --save-to-file --comment <name>` (files in `run/config/spark`); a second run
  with `--only-ticks-over 50` and `1d` for the spikes. The sprint's "ms per tick" line in the log is
  the headline number. Read the files with `tools/profile/profile_report.py` (share, top, drill; its
  docstring says how to generate spark's protobuf classes in the cloud). On Windows spark falls back
  to its Java sampler (4 ms), so small entries are fuzzy; `/spark tickmonitor` in singleplayer reports
  the ~50 ms gap between ticks, not work. Scale with `/concord villagers add <count>`.
  First round (2026-12-02, one settlement, one farm, 71 villagers, 16 bodies): 1.26 ms a tick in a
  sprint, the mod 0.45 of it, 46 ticks over 50 ms a day (about 120 ms each, all the farm reach check).
  After `cf1aa51`: 1.07 ms, the mod 0.21, 6 ticks over 50 ms a day (still about 110 ms each: one farm
  check is many successful searches, so fewer checks helped, batching barely did). Left on top, about
  3% each: the Hall's bed reach (`Homes.checkFromHall`), `ConcordData.villagersOf` (scans and sorts
  every villager in the world, 56 callers), `Economy.tick`. Stockpile opens, room scans and
  `Planting.seeds` were all under 1%. Growing with villagers: roughly linear (bodies are capped);
  growing with farms: one spike a farm every 5 minutes, bigger with the farm.
- **Economy refactor (in stages):** the economy's logic is moving from `settlement/Economy` into pure
  `sim/econ` modules, with no behaviour change. Guarded by golden traces: `/concord trace` records
  every step's inputs and outputs (`sim/econ/Trace`), `Replay` (test side) recomputes them. Every
  stage must keep the golden traces replaying with no problems. Stage 1 (done): Probe, traces,
  recorder, replayer. Stage 2 (done): hunger (`HungerModule`), who's due and sittings (`Sittings`)
  over state interfaces (`HungerState`, `VillagerAccess<V>`, `SettlementMeals`, `FoodStore`); the
  game implements them once in `Economy` (`Records`, `MealsOf`, `Pantry`; `VillagerEcon` is a
  `HungerState`), and modules emit their own traces. Replay drives moved steps through the modules
  and compares the emitted line to the recorded one byte for byte. Stage 3 (done): demand close,
  stock averages and scarcity (`MarketModule`), the colony's day close: labour per unit and value
  made (`LabourModule` over `ColonyLabour`, `FarmLog`, `ValueState`), and paydays (`PayModule` over
  `Payroll<V>`, `PayState`); adapters `Books` and `Paying` in `Economy`. Rows the game makes in hash
  order are emitted sorted by item; Replay sorts old goldens to compare, and rebuilds maps in the
  recorded order wherever order goes into a sum (farms, workers, shares). Loyalty was already pure
  (`sim/Loyalty`); its food and pay inputs now come out of modules. Recipe labour values are
  `sim/econ/LabourValue` (over a `Book`; the game's is `Economy.RecipeBook`). Stage 4 (done): the
  forecast runner, `sim/forecast` (`Scenario` JSON, `Run` steps one run tick by tick in the game's
  order through the same modules, `Event`s, `Forecast` for seeded runs, CSV and the summary, `Main` for
  `gradlew forecast`); game side `ForecastExport` and `Forecasts` (`/concord forecast export|run`). A
  forecast's own trace must replay cleanly (`ForecastReplayTest`). Not modelled yet: job reallocation,
  bodiless harvest budgets, growth-speed changes. Stage 5 (done): balance sweeps in `sim/forecast`:
  `Blueprint` (made-up colonies on an export's tables), `Sweep` (axes set blueprint paths by `Expr`
  expressions through `Paths`; metrics per run, stats across seeds, targets, line crossings),
  `Report` (one offline HTML page, data inline, vanilla JS/SVG), `SweepMain` for `gradlew sweep`.
  Files live in `balance/` (`naive` archetype, `balance.json` targets); reports are gitignored.
  Review a report by rendering it headless (Chrome + Playwright in the cloud) before showing it.
  Next: a fidelity check against a real trace.
- **Processing chains page:** `docs/chains.json` lists the steps (structure, work, hours a batch, inputs
  with the main one first, outputs, `status` built or planned) and raw goods' sources; `gradlew chains`
  (`sim/chains`: `Chains` for paths, yields and labour, `ChainsPage`, `ChainsMain`) writes `docs/chains.html`.
  A chain starts at every good with a source (mined minerals stay raw even where a step gives some
  off, like roasting's sulfur) and at every byproduct that steps work further (slag, coal tar, silver,
  beryl offcuts: their cards sit in the group of the chain that gives them off, labour free).
  Rough chains for every mineral are in as planned steps (2026-12-02, the owner asked for them as a
  first idea of ore processing; structures, amounts and hours are all placeholders): iron by bloomery
  or blast furnace to wrought iron, cast iron and steels, copper/tin/lead/zinc/silver and their alloys,
  gold by stamp mill and amalgam or sluice, the alloying metals, salts and acids, glass, building
  materials and gems.
  Nutrition and base hours come from `balance/vanilla.tables.json`. `ChainsTest` fails when the committed
  page is out of date: regenerate after changing the JSON or the generator. Planned steps' hours and fuel
  amounts are placeholders until their structures are designed.
- **Logistics (in slices).** Agreed design: every structure imports and exports goods. Worked
  structures (farms, mines, workshops) carry; passive ones (Stockpiles, the Town Hall as the place
  meals are eaten) never do. A link is permission, not a pipe: the worked end's workers walk it (the
  exporter delivers when both ends are worked; farmers at the end of the day), and a passive consumer
  draws from its linked store in place. A link isn't its own object: each exporter keeps, per good, a
  list of destinations in priority order, each with an amount: max (what the destination asks for),
  rest, a number a day (typed, never scrolled), or a share of the batch. "Itself" is a destination,
  so a structure covers its own imports first. An import is a good plus how much the structure wants
  on hand, worked out by the structure (a farm: enough to resow; a stockpile: its free space), so the
  logistics layer knows nothing structure-specific. Value and scarcity stay settlement-wide, and stock
  held inside structures must count. By default everything links to the first Stockpile; a Logistics
  research unlocks editing. Slice 1 (done): `sim/logistics` (`Distribution`: the rule cascade, not
  wired in yet; `Layout`: real positions snapped to a grid, empty rows and columns dropped; `Routes`:
  right-angled lines in half cells with lanes), the kit's `Graph`, and a read-only Logistics page
  showing what the game does today (`settlement/Logistics.view`, sent as `Structures.links` in the
  admin snapshot). Slice 2a (done): the Logistics tech (after Agriculture; its cost and samples are
  placeholders), and links the chief can edit. Until a structure is given a list of its own it uses
  the default links (see "Imports on draw links" below; this replaced the stockpiles acting as
  one). `ConcordData.links` keeps, per structure, the
  stockpiles it takes from and (a farm) delivers to, in order; `Logistics.sources` and
  `Logistics.deliveries` answer for them, and every taker asks there instead of `Meals.stockpiles`:
  the Town Hall's list covers meals, wages, the Workbench and samples, a farm's covers its seed.
  `Economy.pantry` counts food in the Hall's stockpiles for days of cover; value and scarcity still
  see every stockpile. On the page, pulling a line from one node onto another links them (a farm asks
  which way: harvest to, seed from, or both), and × beside a link in the side panel removes it
  (`LinkPayload`, `Logistics.act`); the first edit turns what a structure was doing into its list.
  A farm's harvest goes to the first stockpile on its list it can stand by, and overflows into the
  others without the walk. Slice 2b-1 (done): self-supply and the haul plan. With Logistics researched
  (`Logistics.selfSupplies`) a farm resows out of the harvest itself (`Planting.Hand`: the farmer's
  load, or a bodiless harvest's drops), which draws nothing and so makes no demand. `FarmWorkGoal`'s
  order: field work (harvest and resow, sow; with full hands only sowing), then tending, hauling
  last: hands full or the shift over (without self-supply also once nothing's left to harvest, as the
  seed is in the stockpiles), and a haul once begun runs to its end. `Logistics.round` plans it
  through `Distribution.plan`: the farm keeps the seed its empty plots are waiting for
  (`Planting.wanted`), then each stockpile in order takes what it has room for (every rule is `REST`
  until 2b's lists; tallies aren't kept yet). The farmer walks each stop, plans again past stockpiles
  that turned out full, and throws away what none has room for (kept while a stockpile can't be
  walked to, or there's none to go to). Bodiless harvests still leave the crop standing when it
  wouldn't fit. Slice 2b (done): per-good lists with amounts. A farm's goods (`Logistics.goods`) are
  what its mix's and plots' crops usually drop. Each good's rules are the farm's own list
  (`ConcordData.rules`, edited through `RulePayload` → `Logistics.edit` → pure `sim/logistics/Rules`) or
  the default: the farm itself `MAX` for a seed, then every stockpile it delivers to `REST`, in order.
  The first edit turns the default into the farm's list. A rule only sends to itself or a linked
  stockpile; unlinking strips it from every list, and wherever a list is read a rule for a
  destination the structure no longer delivers to (unlinked, or gone) is left out. The farm's row decides self-supply for that seed
  (`Logistics.keeps`, `Logistics.own` wraps the sower's `Hand`). A good's list is the whole truth: what
  no rule takes is thrown away once every stockpile was looked at, so a list with no rest or max to a
  stockpile shows "no rest" in the screen. Amounts a day are counted when goods really go in
  (`ConcordData.sent`, saved, a new count each day-night cycle); a plan works on a copy
  (`Tally.copy`), and only what shares are left owed is kept from it. Bodiless harvests go through the
  same plan with nobody to keep seed in hand (`Logistics.takes`; `Logistics.deliver` is gone, unseen farmers haul through `FarmerWork`): left standing
  only when the stockpiles would take none of it. The Farm screen has a Distribution section (a
  `Table` of goods and their rules; an amount is typed over with `TitleEdit.open`). On the Logistics
  page the way a line is pulled says what it is: farm onto stockpile carries the harvest there, after
  a panel asks which goods (unticked ones get their lists fixed without it); stockpile onto farm or
  Hall draws. Slice 3a (done): what's carried counts. Nothing is stored inside a worked structure:
  what it holds is what its workers have in their hands (the owner's call, after dropping
  substructures and internal inventories). `Economy.stock` is the stockpiles alone (meals, wages, the
  granary; nudged as goods go in, `Economy.stored`), `Economy.carried` what villagers in the world
  hold, and `Economy.held` both (and, since the machines, what querns and ovens hold): the market's hourly samples and daily points use that. The Farm
  screen's seed counts and "no seeds" warning add the seed its workers hold that the farm keeps
  (hover for the split), hovering a worker's Doing lists what they carry, People → Work has a
  "Carrying n / limit" line, and the Market page's Stock toggle shows the split. Slice 3b: the bakehouse (built in four
  parts, then replaced by the workshop: see Workshops below). What's left of it: the flour item
  (`concord:flour`), the Baking tech (the Quern and the Oven), and the machines holding their own
  stock as block entities (`block/MachineBlockEntity`, `QuernBlockEntity`, `OvenBlockEntity`) with
  a furnace-style menu and screen (`menu/MachineMenu`, `client/MachineScreen`: drawn in code, no
  texture; a locked, look-only mode exists for workshop machines, off: `LOCKED_IN_WORKSHOP`). On
  its own a machine works by itself like a furnace; in a workshop a quern turns only while worked
  or driven by a shaft, and an oven bakes once it has flour and heat (4 burn a tick of baking, a
  fuel item lit when the heat runs short). Breaking a machine drops what it held.
  Imports on draw links (done): each structure lists its imports (`Logistics.imports`: a
  workshop's from its flow, `FUEL` for its allowed fuels as one; a farm's seeds in its mix; the
  Town Hall's `FOOD`; what isn't an import, like the Hall's wages, samples and building
  materials, comes from any link). Default links (no list of its own, researched or not; the
  owner's call, replacing "the stockpiles act as one"): a structure draws each good from the
  nearest stockpile that has it, by the walk (`Logistics.byDistance`: every stockpile nearest
  first, cached 5 s, so a short one falls through to the next), and the page shows, per import,
  the nearest that has some, else the nearest (`nearestByImport`; the first edit keeps those).
  Exports go to the nearest stockpile, as before. Default links never join two structures.
  Structure to structure (done; after Logistics research, only made by hand, never by default:
  the owner's call): allowed wherever one's goods meet the other's imports and the other can hold
  goods (`Logistics.offer`, `holds`: a workshop's machines; farms, mines and the Hall hold nothing). The
  structure goes on the exporter's delivery list (`LINK_TO`); its default rule for a good it
  imports is MAX (its machines' room, `Workshops.roomFor`) after itself and before the
  stockpiles' REST, and a good it doesn't import never goes there. Hauls stop by one of its
  machines (`Workshops.dropAt`) and put goods into its machines (`Workshops.putIn`, emptiest first,
  each machine taking what it has room for). The page
  allows a pull between two structures from `Exports.offers`, with the goods panel. Link tooltips
  (`LinkView.lines`, `LinkLine`): a carried link's rules and today's count (`ConcordData.sentOn`,
  read-only), a drawn link's imports held there. A selected node's side panel lists its Imports
  (what it wants: a workshop's machines' room for each import, for fuel in items of its
  longest-burning allowed fuel, seed its empty plots wait for, the Hall's servings a day; amber where nothing linked has
  any, hover for what could supply it) and Exports (sent today, `ConcordData.sentTotal`), from
  `Logistics.nodes` (`Structures.nodes`, cached 5 s). A draw link gives the imports picked
  (`ConcordData.draws`, none saved: all; `Logistics.provides` maps an item to its import, and
  items that aren't one always come; per-good `sources`, `Planting.seeds(level, data, s, farm)`).
  On the Logistics page pulling a stockpile onto a structure with imports asks which (the farm's
  goods panel, built from `Exports.imports`), and the side panel names a partial link's goods. A
  seed added to the mix later isn't on an older partial link.
  Labour value of processed goods (done): A processed good is its inputs plus the work
  (`LabourValue.Process` from `Book.process`; the game's is `Economy.RecipeBook.process`, by
  `Baking.STANDARD`: flour = a wheat + milling, bread = 3 flour + an eighth of the cheaper of coal
  and charcoal + baking, which beats the vanilla 3-wheat recipe). Every pass a worker is on shift
  at a workshop is `Economy.workshopWork`, and what its machines make is `Economy.made` (via
  `Workshops.made`, with the standard work a unit: a hand quern's milling, an oven's baking, 0 off
  a shaft, so labour per unit falls as shafts take over), kept as the workshop's `FarmDay`
  (products as crops, standard work as the load), so `LabourModule.close` splits its workers'
  hours between its products and rolls labour per unit as for farms. Workers are credited
  `addedOf` (the work alone: `LabourValue.added`). A trace with a workshop in it won't replay
  exactly yet (Replay doesn't know processes). Mock-ups of the Logistics page, the Distribution
  list and the popup were approved in chat.
- **Rooms (in slices).** Agreed design (2026-12-02, the owner's calls): controllers stop owning a
  room. A room (the structural area) only has to pass the enclosure check; several controllers may
  share one, each with its own marked working space, which can't overlap another's and can't hold
  an accessory of another kind. A controller is a logical grouping of its accessories (a Workshop
  groups its machines), with its own imports and exports.
  Houses stay as they are (beds). Farms and Mines stay their own structures (land, not a room). The
  Town Hall is the settlement's anchor and its room is its own: no other controller may share it,
  and its only accessory is the Workbench. Study Desks belong to a Library (the owner's call, after
  first letting them go anywhere in the claim). Fresh world expected. Slices: 1 (done) the rules: `Accessories.homeOf`/`kindOf`/
  `belongs` (Workbench to the hall, a machine to a Workshop, Granary to a Stockpile, the Study
  Desk to none), placing an accessory in another kind's working space is refused
  (`Accessories.refusal` from `SettlementIntegrity.onPlace`), marking over one is refused
  (`concord.mark.rejected.foreign`) and a new controller's default space leaves them out, and a
  Stockpile, Workshop, House or Library in the hall's room has the problem `concord.structure.in_hall`
  (`Accessories.isHallRoom`). The Library (`block/LibraryBlock`, `settlement/Library`, crafted
  from planks, books and a lectern): a room controller whose working space holds its Study Desks
  (`Research.desks` is every library's desks with somewhere to stand in its space); bookshelves
  (and chiselled ones) in or lining that space make its scholars quicker, `PER_SHELF` 0.05 each up
  to `MAX_BONUS` 0.5 (placeholders; `Library.factor` on every desk rate). Contents kept 5 s.
  Right-clicking it says its desks, shelves and bonus; no screen yet. Research samples still come
  through the Town Hall's links; moving them to the library (and making it a logistics node) is open. 2 (done): controllers sharing a room trade goods in
  place (`settlement/Rooms`: room cells per controller, kept 5 s; `Rooms.inPlace`): a worker's stop
  at another controller in their structure's room is done without walking.
  Stations are still walked to. Default links already prefer such a stockpile (nearest by walk). 3 (done): the
  Logistics page: a room with two or more controllers is drawn as a dashed box around them (only a
  visual grouping, never a node: `Graph.groups`); a room with one controller is just that controller,
  as before. The snapshot's `Structures.rooms` lists them (`Rooms.shared`: stockpiles and workshops
  by room), and `Layout.place` with groups stacks a room's controllers in one column. While a line
  is pulled every controller that can take one of its goods lights up and the rest dim; the drop is
  onto one controller. A link inside a room is labelled "in room" (on the page and in the side
  panel) instead of its length; dashed still means a drawn link. 4: docs.
- **Kinetics (in slices).** Agreed design (2026-12-02, the owner's calls): rotational power,
  physically realistic and visible, so a processing room feels like a factory. Water wheels and
  windmills first (no animals). Torque and speed are separate (power = τ·ω); gears trade one for the
  other; a source has a torque-speed curve τ₀(1 − ω/ω_free); loads slow a network rather than switch
  it off, and a machine below its minimum speed stalls; inertia (spin-up, coasting, flywheels);
  parts have torque ratings and break past them (a sound, particles and a chat line); loops whose
  ratios disagree jam. Mistakes are meant to happen and must be easy to spot: an engineer's tool
  (tachometer) shows a network's rpm, torque, load and warnings. Sources read the world: a water
  wheel is a multiblock whose paddle cells take the flowing water's `FluidState.getFlow` along the
  wheel's tangent (falling water pushes down: overshot beats undershot by itself; water on both
  sides cancels); vanilla rivers are still water, so river-biome water gets a weak current and a
  dug race with a drop is the upgrade; wind is a slow noise field (±20%), × height (h^(1/7)) ×
  exposure × weather, a marginal edge only. Later: blower on power raise a furnace's heat, flues
  to chimneys, water channels, steam replacing the river, wires replacing shafts. Efficiency: a
  connected network has one degree of freedom; every part turns at k times the root, k along a
  spanning tree; everything reflects to the root (I = Σk²I, torque A − Bω − C·sign ω), so a tick
  is O(1) a network and only building or breaking is O(size); a part's torque is what's beyond it
  on the tree (loop links carry nothing); the reduced model can keep running unloaded. Slices: 1
  (done) the pure model, `sim/kinetics` (`Kinetics.build`: parts and links into networks, factors,
  jams; `Network`: step with drag implicit, friction that stops but never reverses, `settled`,
  `update` in O(1), `torque` per part from subtree sums, `worst` for breaking, `loads` every part's load at once
  (the worst of its links, each at its own speed); a jammed network
  holds like an anchor at the jam, so its wheels' stall torque goes into the parts between; at rest
  friction holds against the drives in proportion to what each part can hold, so a stalled wheel's
  torque reaches whatever holds it whichever end the tree grew from: before this, a stalled network
  only strained its parts if the tree happened to start at the load, so a gear sometimes sheared and
  sometimes didn't), tests
  in `KineticsTest`. 2a (done): the transmission in the world, package `power`.
  `KineticBlock` (axis, which faces have an axle, gear kind, its `Kinetics.Part`; placing,
  breaking, loading and unloading mark it changed) with `ShaftBlock` (shaft, cogwheel, large
  cogwheel by `Gear`), `GearboxBlock` (axles on every face, straight through reverses) and a
  creative `TestEngineBlock` (1500 N·m stall, 2 rad/s free, drives the face it was placed against) and a creative `TestLoadBlock` (a load on the face it
  was placed against). Both keep their settings in `TestBenchBlockEntity` and open
  `client/TestBenchScreen` on right-click (`power/TestBench`, `TestBenchViewPayload` /
  `TestBenchPayload`, refresh key "test"; mock approved in chat): the engine's stall torque, free
  speed (rpm) and direction, the load's friction and drag (N·m per rpm), typed, and what it's doing
  now. `Power.update` hands a part's new numbers to its network without a rebuild;
  numbers are placeholders (oak shaft 1200 N·m, cogwheel 800, large 1600, gearbox 1000). `ClutchBlock`: joined to the side it was placed against (`FACING`), the far axle
  only while `ENGAGED` (right-click toggles; the tachometer still reads it). Rebuilds start every
  network with `Network.join`: momentum reflected to the root kept (Σ I·k·v ÷ Σ I·k²), so letting go
  keeps both sides' speeds. Couplings (`Coupling`: the clutch and `FreewheelBlock`; the
  owner's design): one belongs to its input side and joins the far axle only while locked, and
  `Power.couple` decides each tick, before the step. A clutch engages slipping (SLIPPING): the two
  networks apart, `Network.external` putting its `CAPACITY` 700 N·m across (braking the faster
  side, driving the slower, −τ/r on the far part), and locks when the speeds meet; locked, it slips
  again when `Network.across` (the signed torque the far side puts on it) passes capacity, so it's
  a torque limiter below the cogwheel's 800. A freewheel (either way round) lets go when power
  would flow back into its input (across × speed > 1 W) and locks when the input catches the
  output. Each change holds 10 ticks; an overload slip with no speed difference retries after 20.
  The tachometer notes slipping or overrunning. Fantail (`FantailBlock`, right behind a windmill's
  hub): sets the hub's FANTAIL; the cap then has a yaw (synced), turned to the wind at up to 0.1
  rad/s × sin(off) × min(1, v / 5), the sails' plane, sweep and shelter turn with it, and the drive
  comes out of the bottom (axis Y, an upright shaft) instead of the back. With a fantail the sails turn
  round the block in front of the hub (the windshaft carries them clear of the upright shaft): arms
  are built round that block, which must be clear too.
  `KineticBlockEntity` keeps a part's speed (saved, so a network loaded again starts as it was;
  sent when it moves 3%). `Power`: per level, a change marks its place and next tick the networks
  within 2 of it are taken apart and flooded again (speeds kept); every tick each network steps;
  speeds go to block entities every 2 ticks; every 10 ticks the most strained part of each network
  past its rating breaks (sound, chat to players within 48); every 10 ticks a player holding the
  tachometer gets `StressPayload` (every part of the networks within 32 blocks: load, rpm, torque,
  and a jam's ends). Links: axle to axle on facing faces; cogwheels on one axis: small-small side
  by side −1, large-small corner to corner −2, large-large two apart −1. Rendering:
  `client/KineticRenderer` turns rotor models (`block/shaft_rotor`, `cogwheel_rotor`,
  `large_cogwheel_rotor`, registered as standalone models) onto the axis and by the angle; shafts
  and cogwheels are `ENTITYBLOCK_ANIMATED`. `client/StressView` (the owner's ask): a wide line
  through the middles of every two joined parts (`Network.links`, sent in `StressPayload`), its
  colour running from one end's load to the other's, drawn through everything; a jam's link flashes; over the middle of
  every link within 16 blocks of the camera its use of the rating (the higher of its two parts'
  loads) is written in that load's colour, facing the camera;
  the aimed part's readout above the hotbar. The tachometer used on a part says its numbers in chat, a
  label and value a line (`power/Readout`: speed, torque against its rating in its stress colour,
  network size; a wheel adds water, push each way, held still, now, freewheels at). The test
  engine's screen shows its torque negative while the network turns it past its free speed and it
  brakes. Sneak and use it to pin the stress
  view (it stays up with the tool put away, `Power.togglePin`, `StressPayload.pinned`). Placement (`power/Cogs`): a large
  cogwheel fills the 3 × 3 in its plane, where nothing kinetic may stand but small cogwheels on its
  axis at the corners; a part that would overlap one isn't placed (`getStateForPlacement` null). A
  shaft or cogwheel set against the side of a shaft or cogwheel takes its axis. Holding one shows a
  see-through ghost where it would go, red where it can't (`client/PlacementGhost`).
  Textures are vanilla placeholders. Not yet: a network spanning unloaded chunks is cut at the
  edge (the cut part stops). 2b: the water wheel and windmill as multiblocks (the owner chose
  assembling from parts over a hub that draws a whole wheel). Water wheel (done, with its reading
  of the water): `WaterWheelBlock` (the hub, an axle out of both ends) and `PaddleBlock`. Build a
  ring of paddles round the hub in the plane square to its axle, radius 1 to 16 (3 to 33 across; a limit for chunk loading and scans, the owner's call: the hub's rating is the real one. Cells in unloaded chunks count as dry and clear; a
  cell is on the ring when its distance rounds to the radius, `power/Wheel`), right-click the hub
  with an empty hand: the ring is checked (gaps, stray paddles, anything solid inside, each with
  its place) and the paddles are taken into `WheelBlockEntity`, their cells left empty for water;
  sneak-right-click puts them back (or drops what doesn't fit), breaking the hub drops them.
  Every second each ring cell is read: water's speed along the wheel's tangent there (flowing 2 m/s
  along `FluidState.getFlow`, falling adds 4 m/s down, a river's still water 0.4 m/s past the
  paddles), each wet paddle pushing K 100 N·s/m × r × v and dragging K × r² (so the wheel
  freewheels where its rim keeps pace with the water; water on both sides cancels). Falling water
  is also caught and carried down: its weight, `CAUGHT` 40 kg × g × r along the turn, whatever the
  speed. That's where an overshot wheel's advantage comes from, as on real ones (the owner expected
  it; the first version only had the splash, so overshot was barely ahead). Still pool water floats,
  so only falling water's weight counts. The weight's push fades as the rim nears the falling water's
  speed (buckets fill less), adding drag `CAUGHT`·g·r·|t_y|·r / `FALL`, so an overshot wheel can't run
  away past its water (it once freewheeled at 34 rpm). The tachometer's wheel line gives the push held
  still and now (at the wheel's speed): joined to something faster, a wheel or engine past its free
  speed pushes back and brakes. Anything solid in the wheel's disc holds it still. A `BaffleBlock` (the owner's ask) keeps water out of
  its cell but has no collision, so paddles sweep through it: for shielding half a wheel from the
  current (`forceSolidOn` makes water treat it as solid; wheels only look at collision shapes). The tachometer on a hub adds a line from the last
  reading: not assembled, held still by a block (highlighted), no paddle wet, or wet paddles with
  the water's push each way, the net and the free speed (so water cancelling itself shows). Mass 20 kg hub + 25 kg a paddle
  (with its share of rim and spoke); inertia 2 + paddles × 25 × r²; bearing friction μ·m·g·r_journal
  (0.05, 0.15 m, the owner's ask): 16 N·m at radius 1, more with every ring. The hub is rated 2500 N·m. `client/WheelRenderer`: hub, a paddle at every ring cell lying
  along its spoke, all turning. Numbers are placeholders.
  Wind (done): `sim/wind/Wind` (pure, seeded): speed = base × local × gust × height. Base is the day's
  wind for the world, 3 to 6 m/s over days, × 1.25 in rain and 1.6 in thunder; local ±6% by place
  (power goes with v³, so about ±20%: the owner wanted placement a marginal gain), a pattern 384
  blocks across drifting 96 blocks a day downwind; gusts ±4% over seconds; height (h / 64)^(1/7), h
  above sea level. Direction: one prevailing bearing a world (from the seed), veering ±30° over days,
  ±8° locally; bearings are where it blows from, 0 north, π/2 east (`Wind.toward`). `power/Winds`
  reads it off a level (game time, rain and thunder levels; none under a ceiling). Map layer (ops and
  creative, beside Deposits): white calmest to black windiest over base ± 6%, blue streaks downwind,
  key with the scale and today's direction, hover for m/s and direction (`WindMapPayload`).
  Windmill (done): `WindmillBlock` (hub; FACING towards the placer is its front, the axle out of the
  back) and `SailBlock`: four equal arms of 2 to 16 sails in the plane square to the axle,
  assembled like the wheel (`WindmillBlockEntity`). Only the wind blowing straight at the front
  turns it (head = v × max(0, cos)): stall ½ρ·head²·Σr (ρ 1.225, a sail 1 m² at r), freewheeling at
  a tip-speed ratio of 3 (ω = 3·head / (L + 0.5)), clockwise seen from the front. Facing is the
  owner's design: a mill is built facing one way and it's for the player to find out (a fantail
  later fixes it), so the tachometer only says the wind it feels, never the angle or a share lost.
  Shelter: rays upwind from the hub and the four tips, the nearest solid block within 24 m taking up
  to 40% off. Sails 15 kg, hub 20 kg, the wheel's bearing friction, rated 2500 N·m.
  `client/WindmillRenderer` (stocks are the wheel's spoke, `windmill_sail` panels). The shaft's and cogwheels' item icons are flat 16 × 16 drawings (`tools/textures/gears.py`), not the rotor models (a cog seen edge-on looked like a plank). The stress view (the owner asked
  for room for it before the blocks): holding the tachometer tints every part of the networks
  around by its load, green under half, yellow, orange past 80%, red past 100%; looking at a part
  shows its name, torque over rating and rpm; a jammed network flashes its jam link. Drawn as
  boxes over the blocks like the walk overlay; loads sent only to a player holding the tool,
  quantised, a few times a second. 3: reading the world
  (paddle cells against water flow, the wind field). 4: the first consumer, a stamp mill crushing
  ore in a room.
- **Minerals and the creative tab:** every raw mineral the deposit families name is a plain item of
  the mod (46: `ConcordRegistry.MINERAL_IDS`, `MINERALS`; ids match the family files, so
  `concord:hematite` is the item). No vanilla resource comes out of the ground (the owner's call):
  coal is lignite, bituminous coal (the main mineral of coal measures and the trace one) and
  anthracite (a companion in metamorphic belts), redstone's mineral is cinnabar, and gold ("Native
  Gold"), diamond ("Rough Diamond"), quartz, amethyst, basalt and obsidian are the mod's own items.
  The three coals are furnace fuels (`data/neoforge/data_maps/item/furnace_fuels.json`: 800, 1600,
  2400 ticks); a workshop's ovens burn bituminous by default beside vanilla coal and charcoal, the other
  two once allowed in its screen. Nothing else makes or uses the minerals yet. Their 16 × 16 textures are drawn by
  `tools/textures/minerals.py` (Pillow; `python tools/textures/minerals.py <dir>` writes the PNGs and a
  `_sheet.png` at 8× to look at): change a mineral there and copy its PNG into `textures/item`. Every
  item of the mod is in the Concord creative tab (`ConcordRegistry.TAB`): add new ones to its list.
- **Block textures:** drawn by `tools/textures/blocks.py` (Pillow, like the minerals; writes the PNGs, two
  8× sheets with cube previews and GIFs of the animations). Controllers share one signature: a dark oak
  frame, iron corner brackets and a brass plaque with the structure's emblem on all four sides and the
  top (bell, crate, wheat, house, loaf, pick), over its material; no facing. Accessories are their own
  thing: the quern animates while it turns (`QuernBlock.WORKING`, set from `QuernBlockEntity` for 10
  ticks after the stone last moved), the oven faces its placer and shows fire and gives light 13 while
  baking (`OvenBlock.FACING`, `LIT`, from `OvenBlockEntity.serverTick`), the study desk's candle
  flickers. Animated textures are vertical strips with a `.mcmeta` beside them in `textures/block`.
  The table tops (Workbench, Study Desk) have their own bottom face; legs are still vanilla spruce log.
- **Mining (in slices).** Agreed design (the owner's calls): extraction is abstract, a chunk's stock is a
  number and nothing in the world is dug. A mine works the one chunk its controller is in. Its only
  structural rule is a 3 × 3 shaft from under the controller down to bedrock (no room, no working
  space), which reaches every family's depth band. Miners walk to the controller and work unseen for
  the shift (their body put away, the `Unseen` way), coming up with full hands, for the meal and at the
  end. What's dug is shares by mineral like a crop mix; until the chief sets one, everything by what's
  there, trace included. A mine on no deposit works the trace minerals at 0.2×. A colony knows a chunk
  once the prospector's pick has read it or a mine there has been manned; until then the mine doesn't
  say what it has. Slice 1 (done): the model and the saved data. `sim/mining`: `Geology` (units a
  chunk holds: a fundamental mineral's trace is 200 × its rarity and never runs out, a perfect core
  is 437.5× that, so 70,000 of iron; a family's main mineral is as abundant as the family, a
  companion that × its ratio, the richest family counts; `Lode`: start, left, abundance now, rate
  0.2 + 1.8a, `less`), `Digging` (`PER_HOUR` 8 units a miner-hour at rate 1, a placeholder; `natural`
  shares, `shares` from a mix, `dig`), `Reading` (the verbal scale) and `Survey` (a chunk's
  abundances as they were when looked at). The vanilla ores' trace minerals are bituminous coal, hematite
  (iron), malachite (copper), cinnabar (redstone), lazurite (lapis), gold, beryl (emerald) and diamond;
  rarities beyond the design page's eight are placeholders in `Geology`. `ConcordData.taken` (per
  dimension and chunk, by mineral: only what's been taken is saved) and `Colony`'s surveys;
  `settlement/Mines` (`lodes`, `dig`, `survey`, `known`, `item`: the mod's item of the mineral's id). `/concord deposit
  here|dig <hours>|survey|reset` works the chunk you stand in. Slice 2 (done): the Mining tech (off the Workbench,
  beside Agriculture: the owner's call; cost and samples are placeholders) and the prospector's pick
  (`item/ProspectorsPickItem`, made at the Workbench): right-click a block to read its chunk, whatever
  the depth: each mineral above trace on the verbal scale in chat, "Only trace amounts here."
  otherwise; it writes the colony's survey. Deciphering (`sim/mining/Lore`, the owner's design): a
  mineral's name is in the enchanting table's signs (`Glyphs`, vanilla's `alt` font) until the colony
  has read it, a letter at a time from the start. Reading starts when a survey first comes across it
  (`ConcordData.beginMinerals` from `Mines.survey`), costs `Lore.COST` 25 points a mineral, and takes
  nothing from the techs: `Research.decipher` gives the minerals in hand `Lore.SHARE` 0.25 of the
  points made, on top of them, shared equally (the owner didn't want points wasted on minerals),
  and, the owner's call, the points waiting unspent as well, at most as many a pass as are being
  made. The pool itself is capped (`Techs.POOL_CAP` 500, a placeholder; `ConcordData.setResearchPool`
  clamps it): past it points are lost.
  Progress is `ResearchState.minerals`. The pick's readout uses `Mines.name` (signs for what can't be
  read). On the client every good's name in the mod's screens goes through `ClientState.goodName`
  (a mineral in signs as far as the colony reads it, from `LorePayload`: sent on login, on a
  survey, every research pass while minerals are being read, and by the commands). Build such a
  name onto `Component.empty()` before appending to it, or what follows takes the signs' font.
  The items say it too: minerals are `item/MineralItem`, whose `getName` asks a namer the client
  sets at start-up (`ClientState.goodName`), so a stack's name is the viewer's reading and nothing
  about the stack changes as it's read (the owner's worry was duplicate hidden items needing
  conversion). The server sees plain names. Slice 3 (done): the mine. `block/MineBlock` (made at the
  Workbench once Mining is researched; placeholder recipe and vanilla textures); its one marked box
  is itself (what puts it in `controllersIn`), the marking tool refuses it. `Mines.shaft` checks the
  3 × 3 under it is open (no collision, or climbable) down to bedrock, cached 5 s; `Mines.problem`.
  Staffing is the owner's design: the chief sets a target in units a day (typed in the screen;
  right-click for the default, one novice's standard day here), and the mine wants
  `Digging.crew` = target ÷ one novice's day, rounded up, so a depleting chunk asks for more people
  for the same target. Shares are a mix like a farm's (`ConcordData.cropMix`, steps of 10%; the
  first change turns the natural shares into its own, `Digging.asMix`; kept with its zeros by
  `ConcordData.setMineMix`, so a mix with every share at nothing stays set and digs nothing); target is
  `ConcordData.mineTarget`. Miners (`Professions.MINER`, heavy, tiring 1.2, any hour) follow
  `settlement/MinerWork` (to the mine, dig until `Mines.CARRY` 64 in hand, haul by the rules,
  `Logistics.round` with the mine as the structure); a body walks it (`entity/MineWorkGoal`) and is
  invisible while down (made visible on stop and on load), `Unseen.mine` runs it without one. A
  dig is worked out a second at a time (`Mines.dig`: skill × productivity hours, whole units into
  hands, fractions kept per miner, `Economy.made` for labour). The first dig in a chunk the
  colony hasn't surveyed surveys it. A mine's goods (`Logistics.goods`) are only the minerals its
  colony's survey knows, so an unsurveyed mine says nothing of what it digs (and its screen has no
  Minerals or Distribution yet). Miners and workshop workers show in People through `Work.job` (`network/StaffView.Worker`;
  statuses as whole keys, `concord.miner.*`, `concord.workshop.status.*`; `client/WorkerStatus`).
  `Logistics.worked`/`isWorked` list farms, mines and workshops. Screen: `client/MineScreen` (`MineViewPayload`, `MinePayload`). Open: only the coals have a use yet (fuel); bread's labour
  value still prices its fuel as vanilla coal or charcoal (`Economy.RecipeBook`).
- **Structures, machines and processes (in stages; the owner's design, 2026-12-03):** adding a
  structure should be declaring it. Three parts that vary apart: a **structure kind**
  (`structure/StructureKind`, all in `StructureKinds`: controller block, station blocks, room rule
  NONE / ENCLOSED / EXCLUSIVE, profession, nameable, Logistics node; code asks the kind instead of
  checking block classes), a **machine** (a station with input and output slots, recipes from JSON,
  progress, and an effort source: a worker at it, rotation off the kinetic network, or heat), and
  **process work** (`WorkshopWork`: fetch inputs, tend, haul outputs by the rules, so a
  new structure needs no worker code). Ports cross a room's walls: a wall bearing is an axle
  through a wall that counts as wall (power usually comes from outside), later flues and pipes.
  Recipes live in JSON (the owner's call), the same shape as `chains.json`. Order: kinds, machines
  and recipes, process work, ports, then the ore works (stamp battery: rotation effort, a real
  kinetic load). Test by playing and unit-test what goes pure. Stage 1a (done): the kinds, asked by `Accessories`
  (`homeOf`, `belongs`), `Naming.nameable`, `Jobs.professionAt`, `Logistics.isWorked`. `Rooms.shared` too. Stage 2a (done): recipes. `sim/process/Recipe` (pure, parsed with
  `sim/econ/Json`): machine, inputs, outputs (fractional counts allowed), effort (WORKER hours of
  standard work, HEAT ticks of burn, ROTATION joules). `settlement/Processes` loads
  `data/<ns>/concord/recipe/*.json` on reload; milling and baking's numbers (`Baking.Rules`) come from
  `milling.json` and `baking.json` (`Processes.baking()`, 1000 work units an hour, the oven burning 4
  a tick), the same as `Baking.STANDARD` (`RecipeTest` holds them to it). Stage 2b (done): one batch
  engine for every machine, `sim/process/Batches` (inputs and outputs by index, progress, heat burnt
  at a rate with fuel lit as needed, work on nothing lost); `Recipe.spec()` turns a recipe into its
  batch. The quern and oven run on it (`Recipe.quern`, `Recipe.oven` from `Processes.baking()`);
  `BatchesTest` checks it against the old `Baking.mill`/`bake` over random states (kept as the
  reference). The generic machine block entity (slots laid out from a recipe, an effort source)
  comes with its first new machine, the stamp battery. Wall bearings (done; the owner's rule):
  power only crosses a room's wall through a `WallBearingBlock` (a full masonry block, a shaft along
  its axis). `RoomCheck.cellAt` lets the fill through every other kinetic part, so a shaft or cog in
  a wall is a gap (not enclosed) and one across the floor doesn't cut a room in two. A bearing is a
  tap point: `WallBearingBlock.intoRoom` gives the power into the room through it (−across × speed
  on the link to the part inside), on the tachometer now and in structure screens later (mock-up
  first). `KineticBlock.seals()` says which kinetic blocks still count as wall (the bearing, a quern's body).
  Powered querns (done; the owner's calls: a quern is turned by hand or by a shaft, never both, and
  flour's labour value falls with it): `QuernBlock` is a kinetic part, its spindle from below (axis Y,
  axle DOWN, a 37 kg·m² stone). Joined to anything kinetic it's powered (`QuernBlockEntity.powered`):
  nobody turns it, it puts `GRIND` 300 N·m of friction on the network while it has milling to do, and
  grinds GRIND × speed joules a second through `milling_powered.json` (rotation, 1200 J a wheat,
  placeholder). Its flour is credited no labour (`Workshops.made` with 0), so flour's labour per unit
  falls as powered querns take over. Progress resets when it changes between hand and shaft. A
  machine a shaft drives says what it puts in (`Machine.shaftPower`), which the flow's rates use.
- **Workshops (agreed 2026-12-03, replaces the per-kind machine structures):** one generic
  machine-room controller, the workshop. Machines placed in its working space define it: their
  recipes are matched into an internal graph (an output of one machine that's an input of another is
  an internal edge; inputs nobody inside makes are the room's imports, outputs nobody inside uses are
  its exports, plus surplus). Outside it's one Logistics node. The workshop screen shows the graph
  with theoretical rates (and measured ones beside them) and is the validation layer: bottlenecks,
  starved machines, missing imports. Physically the edges are carried out by workers walking them
  now, by belts or pipes later (they only decide what goes on them). The owner's calls: jobs are
  generic, a workshop's machines define its processes, and machines always need human tending
  (maintenance at the top of the tech, carrying materials at the bottom); skill is per work type (a
  recipe's work: milling, baking, crushing), and "baker" or "dresser" is only a label for what
  someone mostly does. A machine's recipe is inferred from the imports it takes, filtered against
  what it can make. Staffing comes from the graph (hand-worked machines need someone at them, and
  carrying is volume × distance along the edges). Bakehouses go: no migration, the owner rebuilds
  them as workshops. Stockpiles, farms, mines and houses stay as they are. Order: (1) the workshop
  kind and work-type skills, (2) the internal graph, read-only with rates (the screen: mock-up
  first), (3) process work driven by the graph's edges, replacing `BakerWork`, (4) the bakehouse
  removed, (5) the stamp battery as the first new machine (ore works numbers: four 150 kg stamps
  lifted 0.4 m twice a turn, about 750 N·m while crushing; recipes from `chains.json`'s stamp mill
  steps). Stage 1 (done): `sim/Works` (farming, milling, baking, studying, mining; heavy or light):
  experience is kept per work (`VillagerRecord.worked`, old saves' profession keys moved by
  `Works.migrate`: a baker's half milling, half baking), a profession is a label with `work()` (a
  baker's is milling, the oven bakes by itself), `Productivity.worked` credits the profession's
  work, job allocation matches workplaces to workers by work, People → Work lists skills by work.
  `WorkshopBlock` and the WORKSHOP kind (stations: any block some recipe runs on,
  `Workshops.isMachine`; `StructureKind.stations` is a predicate, and `Accessories.belongs` asks the
  controller's own kind, so a machine can belong to several); right-click lists its machines in
  chat. Not worked yet, and a quern in it still runs as its user's own until process work.
  Stage 2 (done): `sim/process/Flow` (pure, `FlowTest`): each machine's recipe inferred (first by id
  whose inputs are to be had: in the settlement's stock or made inside, settled in rounds; with none,
  its first recipe, idle, inputs missing), machines grouped by type and recipe, rates in batches a
  game hour (hand 1 / hours, heat 4000 / burn, shaft W × 50 / J), each group cut to its scarcest
  input, edges per item OK / STARVED / OVER / MISSING, exports for what nothing inside takes and
  surplus, problems worst first. `Workshops.view` builds it (a quern's effort: shaft if powered;
  power in from the room's wall bearings) into `WorkshopViewPayload`; `client/WorkshopScreen` (the
  approved mock-up: Graph with tinted edges, `Graph.Edge.tint`; Split panel; renameable title;
  header with machines and kW in, bearings on hover; worst problem, all on hover). Rates are per
  game hour (1000 ticks), not per minute as mocked. Planned imports and measured rates (the
  owner's asks): an import's rate can be typed in its panel (`PlanPayload` → `Workshops.plan`, kept by
  `ConcordData.plans` per workshop and item, right-click clears); `Flow.of(…, plans)` takes it as that
  import's supply whatever the stock. Every batch a machine works counts its intake and output
  (`Workshops.counted`, from the quern and oven; 50-tick buckets over the last game hour, in memory),
  and each line, group and end shows "theory · measured" (an internal line's measure: the taker's
  intake shared by what each maker made; to an export, what was made past what was taken). The Workers
  and Distribution tabs and "could also make" come with process work.
  Stage 3 (process work; the owner's model: workers aren't given machines, a task exists only while
  its conditions hold, a free worker takes the most pressing one or waits; multi-stop fetches kept).
  3a (done): `sim/process/Tasks` (pure, `TasksTest`): WORK (a hand machine ready with nobody at it,
  half pressing), MOVE (an internal edge: a maker holding it, a taker with room), FETCH (an import:
  a taker with room, some in the stores), HAUL (an export: held past what takers inside have room
  for); pressing = an emptier taker or a fuller maker; claims keep two workers off one task.
  `structure/Machine`: the one view of a machine (holds, room, put, take, size, hand, ready, work),
  on the quern and oven. 3b (done): `settlement/WorkshopWork` (the plan, BakerWork's shape: choose,
  arrive, giveUp, renew, stop) takes the board's most pressing task and works it: WORK stands at a
  hand machine (`Machine.work`, skill and experience in its work: milling for a quern), MOVE takes out
  then puts in, FETCH walks the stockpiles the workshop draws from (several stops) then puts in, HAUL
  takes out then carries by the rules (`Logistics.round`); what's in hand off shift is carried out.
  `entity/WorkshopWorkGoal` walks it, `Unseen.workshop` runs it without a body. `Workshops`: cached
  working space and plan (machines and flow, 5 s), claims (200 ticks, renewed), statuses, `wanted`
  (a worker a hand machine, plus one carrier for every `CARRIED_AN_HOUR` 60 items flowing, a
  placeholder; at least one), `tick` (experience and fatigue as the WORKSHOP profession, unseen
  work), `stationOf` (a quern in a workshop only turns when worked). `Professions.WORKSHOP` (block
  "tend", any hour, heavy) works `Works.CARRYING`, which isn't listed as a skill. Fuel: a heat machine's
  `Flow.Machine` carries the fuel it burns (the workshop's longest-burning allowed fuel in stock,
  `Fuels.allowed` by controller) and its burn; a heat recipe then takes burn ÷ that a batch as an
  input, so fuel is an import, fetched like any other (an oven's room for fuel is only what it's
  short of for its flour and 4 loaves more). Fuel is one import, `Workshops.FUEL` ("concord:fuel", shown as
  "Fuel"), whichever allowed fuel it is (the owner's ask: the item it named kept changing); a worker
  fetches the longest-burning allowed fuel the stores have (`Workshops.fuelToFetch`), and the oven
  counts the fuel items it lights for the measured rate. 3c (done): the workshop screen has tabs
  (Flow, Workers, then Distribution once Logistics is researched and Fuel where something burns; one
  `Tabs` per set, sharing the open tab), workers against wanted in the header, and `Graph.spacing`
  (the workshop's 80) so rate labels fit. The workshop is a Logistics node (StructureKind `node`;
  `Logistics.worked`, `holds`): its imports are its flow's (`Workshops.imports`, fuel as
  `Logistics.FUEL`), its goods its flow's exports (`Workshops.exports`); links, draws and
  structure-to-structure carrying work as for any worked structure (`Workshops.roomFor`, `putIn`,
  `dropAt`, `fuelRoom` for the node panel). Its Distribution tab is the shared `DistributionList`
  (sharing sent in `WorkshopViewPayload.Staff`); it's never a destination of its own (moving goods
  between its machines is its flow's), so its lists have no "itself". Buildings shows its machines.
  Stage 4 (done): the bakehouse is gone (block, screen, payload, `Bakehouses`, `BakerWork`,
  `BakeWorkGoal`, the BAKER profession, `ConcordData.heat`, every logistics case for it). Fuels are
  `settlement/Fuels` (`allowed`, `burn`; saved as "fuels" per structure), worker and fuel rows
  `network/StaffView`, a status's colour `client/WorkerStatus`. The Workshop is unlocked at the
  Workbench (my call, unconfirmed: machines come with their own techs, Baking the Quern and Oven); its
  recipe is the bakehouse's old placeholder. Saved "bake" timetable blocks load as the workshop's
  ("tend", `Colony.day`); WORKSHOP takes the baker's place in the tie order. Machines credit what
  they make to their workshop (`Workshops.made`), workers' hours go in as `Economy.workshopWork`.
  Stage 5 (done): the stamp battery (`block/StampBatteryBlock`: a horizontal camshaft, axles out of
  both ends, 60 kg·m², `CRUSH` 750 N·m while crushing, 5 idle; shaft only) on the generic
  `block/ShaftMachineBlockEntity` (one in, one out, its machine's rotation recipes picked by the
  item in, a fixed torque while it works, joules = torque × angle; `Machine` for workshops; credits
  no labour). Six crushing recipes (`crushing_*.json`: hours from `chains.json` × 60 000 J, the
  quern's rate) and their products (`ConcordRegistry.CRUSHED`: crushed cassiterite, crushed gold ore,
  quartz sand, pumice powder, obsidian grit, garnet abrasive; textures by `tools/textures/crushed.py`;
  `MineralItem`s whose name stays all in signs until their mineral, `CRUSHED_FROM`, is read in full: the owner's call).
  Unlocked by Mining (placeholder recipe and vanilla block textures). Its screen is the quern's
  layout (`MachineMenu.Kind.STAMPS`; the items its input takes come with the menu, since recipes are
  the server's). The chains page names machines now (Quern, Oven, Stamp battery) and the crushing
  steps are built.
  Grouped imports (done; the owner's design): a machine's recipes whose input is in a group show
  as one import, and the chief picks members in the side panel of that import's node (a tick each,
  stock, ▲▼ for priority; unread minerals in signs); the Fuel tab is gone. `settlement/Groups`:
  `FUEL` (every furnace fuel) and tagged groups (`TAGGED`: `#concord:crushables`, the six stamp
  inputs); members allowed by default: all of a tagged group, the coals and charcoal for fuel; kept
  as an ordered list per structure and group (`ConcordData.allowed`, saved as "allowed"; older
  "fuels" load as the fuel group). Workers fetch the first allowed member the stores have
  (`Workshops.toFetch`); the flow's rates follow the first allowed member in stock, else the first
  allowed (`Workshops.grouped`, `current`), and the other allowed members' products show as
  exports at 0 (`alsoMakes`; they're the workshop's goods for Distribution too). With nothing
  allowed the import stays so it can be chosen again. `GroupPayload` (allow, deny, up, down) →
  `Groups.act`; `StaffView.Group`/`Member` in `WorkshopViewPayload.Staff.groups`. A group's name
  is `concord.group.*` (`ClientState.goodName` for an id that isn't an item).
- **Heat, gas and liquids (in slices; agreed 2026-12-03, the owner's calls throughout).** Realistic,
  like kinetics. One pure solver for both, the circuit analogy: pressure or temperature is the
  voltage, flow (kg/s) or heat (W) the current, pipes and walls resistors, vessels and bodies
  capacitors, pumps and fires sources. Fluids: one fluid a network; height gives pressure (about
  9.8 kPa a block of water, the outside air about 12 Pa a block); pipes have Darcy–Weisbach friction
  (laminar and turbulent), the fluid's momentum (spin-up, water hammer, as far as 20 Hz shows it)
  and real diameters (a few sizes to choose); gas is ideal (hot gas is light, so draught isn't
  special-cased: a chimney is a pipe of hot gas, and a colder flue draws less; mass flow peaks
  near twice the outside temperature) and steam compresses; no air pockets. Pumps are shaft loads
  (pressure × volume flow). Pipes, flues and wall pipes cross room walls as ports, like the wall
  bearing. Water: rain cisterns (roof area × rainfall, the wind system's weather), river or lake
  intakes, wells (each chunk's aquifer refills at a rate by humidity, a mine-like stock), a humidity
  field from the biomes' temperature and rainfall (a claim-map layer), seawater salty and a solar
  still to clean it; no atmospheric water generator. Gas networks from the start, so smoke and
  flue gas can be routed freely; gas carries heat and smoke; coal gas from coke ovens is a fuel.
  Smoke in rooms is only visible and measurable for now. Heat: machines have temperatures and heat
  capacities and lose heat to their room and through its walls (one conductance a room, from its
  lining); recipes need a minimum temperature and an amount of heat; fireboxes are their own block
  (the GTNH way) heating what touches them, with a fuel and an ash slot (ash chokes the grate and
  is raked out by workers; later potash); blower off a shaft force air; the oven loses its fuel
  slot and sits on a firebox (no migration: the only world is a dev world). Fuels are data: MJ/kg,
  moisture, volatiles, ash, sulphur, mass an item (a coal 1 kg, a log 5, a plank 1); air needed
  (about 10 kg a kg of coal, 6 of wood) sets how fast they burn, so burn time follows the draught;
  modded fuels without data come from their vanilla burn time. Steam: boilers (about 2.6 MJ a kg
  from cold, pressure on the saturation curve, safety valves) and steam engines (5–10%). Charts of
  the critical readings (temperature, pressure, burn, level) in firebox, boiler and tank screens;
  instruments (thermometer, pressure gauge) are held, with a chart popup (mock-ups first). Heat as
  a market good and district heating: not for a long while. Lag plan: only things that matter are
  nodes, pipe runs collapse to one link, heat steps once a second, fluids every tick, unloaded
  chunks freeze. Order: (1) the solver, (2) heat: fuels, fireboxes, ash, rooms, thermometer, the
  oven, first charts, (3) gas: flues, chimneys, flue ports, blower, smoke, gauges, (4) liquids:
  pipes, tanks, pumps, intakes, cisterns, wells, humidity, salt water, the still, (5) fluid slots in
  machines (flow graph, task board), the washing table, (6) steam, (7) kiln, coke ovens and coal
  gas, the rest of the ore chain. Slice 1 (done): `sim/flows` (pure, tested): `FluidNetwork`
  (junctions: closed volumes, gas by the ideal gas law, liquid by its bulk modulus; open tanks;
  fixed nodes at the outside pressure plus a gauge; pipes with friction, momentum, the upstream
  node's weight between their ends, valves, minor losses, pump boost; heat and smoke carried
  upwind; sources; implicit steps with friction linearised and refined twice; masses carried
  exactly, an emptied node's outflow cut to what it holds; a gas volume's warming or cooling this step
  goes into the flow solve as mass put in or taken out, `expansion`, else warming gas left pressure
  jumps of tens of Pa behind it), `ThermalNetwork` (bodies, fixed
  temperatures, conductances; implicit), both solved by `Spd` (conjugate gradients on a graph
  Laplacian plus a diagonal, solving for the change), `Friction` (laminar, Swamee–Jain, a blend
  between), `Fluid` (water, air, flue gas; SI units, a block is 1 m). Tests: `FluidNetworkTest`
  (hydrostatics, levelling, Darcy–Weisbach steady flow, momentum, water hammer, pumps, spills, gas
  vessels, draught, downdraught, the temperature optimum, smoke conservation, huge steps),
  `ThermalNetworkTest`, `FrictionTest`. Nothing in the game uses it yet.
  Slice 2 (done): heat in the game. `heat/Heat` builds a `ThermalNetwork` once a second from every
  loaded `HeatBody`, the rooms they stand in (capacity: cells × 1206 + lining × 1e5 J/K; walls from
  the lining's U values) and the outside air (by biome, 25 × its temperature − 5 °C), contact 150 W/K
  between touching bodies; it keeps each body's heat in and loss for the readings. Fuels are data
  (`data/concord/concord/fuel/*.json`, by item or tag: MJ/kg, kg an item, moisture, volatiles, ash,
  sulphur, air a kg, ignition; `sim/flows/Fuel`, `settlement/Fuels`; anything without data from its
  vanilla burn time). The firebox (`FireboxBlock`, after Baking; vanilla blast furnace textures for
  now): fuel and ash slots, 6 g/s of air less what ash chokes (2 kg chokes it, 90% at most),
  kindles from its own fire or what kindles easily (volatiles ≥ 0.3 or ignition ≤ 360 °C), heats
  what touches it; ash (`concord:ash`, 0.5 kg) is raked out by a shovel or a workshop worker (its
  hand work once a quarter choked, trains carrying). Its recipe `burning.json` is a BURN effort (kg
  of fuel; the flow adds the fuel import). The oven has no fuel slot: flour and bread, bakes at
  180 °C or more at 200 kJ a loaf (HEAT recipes: joules at a temperature), drawing 60 W/K above
  100 °C; about 6 min real time to come up to heat and 28 s a loaf (bread got slower; balance
  later). Readings (`heat/Readings`, 150 points over 3 game hours, in memory) go out as
  `HeatReadingPayload` (refreshed as "heat"). The thermometer (`ThermometerItem`, after Baking):
  held, the block aimed at's °C above the hotbar (`client/HeatView`; the outside air where you
  stand when it isn't a heat body); used on one, `ThermometerScreen` (heat in and out, the room's
  °C, a chart with the °C its work needs dashed). The firebox screen is wider with the same chart
  (`client/HeatChart`: a pane a unit). Mock-ups approved in chat; the thermometer's recipe and
  texture are placeholders.
  Slice 3a (done): flues. `FlueBlock` in three bores of one iron pipe (`flue_small` 0.1 m,
  `flue_medium` 0.2, `flue_large` 0.4: the owner's call over two kinds) joins flues, `FluePortBlock`
  (a brick a flue crosses a wall by; its bore is the narrowest flue beside it) and a firebox on any face but its mouth, as many as it has (the owner's call: an oven sits on top);
  sneaking with an empty hand steps its damper in quarters (plain right-clicks build on it as on any block) (a plate: `FlueGraph.damper`, loss 0.5 + 200 ((1 − open) / open)², so ½ gives a fire about 87% of its air and ¼ about 50%; dampers in a run add up). A pipe end vents through the face opposite its one
  neighbour, if open. `sim/flows/FlueGraph` (pure, `FlueGraphTest`) turns cells into a
  `FluidNetwork` (runs collapse between key cells; a firebox is a junction fed through its grate,
  loss `GRATE_LOSS` 650 / open², so 5 m of 0.2 m at 600 °C draws about 7 g/s); `heat/Flues` builds
  them from fireboxes with a flue beside them (rebuilt on a flue change and every 30 s; an unchanged one carries on as it was, a changed one keeps temperatures and flows)
  and steps them a second before Heat: the fire holds its node at the firebox's temperature, the
  grate's flow is the fire's air (at least 0.3 of an open grate's from the room, its smoke spilling
  back: a cold chimney smokes until it warms; `FireboxBlockEntity.spill`), its exhaust's heat goes up
  the flue (`HeatBody.exhaust`). Pipe walls (2 W/m²K, lagged; bare iron killed the draught) cool the
  gas exactly and warm their room; vents indoors put gas, smoke and heat into the room. Smoke is a
  room's flue gas (kg; `Heat.vent`, `Heat.smoke`: share of its air), six air changes an hour (a room opened up or rebuilt lets its smoke out), smoke
  particles past 0.2%; nothing else yet (the owner's call). The pressure gauge (`PressureGaugeItem`):
  held, a flue's Pa and g/s, a firebox's draught or the room's smoke (server side, every 10 ticks);
  used, the thermometer's popup in its gas kind (`HeatReadingPayload.GAS`, refresh "gauge"). The
  firebox screen shows its draught and charts it in Pa. Flues, the port and the gauge come with
  Baking (my call, unconfirmed). `item/Instruments`: the reading tools pass through machine screens.
  The flue view (`client/FlueView`, `FlueViewPayload` once a second from `Flues.view`, the stress
  view's way; the owner asked for it): while the gauge is held or pinned (sneak-use), every flue step
  within 48 blocks as a wide line coloured by its pipe's pressure, flow, temperature or smoke (sneak-hit
  cycles), white chevrons crawling the way the gas goes (faster with more), a box at each vent (green
  out, amber in), each pipe's reading over its middle within 16 blocks. `FlueGraph.Built.path` gives
  each pipe's cells in order. For liquids later, pressure over a pipe's rating becomes true stress.
  Slice 3b (done): the blower and the brick firebox (the owner's calls). `BlowerBlock` (a fan, a smith's
  crank blower: kept a fan when a real blower would be positive displacement, so renamed; the owner's
  call. A kinetic
  load: push × the air it moves ÷ (0.5 × speed), `BlowerBlockEntity.load`, put on the network once a
  second by its ticker) faces a firebox's mouth and pushes air through its grate
  (`FluidNetwork.boost` on the grate pipe; without a flue, air × √(1 + push / 10 Pa)): by hand a
  crank's push (80 Pa full) fades over 4 s, right-click or a workshop's worker (a hand machine with no
  recipe, `Workshops.isMachine`; wanted while what its firebox heats is under its least °C + 20); off a
  shaft 120 Pa at 60 rpm, growing as rpm², no cap (what it costs the shaft limits it; the owner's call). A firebox's door leaks (`FlueGraph.MOUTH_BORE`/`MOUTH_LOSS`):
  pushed past the outside's pressure (blown harder than its flue carries) smoke comes out of its mouth
  into the room, under suction a little air leaks in; the flue view shows it as a vent. Blown, a firebox draws about twice the air
  (the grate still takes most of the pressure, so bore matters little yet). The firebox is brick
  (`FireboxBlockEntity.MATERIAL`, up to `MAX_C` 1000 °C), hot inside and cooler outside (my call, the
  owner happy to leave it to me): the inside (1.5e4 J/K: fire, lining, what it touches) is joined
  through the lining (40 W/K) to a brick shell (3e4 J/K, `HeatBody.Shell`) that alone loses to the room
  by convection (10 W/m²K) and radiation (ε 0.9, linearised each second, `Heat.shellLoss`) off its
  faces not against a full block. Coal on a 5 m flue: a bare box about 550 °C inside, an idle oven on
  it about 370 °C, baking about 215 °C; blower to ~27 g/s crack it. Before, its only loss was 8 W/K,
  so a bare box ran up towards coal's flame temperature: past it it cracks, whole to broken in a minute, and
  breaks dropping what it held; a brick (right-click) mends a quarter. Workers don't mend yet. Its
  screen's title row shows the material and limit, or how sound it is once cracked; firebrick
  (kiln slice) and steel boiler fireboxes come later as their own blocks.
  Slice 4a (done): liquids, generic from the start (the owner's call). Fluids are data
  (`liquid/Fluids`: built-in water, air, flue gas; more from `data/<ns>/concord/fluid/*.json`); a
  `Fluid` lists what it carries (salt in water, smoke in gas) and `FluidNetwork` tracks any number of
  carried shares, mixed by mass where streams meet (smoke is share 0), plus one-way pipes and fixed
  nodes with shares. `sim/flows/PipeGraph` (pure, `PipeGraphTest`) is the liquid side of FlueGraph:
  pipe cells, tank columns (open-topped tank nodes, stacked tanks one column), intakes (fixed at the
  head of water over them), spilling ends (one way). `liquid/Liquids` builds a network from every
  tank and intake (anchors, by their block entities), of one fluid (the first a tank holds, else
  water; a tank of another fluid doesn't join), steps it every tick (0.05 s), writes tanks back
  bottom up every second, spills with particles, and bursts a pipe past its rating (100 mm 0.6 MPa,
  50 mm 1 MPa, 25 mm 1.6 MPa). Blocks: `PipeBlock` (25/50/100 mm, sneak-use steps its valve),
  `PipePortBlock`, `TankBlock` (1 m³, `TankBlockEntity`), `IntakeBlock` (salty in ocean or beach
  biomes). The Plumbing tech (after the Workbench; my call, placeholder cost) unlocks them. The
  pressure gauge reads pipes (kPa, L/s, % of rating) and tanks. Pipes are always full (no air
  pockets): a rebuild carries each junction's mass over. The tank screen (`client/TankScreen`, the approved mock-up: a gauge, m³ held of
  m³, depth and kPa at its foot, in and out L/s, time to full or empty, a chart; `HeatReadingPayload`
  kind TANK, refresh "tank") opens on right-click. The gauge's popup reads pipes (kind LIQUID: kPa, L/s,
  % of rating) and the flue view shows liquid pipes too (`Liquids.view`; `FlueViewPayload.Values.rating`
  > 0 marks a liquid pipe, coloured by pressure over its rating like the stress view); the view is sent
  once a second from Liquids (`Flues.sendView`). Next, 4b: the piston pump, cisterns, wells and humidity, the still,
  irrigation.
- **Pumps and wells (liquids slice 4b, agreed design).** The piston pump (`block/PumpBlock`, a kinetic
  block: outlet faces the placer, inlet opposite, shaft across) is positive displacement: `sim/flows/Pumping`
  (0.5 L a turn, `set` from the shaft's speed, `suction` losing flow past 6 m of lift and none at 8,
  `torque` = Δp × displacement ÷ 2π ÷ 0.85, so a shut valve loads the shaft too). In the solver it's
  `FluidNetwork.displacement(pipe, set, STIFFNESS)`: a push k(set − Q), linear in the flow, so it's taken
  in with the resistance (6 MPa a kg/s); `head(pipe)` reads it. Its suction goes by its inlet's pressure
  averaged over a second (`Pumping.felt`, kept by `PumpBlockEntity.feel`): fed back raw, a tick's kick from
  its own change of flow was past the whole 6 to 8 m band and it switched off and on every tick. A one-way
  pipe pushing backwards is shut inside `FluidNetwork.step`'s solve (not zeroed after it, which left the
  node behind a stopped pump at −1 MPa, so no pump ever primed from rest); test pumps through
  `PumpTest.drive`, which runs the game's loop, not by setting `displacement` alone. `PipeGraph` makes a pump two 1 L junctions
  with a one-way pipe between, joined only on its inlet and outlet faces (stand-in keys). Liquids sets it
  every tick from `PumpBlockEntity.turning()` and tells it what it pushes; the shaft load goes on once a
  second when it's moved. Whichever is weaker gives: a pipe bursts (`rating`) or the shaft shears (150 N·m,
  about 1.6 MPa). Wells: each chunk's aquifer (`sim/flows/Aquifer`, owner's call: recharge, not a stock)
  is a table `Wells.water` (the generator's ground at the chunk's middle, not as built, minus a depth from
  noise and the biome's wetness) and a 200 m³ store; drawing it drops the water up to 8 m, refilling at
  recharge × the share missing (`rest` in closed form while unwatched). A well gives by how far it's drawn
  down (the owner's call, kept gentle): the ground's water seeps into the well's own (`PipeGraph.Well.resistance`,
  a bore junction behind a pipe with `FluidNetwork.resistance`) at `Aquifer.given` kg/s a metre, (1 + 6 ×
  recharge) × the share of the store left, so drawn hard its water stands under the water around it (the pump
  feels that as lift) and an emptying store gives less, down to about what refills it however deep the pump.
  What it gives is the seep pipe's flow, in less out (`Liquids.wells`, which sets the resistance each second).
  A tank or intake straight against a pump's inlet or outlet joins it. `ConcordData.aquifers` keeps what's
  missing, per chunk. A well head (`block/WellBlock`) sits over a shaft open (no full block, or a pump) straight
  down, and is a riser: a pipe cell joining only above and below (`PipeGraph.Cell.vertical`), so a pump on
  top draws up through it. Pipe cells in its column whose floor is under the water draw from a fixed node at the water's surface (`PipeGraph.Well`),
  whose gauge follows the aquifer every second; the network is rebuilt when the water leaves a pipe.
  Right-click a well head for its screen (`client/WellScreen`, approved mock-up: water depth, drawn down,
  refilling, drawing, shaft; a chart from `Liquids.recordWells`, `HeatReadingPayload.WELL`; ClientState keys
  readings `pos * 8 + kind` now); the prospector's pick says how far down the water is. Numbers are placeholders; both are in Plumbing.
- **Goldens only guard the paths play went through.** Before moving logic, mutation-check it (break a
  line, see if a test fails) and give each uncaught edge a unit test (`HungerModuleTest`,
  `SittingsTest`, `MarketModuleTest`, `LabourModuleTest`, `PayModuleTest`). Golden traces must be
  recorded on the build before the move, never after. The JUnit stub's double `assertEquals` must
  fail on NaN against a number (as JUnit does), or NaN mutants slip through.
- **Goldens predate** the meal hour, `TravelDay` and births: they replay through compatibility shims
  (`Settings.mealHours` false → the old midday rule; Replay's `withoutMeals`). Record fresh goldens on the
  current build before the next stage moves logic. The forecast doesn't model births, walking or the
  meal hour yet (it uses the old midday rule).
- **Commits** (check `git status` first):
  `git -c user.name="Mindaugas Taujanskas" -c user.email="mindaugas@users.noreply.local" commit`,
  with the session's attribution lines at the end of the message.
  Git can't delete its lock files from the device shell: afterwards, `mv` any
  `.git/HEAD.lock`, `.git/index.lock`, `.git/objects/maintenance.lock` to `.git/stale-*`.

## Code map (`src/main/java/dev/concord/`)

| Package | What's there |
| --- | --- |
| `settlement` | Server logic: `Access` (path-based reach), `Homes`, `Stranded`, `Farms`, `FarmView`, `Planting` (crop mix), `Labour` (patches, load, tending, farmer status), `Jobs` (allocation, harvest, hauling), `Research`, `Construction`, `Accessories` (Town Hall and Stockpile accessories), `Buildings`, `Meals` (periodic pass, food points), `Economy` (hunger, sittings, demand, labour value, scarcity, paydays, cached stock counts, market samples), `Granary`, `Wages`, `MarketHistory` (one commodity's history for its owner; the future export's source), `Traces` (the live Probe; `/concord trace` writes JSON lines), `ForecastExport` + `Forecasts` (scenario export, runs off-thread), `Births` (checks at day close, births on the pass), `Walking` (travel costs; `Travel` is teleporting), `Naming` (villager and structure names), `Logistics` (which stockpiles each structure takes from and delivers to, each farm good's rules, haul plans; the logistics page's links and edits), `Workshops` (machine rooms: machines, flow, task claims, logistics, view), `Fuels`, `Processes` (recipes), `Library` (its desks and bookshelves), `Rooms` (controllers sharing a room), `WorkshopWork`, `FarmerWork` and `MinerWork` (a workshop worker's, a farmer's and a miner's steps, with a body or without), `Carrier` (a worker's hands), `Unseen` (villagers without a body working through the same steps), `Sleep` (rest and naps taking fatigue off), `Deposits`, `Mines` (what a chunk holds now, digging it, a colony's surveys, minerals' names as a colony reads them; the Mine structure, its shaft, crew, view), `Marking`, `StructureInfo` |
| `sim` | Pure, unit-tested logic: `sim/flows` (fluid and heat networks: `FluidNetwork`, `ThermalNetwork`, `Friction`, `Fluid`), `Professions` (every job's names and settings), `JobAllocation`, `Patches`, `CropMix`, `Baking` (milling and baking's standard numbers; the reference quern and oven), `Techs`, `Loyalty`, `Policies`, `Hunger` (rates, sittings), `Market` (scarcity, going wage, pay), `History` (packed hourly/daily rings per item); `sim/econ`: `Probe`, `Trace` (every economy step's inputs and outputs), `Json`, `TraceCodec`, modules `HungerModule`, `Sittings`, `MarketModule`, `LabourModule`, `LabourValue`, `PayModule`, `BirthModule`, `TravelModule`, state interfaces `HungerState`, `VillagerAccess`, `SettlementMeals`, `FoodStore`, `ColonyLabour`, `FarmLog`, `ValueState`, `Payroll`, `PayState`; `sim/forecast`: `Scenario`, `Run`, `Event`, `Growth`, `Forecast`, `Rows`, `Main`, `Blueprint`, `Sweep`, `Expr`, `Paths`, `Report`, `SweepMain`; `sim/chains`: `Chains`, `ChainsPage`, `ChainsMain` (the processing chains page); `sim/logistics`: `Distribution` (the rule cascade, haul plans, day tallies), `Rules` (edits to a good's list), `Layout`, `Routes`; `sim/mining`: `Geology`, `Digging`, `Reading`, `Survey`, `Lore` (deciphering) |
| `world` | Ore deposits: `DepositField`, `Family`, `Noise`, `BiomeProbe` (data in `data/<ns>/concord/family/*.json`) |
| `entity` | `ConcordVillager` (carries harvests) and goals (`SleepAtHome`: beds, naps, sleeping rough; `Eat`, `FarmWork` (walks `FarmerWork`), `WorkshopWork` (walks `WorkshopWork`), `MineWork` (walks `MinerWork`), `Study`); `Described` gives a goal a debug description |
| `data` | `ConcordData` (saved data: colonies, settlements, villagers, marks, crop mixes, workplace priority/cap, structures' stockpile links, per-good rules and what's been sent today), `VillagerRecord` (traits, due and rest ticks, parent), `EconomyData` (separate saved data: hunger, pay, portions, wage baskets, demand, labour per unit) |
| `block`, `menu` | Blocks; `MachineBlockEntity` with `QuernBlockEntity`, `OvenBlockEntity` and `ShaftMachineBlockEntity` (the stock and work inside a Quern, an Oven, a Stamp Battery); `StockpileMenu`, `MachineMenu` (a Quern's or Oven's slots, locked as a bakehouse's station) |
| `network` | Payloads; `ConcordNetwork` registers them. `AdminSnapshotPayload` feeds the admin menu |
| `client` | Screens (`FarmScreen`, `WorkshopScreen`, `MineScreen`, `HouseScreen`, `WorkbenchScreen`, `ClaimMapScreen`, `AdminScreen`), `DistributionList` (a worked structure's rules per good, in its screen), `StockpileScreen` and `MachineScreen` (the slot containers, drawn in code), `ClientState` |
| `client/ui` | Reusable UI kit: `ShellScreen` (sidebar tree + page area), `KitScreen` (plain screen hosting the kit), `Sidebar`, `Table<T>` (sortable, selectable; `form()` for headerless label/control lists), `Cell` (text, stepper, dropdown, toggle, link, expander, bars), `Tabs` (villager details), `TitleEdit` (renaming), `Tree` + `Folds` (foldable groups; Sidebar uses Folds too), `Split` (draggable divider: sidebar, Jobs, People, Timetables), `Chart` (Market page), `Graph` (Logistics page), `Popup`, `Page` (`Page.fit` cuts a name to keep what tells it from its neighbours: "Bake… (flour)"), `Rect`, `UiContext`. Meant for later structure screens with heavier logistics too |
| `client/admin` | Admin pages: Overview, Research, and per settlement Summary, People, Jobs, Wages, Market, Buildings, Logistics, Policies |
| `debug` | Debug tool: controller inspect; mob path tracking plus a chat log of goal changes (`PathTracker`) |

## How the main systems work (short)

- **Bodies and no bodies work the same (the owner's rule).** A villager past the body cap (or
  stranded) must do exactly what one in the world does, unseen: same steps, same machines and
  stockpiles, walks costed from path lengths. Done for workshop workers: `settlement/WorkshopWork` is the plan
  (a task off the board; it picks a target, the runner gets there, then `arrive`); `WorkshopWorkGoal`
  walks a body through it, `Unseen.workshop` runs it without one (each pass's time, a walk's cost from
  `Walking.length` at the walking pace × the day's multiplier, carried over passes). Hands are a
  `Carrier` (`ConcordVillager`, or `Unseen`'s kept in `ConcordData.hands`, saved, counted by
  `Logistics.carried`, handed to a new body in `Villagers.spawnBody`). Quern claims are by record id.
  Done for farmers too: `settlement/FarmerWork` is their plan (harvest and sow, tend, haul: the
  old `FarmWorkGoal` logic over a `Carrier`), `FarmWorkGoal` only walks a body through it, and
  `Unseen.farm` (from `Jobs.farmUnseen`) runs it without one: walks to and from the farm cost
  `Walking.length`, hops from plot to plot the blocks between them (a path for every plot would
  cost more than it tells), a plot tended takes its 60 ticks, and their patch gets `Labour.tend`
  each pass on shift. `Jobs.harvest` only fills hands now (`Carrier.asHand` sows from them);
  `Jobs.simulate` and `farms.simulatedHarvests` are gone, and nobody shows "away" at a farm.
  Farmers, miners and workshop workers have their own walkers in `Unseen` (`forgetFarming`, `forgetWorkshop`; `forget` drops them all).
- **Professions** (`sim/Professions`: farmer, workshop, scholar, miner) are the one place each job's names live: profession id (saved,
  wage baskets), timetable block kind (saved), workplace kind (lang), tie order, heavy/light hunger,
  seated (a workplace seats no more than it wants), default hours (config `<block>Hours`) and
  timetable colour. `Jobs.professionAt` is the one place a structure maps to its profession;
  `Jobs.known` caches it per settlement for code without a level. Never add a second list of jobs.
- **Ageing and family:** names are first + surname (`Villagers.randomName`, `childName`, `surname`).
  Births pick a second parent (`Births.otherParent`); traits still come from the expecting parent so
  birth traces replay. `Births.age` gives each villager a birthday and lifespan once
  (`villagers.lifespanDays` ± `lifespanSpread`) and `Villagers.oldAge` ends them. The forecast doesn't age.
- **Fatigue** builds as villagers work (the owner's design): every pass worked adds `gainPerHour` ×
  the profession's tiring (`Professions.Profession.tiring`, config `<block>Fatigue`: farm 1, tend 1,
  study 0.6) × `nightFactor` (1.1) in the antisocial `nightHours` (22–06), and past `baselineHours`
  worked since they last slept each hour is harder (`Fatigue.effort`, `overtimeGrowth` 0.25: the 9th
  hour 1.125×, the 10th 1.375×; `VillagerRecord.awake`, saved, reset by a whole block of sleep)
  (`Productivity.worked`/`tire` → `Fatigue.afterWorking`, called where experience is added). Walking
  doesn't tire (the owner's call; it still counts for hunger). A standard 8 h day adds 8 and a
  night's sleep (bed hours, 8 h) takes 8 off, so overtime only comes off in naps or on a free day. Output drops past `threshold` (8). The day roll only settles strain:
  a day whose peak (`VillagerRecord.peak`, saved) went past threshold + `strainSlack` (1). Overtime strains.
  Night work (the owner's call, both): loyalty's work factor × (1 − `nightWorkLoss` 0.5 × the share
  of their work hours in `nightHours`; `Productivity.nightShare`, `Fatigue.workFactor` with night),
  and sleep out of bed hours (`!ConcordConfig.bedtime(hour)`) takes `daySleep` (0.75) of `restPerSleep` off an hour.
  People → Summary's Work factor has a tooltip for both (`AdminSnapshotPayload.Strain`: strained days, night share). The forecast still uses
  `Fatigue.afterDay`.
- **Sleep** (`settlement/Sleep`): sleep takes fatigue off, `restPerSleep` per whole `sleepHours` in one stretch (`Fatigue.blocksSlept`; 1 fatigue an hour by default, the owner's call). `Sleep.wantsRest`:
  off shift and in bed hours (config `bedHour` 22 to `wakeHour` 6, not `level.isNight()`; sleep is never a timetable block, work comes first: the owner's call), or by day when not at a sitting: night workers (today's or yesterday's day touches `nightHours`) until rested, others a nap past the threshold. Bodies: housed (a bed from
  `Homes.homeOf`) sleep in it with the old walking code; unhoused lie down (`Pose.SLEEPING` only, no
  sleeping pos): it rests them exactly as a bed does (the owner's call; `roughSleep` is gone). Without a body: counted by the same rule. The forecast still rests by
  the day (`Fatigue.afterDay`, `restPerDay`).
- **Timetables are weeks** (the owner's call): a `Timetables.Week` is a name and seven days, each a
  `Timetable` (blocks and its own meal hour); a villager keeps one week (`VillagerRecord.timetable`,
  "" for the standard week: every day `standardStart` 9 for `baselineHours`, an hour more with the
  meal inside, so 09–18). Days start at 06:00 (`Timetables.day(dayTime)`, day 0 is Monday), so a
  night shift stays in the day it starts. `Shifts.today()` is kept by `Meals` every tick;
  `Shifts.of` is today's day, `Shifts.week` the lot, `placesOf` every workplace of the week
  (who's on a farm's list), `placesToday` today's (walking). Blocks can't overlap, but a day can
  have several of a kind, job included (the one-job-block rule is gone). A day with no blocks is a free day:
  they keep their job and the workplace is short that day (the chief's to cover). Shift places are
  kept by `Timetables.slot(day, block)`; `Jobs.shifts` places every day by itself and job openings
  come from each workplace's least-covered day of the week (not the mean: shift blocks on a few
  days once left the other days' job blocks with no job), so they don't change as days turn. Old saves' single days load
  as the same day all week. The Timetables page shows the week as seven strips (click a day to edit
  its blocks, "Copy to" puts it on others: `TimetableActionPayload.day`, action "copy").
  The standard week can be changed too (the owner's call): `Colony.standard` (saved, null until
  edited) through the same page and actions under the name "" (`Shifts.standardOf(colony)`: the
  chief's own with Timekeeping, else the config's; "reset" puts it back; it can't be renamed or
  deleted). `/concord timetable add|clear` work on every day. Hunger, pay's meals a day, night share and
  sittings all go by today's day. The forecast knows one day only.
- **Calendar** (`sim/Calendar`, pure): four weeks a month, twelve months a year (336 days), from
  the level's day time like the week; day 0 is Monday 1 January, year 1. Shown on the claim map
  beside the clock and on the Overview. Nothing else goes by it yet.
- **Colony events** (`Colony.Event`, the last 40, saved): `ConcordData.log(colony or settlement,
  kind, names...)` notes one at `Shifts.dayTime()`; kinds so far born, died, joined, researched
  (lang `concord.event.KIND`). They go out as `AdminSnapshotPayload.ColonyView.events` and the
  Overview lists them newest first under "Recent". Log anything the chief would want to have seen.
- **Clicking a villager** in the world opens their chief the admin menu on their profile
  (`AdminFocusPayload` then the snapshot → `AdminScreen.profile`: People, them picked, Summary);
  anyone else gets the old status line. People's Status column is `Villagers.doing` (`Work.status`),
  with the job's own word while at work. Job priority is a signed number (`JobAllocation.LOW` −9 to
  `HIGH` 9, 0 by default; saved as "prio", old low/normal/high load as −1/0/+1).
- **Structures stay on their claim** (the owner's rule): `RoomCheck.around` gives OUTSIDE_CLAIM for an
  enclosed room whose cells or walls reach a chunk not on its controller's claim (`RoomCheck.claim`; an
  unfounded Town Hall goes by `startingClaim`, a controller on no claim isn't checked). `RoomCheck.anywhere`
  skips it (heat rooms). A farm's range is clipped to its claim (`Farms.space`, `plots`, `Farms.claim`)
  and saved farm boxes are cut to it along chunk lines (`Marking.onClaim`). Largest room wins
  (`around`); stairs, slabs, walls, fences, gates and bars are building, not furniture.
- **Everything is path-based.** A `Destination` is blocks plus stand spots; only complete paths count.
  Unloaded villagers are judged from the Town Hall's working space (`Access.hallKey`).
- **Villagers** idle around the Town Hall, or around their farm by day while farming.
  Loyalty = 30·food + 25·housing + 25·pay + 10·work + 10 (pending amenities).
- **Economy:** hunger builds by activity (farm 1/8, study 1/10, free 1/16 meals an hour); sittings at
  wake / the meal hour / after work by timetable (game-time fallback with the daylight cycle off);
  every timetable has a fixed, movable 1 h meal (`Timetable.meal`), never worked. Old traces
  (`Settings.mealHours` false) replay with the old midday rule. Value =
  colony labour per unit (recipes for the rest, base values otherwise) × scarcity (days of cover,
  on stock averaged over ~24 h). Daily history points are the day's mean of its hourly samples.
  Daily payday: going wage = max(fed, 0.3 × value made); pay = (food × fed + basket) ÷ going.
  Day closes are staggered by id (colonies in the first 100 ticks, settlements the next 200).
  Economy reads stock through a 10 s cache (`Economy.stock`, the stockpiles alone; the market also
  counts what villagers carry, `Economy.held`): never scan stockpiles on a hot path.
  Market history is fetched on demand (`MarketRequestPayload`), never pushed in the snapshot.
  Meal lines (the owner's ask): every sitting adds its servings to its clock hour in
  `SettlementEcon.meals` (a saved two-week ring, `meal`), sent with the history as
  `MarketMealsPayload`; the Market page's Meals toggle draws them as `Chart.Marker`s (a faint line
  through every pane, more solid with more servings, a tooltip row; hidden when closer than 3 px).
- **Births** (`BirthModule`, pure; `Births` in the game): at each day close after payday, cover = servings ÷
  servings eaten a day. A streak counts closes with cover ≥ 3 d; from 2, floor(n/2) of the villagers not
  expecting (picked at random) project cover + foresight × trend × gestation (a falling trend × (1 − optimism))
  and, if that's ≥ 3 d, roll 25% × loyalty band factor (1.25 / 1 / 0.5 / 0). A hit is due in 3 days regardless.
  Newborns rest 5 d before they can check, parents 3 d after a birth (`restUntil`). Traits are 0..1; old villagers derive them from their UUID. Traces `BirthCheck` and `Born` carry every draw,
  so they replay. Not in the forecast yet. Config `[births]`.
- **Walking** (`TravelModule`, pure; `Walking` in the game; not the teleport `Travel`): path lengths
  (stand-in, kept a day; arriving is standing anywhere in the 3 × 3 × 3 around the target block)
  home↔Hall↔work and farm→nearest stockpile; a day's walks × a multiplier
  drawn around the learnt real/planned ratio (`SettlementEcon.walking`). Inside work hours it cuts
  the shift (`Walking.workShare`: unseen farmers' and workshop workers' time, desk research); outside it counts as work
  (`VillagerRecord.walked`, fed into hunger and fatigue). Farmers in the world carry harvests
  (`ConcordVillager.carried`, `farms.carry`) to the stockpile; `EatGoal` walks them to the Hall
  at each sitting. Traces `TravelDay`. Not in the forecast yet. Clicking a walking figure (People →
  Work's "h a day", a carried link's length on the Logistics page) closes the menu and draws the
  paths in the world for 30 s, or until one of the mod's screens opens (`WalkRequestPayload` →
  `Walking.trace` plans them again → `WalkTracePayload`, `WorldOverlay.drawTrace`).
- **Beds** (`Homes`): reach is judged from the Town Hall alone (the owner's rule), every housing pass
  (`Homes.checkFromHall`): one path from the Hall to each building with beds (floor beside up to 6 of
  them); a building it can't get to has every bed marked out of reach (`Access.cutOff`) and everyone
  in it is unhoused. Inside one it can, each bed is checked by itself (at once if it was out of reach,
  else when stale). A body's own reach isn't asked for housing: going to bed it paths from where it
  stands, and since a body that can't get to the Hall is stranded, a failed path to a bed the Hall
  can reach is a fault (logged as a warning, retried in 10 s). A bed is its villager's own
  (`VillagerRecord.bed`, saved): kept while it's still a usable bed the Hall can reach, whatever beds
  are added or broken around it; a House's capacity is filled by owned beds first. Only villagers
  without one are given a bed (longest-serving first, proper before makeshift, nobody's beds before
  one whose owner can't use it just now). A villager left with none keeps the claim until someone
  else has that bed, so a room that's open for a moment gives everyone their own bed back. Placing or
  breaking a bed on a settlement's ground re-runs housing on the next tick (`Homes.touched`, from
  `SettlementIntegrity`'s block events). A bed marked occupied with nobody asleep in it is unmarked by
  its owner's sleep goal, and a body removed for good gets up first (`ConcordVillager.remove`).
- **Finding a villager:** right-clicking a row in People closes the menu and makes their body glow
  through walls for 30 s, or until one of the mod's screens opens again (`LocatePayload` → `Villagers.locate`,
  the vanilla glowing effect; `ClientState.locate`/`clearLocated`; nothing for one without a body).
- **Names:** villagers are renamed in People → Summary; Farms, Workshops, Mines, Houses and Stockpiles in their own
  screens (click the title). Structure names live in `ConcordData` by dimension and controller
  position, go when the controller is removed, and replace the "Farm x z" labels everywhere.
- **Jobs:** `JobAllocation` works out who works where afresh every pass (the owner's model: no
  stickiness of its own). A priority level at a time, highest first: each workplace takes its
  specialists (free villagers whose own best skill is its work, most experienced first), then
  what's still open at that level takes whoever's left (no other trade before another trade's
  specialist, then experience; farms, then workshops, then desks, then mines by kind). It settles because
  working a job builds skill in it; between equals the one already there keeps it, then the
  jobless, then the longest-serving. A better worker does take a job from its holder. Pinned
  villagers never move.
- **Farms:** range boundary of 32 blocks; plots are tilled farmland. Load per plot: wheat and
  beetroot 1, carrots and potatoes 2. A novice carries 32 (more with skill). Staffing comes from the
  mix's load, so it's stable across harvests. Patches go best-fit (best farmer to the fields growing
  most of the mix's main crop). Tending makes a patch grow 1.5× while its farmer is there by day.
  Which plots can be walked to (`Farms.findUnreachable`) is looked for 16 unreached plots at a time in
  one search, and trusted for 5 minutes (`FRESH_TICKS` 6000); a block placed or broken by a player
  within a farm's range plus 8 (crops aside: `Farms.touched`, from `SettlementIntegrity`), a new
  marking and opening the Farm screen drop it sooner. Other changes (explosions, water, pistons, a hoe
  tilling new farmland) wait for the 5 minutes. `Labour.plan` looks a farm's workers up at most once
  a second (every farming body asks for its patch every 20 ticks).
- **Research:** colony-wide, a base rate plus Study Desks × skill. Points split by share; samples
  are optional per tech. Workbench → Agriculture → Granary, Logistics, Baking; Workbench → Mining.
  The Research page is a web (the owner's call): the kit's `Graph` laid out by `Techs.web` (a tree
  growing right, a branch end to a row), solid for researched, a dashed line to a locked tech, and a
  `Split` panel for the picked tech (bar, share stepper, samples, what it unlocks). Techs more than
  one step past what's open are in signs, node and panel alike (the owner's call; `Graph.Node.hidden`). Once Mining is
  researched it has `Tabs`: Web and Minerals (a `Table` of every mineral: name and families in signs
  until read, a bar while being read). A tech's `unlocks` can be any item the Workbench makes, not
  only blocks (the pick). Mock-up approved in chat. `/concord research add <tech>` grants one.
- **Commands for testing** (operators): `/concord market clear [item]` (the Market page's history,
  `History.clear`; the live economy is untouched), `/concord villager <name> birth` (their child is
  due now: `setDue`), `villager <name> fatigue`, `villagers add <count>` (records at once, for trying things at size), `villagers reset`, `time set`, `research mineral read|forget <mineral|all>`
  (a mineral read in full at once, or never come across), `deposit here|dig|survey|reset`. See the README's list.

## Gotchas learnt the hard way

- `ResearchState.done()` copies the set: to ask about one tech use `isDone` (it once cost 4% of the
  tick through `Shifts.week`, asked for every villager every time).

- `StreamCodec.composite` takes at most 6 fields: nest records.
- Running goals are only re-checked every other tick (parity by entity id), so never gate a goal
  check on `tickCount % N`. Use a "ticks since last check" counter.
- Non-full blocks are pathfindable by default: furniture-like blocks need
  `isPathfindable(...) = false`.
- Screens refresh every second via `RefreshPayload`. Decide whether to rebuild widgets from the
  *new* data, not from state that only updates when drawn.
- Lambdas need effectively final locals (a Gradle build once failed on this; the compile check catches it).
- Vanilla `PathNavigation`: `createPath` hands back the current path when the target equals its stored
  `targetPos`, and `recomputePath()` re-plans to that stored target whenever a block changes near the
  path (crops growing). So a reach check through a villager's own navigation clobbers what it's
  following. Follow with the villager's navigation (`Access.path`); check reach with the per-level
  stand-in planner (`Access.check`, `Access.refresh`). Never mix the two.
- Asked for a path to a solid block, `GroundPathNavigation.createPath(BlockPos, int)` aims at the first
  free space above it, and `PathFinder` counts arrival as within `accuracy` blocks (Manhattan) of that:
  on top of the block. So never path to a controller: path to stand spots with accuracy 0
  (`createPath(Set<BlockPos>, 0)` takes several and stops at the first reached). `Walking.length`
  measured to controllers until this was found, so every walk ending at a Town Hall or Stockpile
  indoors came back unmeasured and cost nothing.
- Lines meant to show through everything can't be drawn inside the level pass. Under Fabulous graphics
  vanilla's line output (`ITEM_ENTITY_TARGET`) is its own layer, whose depth is copied from the terrain
  before entities and block entities are drawn, and the layers are put together by depth at the end: so
  a line over a bed, chest or mob sorts behind it even with the depth test off. Draw them at
  `AFTER_LEVEL` onto `MAIN_TARGET` (`WorldOverlay`: no pose stack there, and the camera's turn has to
  go into yours with `mulPose(event.getModelViewMatrix())`).
- The node budget is follow range × 16 × `maxVisitedNodesMultiplier`, which vanilla never resets
  (villagers set 2.5×). Long walks failing as partial paths usually means the budget.
- Villagers don't push or get pushed by players and villagers (`ConcordVillager.push`/`doPush`):
  doorway shoving used to break paths.
- A mob given a sleeping pos that isn't a bed is woken by vanilla every tick (`LivingEntity.checkBedExists`):
  lying down rough is `setPose(Pose.SLEEPING)` alone. And a body removed while asleep leaves its bed marked
  occupied: call `stopSleeping()` before `discard()`.
- Every hard-coded list of kinds will be missed somewhere: the timetable "kind:" action once still had
  its own job/farm/study list after Professions existed. Grep for string literals when making a thing generic.
- Openings round up on purpose: shift blocks cut by the meal hour can staff 8 where 7 worker-days
  are needed. The Jobs page shows worker-days ("7.9 / 7") rather than heads for that reason.

## Discussed but not built (don't start without being asked)

- Ore part 2: mining is being built (see Mining above). Still only discussed: hand mining depleting
  deposits, host rock drops, mineral names on vanilla ore blocks, the later survey tools, research visibility.
- Where the Timekeeping tech sits in the research web (it exists, granted by command for now).
- Freezing or versioning the deposit layout so updates don't change existing worlds (declined for now).
- Zoning: marking internal job zones (where to eat, etc.).
- Processing: fuel is stocked by hand until a kiln exists; meals may later move from the Town
  Hall to canteens or homes. Numbers from the chains page: 1 wheat to 1 flour, 3 flour to 1 bread, 200
  ticks of burn a loaf (1 charcoal for 8 loaves).
- Field crates: temporary stockpiles in a farm (a block entity holding 64 of one resource) aggregated
  into stockpiles at the end of the workday; maybe a research unlock.
- A settlement walk graph (cached Hall/home/work/stockpile distances) for when hauling and logistics grow.
- Pathing hardening: hysteresis on reach, flip counters (beds are sticky now: see Beds above).
- Optimism as −1..1 instead of 0..1.
- Commute numbers in the Farm screen (they're in People → Work for now); desk renaming (no screen yet).
- Structure integrity as publish/subscribe (the owner's design, 2026-12-02, paused to pick up later):
  one publisher sees every block change in loaded dimensions (`BlockEvent.NeighborNotifyEvent` plus
  the player events, or a mixin on `ServerLevel.onBlockStateChange`, which gets old and new state for
  practically every change); an index from chunk section to the structures covering it; each
  structure has a validation, subscribes to its footprint (a room's cells and lining, re-subscribed
  after each check) and filters changes that can't matter (open vs solid, doors, farmland,
  containers); a change marks it dirty, and it's revalidated when something next asks (its screen, job
  allocation) plus a small background drain a tick, so no caller takes the spike. Structures publish
  "changed" for those depending on them (machines on a workshop's room, housing on Houses). Chunk
  loads mark what they overlap dirty. Validation could run off-thread on a copy of the footprint's
  blocks, with a version a structure so a stale result is dropped (pathfinding doesn't fit that).
  Open question: path reach (the Hall to beds) has no footprint; the whole claim, or timers. Rooms
  first, then farms' plot sets.
- Performance, found while profiling and not done yet: spreading the farm reach check over ticks (the
  one spike left); staggering the 100-tick pass by settlement (every settlement runs on the same tick);
  a per-settlement villager index for `villagersOf`; clearing the static caches on server stop
  (`Travel.LAST_TRIP` checks `now - last` unguarded, so a younger world keeps teleport on cooldown;
  `Walking.LENGTHS` likewise trusts stale paths after loading an older save); `Stranded.tick` path
  checks every body on one tick.
- Declined: openings rounding to nearest; walking credit with the daylight cycle off.
