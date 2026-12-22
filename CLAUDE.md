# Concord: notes for Claude

NeoForge 1.21.1 mod (NeoForge 21.1.268, Java 21): settlements, villagers, trade, a research web,
and realistic power, heat and water. `docs/concord.html` is the design source of truth; `docs/guide.md`
describes what's actually built (parts are behind); `README.md` is a short intro: keep it bite-size. Owner: Mindaugas ("mindy", he/him).

This file is what every chat needs. Each system's own notes are in `docs/notes/`: **read the note
for a system before working on it**, and keep it up to date as you change that system.

## Ground rules (from the owner)

- **GUIs: describe or mock up the layout first** and get a yes before building or changing one.
- **Build GUIs from the kit in `client/ui`**, and only design a new component when something is
  sufficiently different (then add it to the kit and to this list):
  - screens: `ShellScreen` (sidebar + pages), `KitScreen` (a plain screen), `Page`, `Sidebar`, `Popup`
  - `client/WorkedScreen` for **every controller's screen**: the title and rename, a line for what's wrong, tabs,
    scrolling, Done, the fluid tray; Workers and Distribution are its own tabs, and Fuel (`fuel`) wherever a fire's fed. A controller gives only its own
    tabs, each a list of parts (`table`, `line`, `chart`, `drawn`; one that `fills` takes the window)
  - `Table` for anything in rows (columns of text or `Cell`s: text, stepper, dropdown, toggle, tick, link,
    expander, item (icon and name; `named`: the icon as small as the text, `before`: that icon before any cell, `after`: a number and an icon after it), bars, rich, progress; `form()` for a list of labelled controls)
  - `Tabs` (the open tab is kept per key for the session), `Tree` and `Folds` (foldable groups; lists
    that can grow without limit start folded), `Split` (draggable divider, can start at a share)
  - `TitleEdit` (a name that becomes a text box when clicked; `open` puts the box over any rect, for
    a typed number in a table cell)
  - `Chart` (time chart: stacked panes by unit, wheel zoom, drag pan, hover tooltip)
  - `Graph` (boxes on a grid joined by routed lines: drag to pan, click to select; `tags`: a word under a box, with a tooltip;
    `choices`: a selector over it for what its lines show, one thing at a time, kept for the session; `picksLines`: lines can be clicked too; icons on boxes and lines)
  - `Icon` (an item's icon the height of a line of text): before the name of anything that has one, from
    `ClientState.goodIcon` (none for a mineral not read yet) or `blockIcon`
  - `FluidTray` (a slim panel hung beside a screen's own, as tall as it, so the screen stays centred:
    a gauge a fluid, its amount (litres, or its own unit), an optional threshold mark, a tooltip)
  - `Picker` (a `Popup` for a long list: a search box over rows of icon, name and grey detail, ten rows shown,
    wheel and arrow keys, a line on hover; a list of eight or more options wants it, and a shorter one of items
    without the box (`plain()`); `ticks` where several may be picked, `filters` for chips under the box; a short one of plain words a `Popup`)
  - `FlatButton` for every button in the mod, never vanilla's `Button.builder`
  - text that might not fit goes through `UiContext.text` / `textRight`: cut with an ellipsis, whole on hover
- **Nothing is said in chat when a block is placed** (the owner's rule): no "added to", no how-to. Only why it won't
  work there, in a few words over the hotbar (`displayClientMessage(..., true)`); how to build it is the journal's and JEI's.
- **Keep GUIs lean.** No obvious or explanatory filler. Tooltips for breakdowns are welcome.
- **Job-specific information lives in its controller's screen**, not in the admin menu. A
  villager's own share (their fields and load in People → Work) is fine.
- Don't turn discussion-only topics into code or docs unless asked.
- Say when a change needs a fresh world (`-PfreshWorld`) or a new marking tool.
- **Nothing connects by itself.** Pipes, flues and channels join only on the sides opened (on
  placing, toward what they were set against; the rest with the wrench). Anything new that's
  configured in the world goes through the wrench (`block/Wrenchable`), not sneak-with-an-empty-hand.
- Terminology: a **plot** is one farmland block; a **field** is a connected group of plots.
- British spelling. Units written properly.
- Batch small fixes; update guide.md/concord.html at milestones or when asked, not every commit.
- Don't add "not run/tested yet" caveats to replies: it's obvious that he runs it.
- The owner prefers things realistic but not harsh: when a realistic rule would punish, soften the
  numbers, not the rule.

## Workflow

- **Working locally** (Claude Code on the owner's PC, Windows): edit files in place;
  `.\gradlew.bat compileJava compileTestJava --offline -q` then `.\gradlew.bat test --offline -q`
  (exit 0 is clean). Vanilla sources: `build/moddev/artifacts/neoforge-21.1.268-sources.jar`.
- **Working remotely** (a chat that only reaches the PC through the device tools): the repo is
  `D:\Projects\mc-civilisation`; the device shell path depends on which folder is connected (check
  `get_device_info`). The device shell has `java` but no `javac`, and the Gradle cache folder was
  denied: don't ask again. The owner builds and runs (`runClient`) himself.
  - Small edits: python read-modify-write on the device, in place.
  - Larger work: a cloud copy (`git archive` to a tar, stage it), then sync back: check the device's
    `git hash-object` against the cloud base for each changed file, tar the changed files into
    `/mnt/user-data/outputs`, `device_commit_files` the tar to the repo root, `tar xf --overwrite`,
    `mv` the tar to `.git/stale-*.tar`. An out-of-date cloud copy once silently dropped a lang key.
  - `device_commit_files` won't overwrite a file that wasn't staged in this chat, and can't write
    into `.git`. Files more than 7 folders deep can't be staged singly (a tar is fine).
- **Before creating a file, check the name isn't taken** (a Write once replaced the teleport `Travel.java`).
- **Compile check (cloud):** `tools/check/check.sh <neoforge jar>` (stage the jar from
  `build/moddev/artifacts` once). About 37 expected errors from stub gaps (JEI's, and those naming
  FML, GLFW or the mod container in `Concord`, `ConcordClient`, `KitScreen`, `ShellScreen`); anything
  else is printed and real, and "0 outside the expected library gaps" means clean. Stubs live in
  `tools/check/stubs`. The check can't tell whether a mixin applies at launch.
- **Tests:** pure classes in `sim/`, `world/`, `room/` have JUnit-style tests under `src/test`:
  `tools/check/test.sh` (a tiny JUnit stand-in; it runs from the repo root).
- **Game tests** (`gametest/`, dev.md): `.\gradlew.bat runGameTestServer --offline -q` (with `-Ptests=herder,walk` only those) runs the ones
  that need a real world (blocks, networks, the tick), headless. A bug found by playing that a
  ten-block build would have shown gets one.
- **Test what the game does, not a shortcut of it.** A test that sets a value the game works out in
  a loop misses the loop (pumps passed their tests and never primed in the game).
- **Commits** (only when the owner asks; check `git status` first):
  `git -c user.name="Mindaugas Taujanskas" -c user.email="mindaugas@users.noreply.local" commit`,
  with the session's attribution lines at the end of the message. Git can't delete its lock files
  from the device shell: afterwards, `mv` any `.git/HEAD.lock`, `.git/index.lock`,
  `.git/objects/maintenance.lock` to `.git/stale-*`.

## Notes by system (`docs/notes/`)

| Note | Covers |
| --- | --- |
| `villagers.md` | bodies and no bodies, professions, job allocation, timetables, fatigue, sleep, beds, names |
| `economy.md` | hunger, value, pay, births, walking; the pure modules and golden traces; forecasts, sweeps, the chains page; coin, the market, purses and shopping |
| `farming.md` | farms, soil water and irrigation, channels, humidity, flat worlds, seasons (Serene Seasons, if present) |
| `forestry.md` | the forester's lodge, stands, felling, coppice stools, the forester |
| `livestock.md` | the pen (what its fence encloses), its herd; the herder and what animals give, to come |
| `logistics.md` | links, per-good rules, hauling, the Logistics page |
| `workshops.md` | structure kinds, machines, recipes, the workshop, grouped imports, work skills |
| `mining.md` | deposits, the mine, the prospector's pick, deciphering, minerals |
| `rooms.md` | rooms and shared rooms, accessories, the Library, claims |
| `research.md` | the tech web and what each tech unlocks |
| `smelting.md` | the shaft furnace and its tuyere, the smelt and its yield, the smelter, malachite's dressing |
| `tools.md` | villagers' work tools: what a tool does to a work, how a workplace draws and wears them |
| `charcoal.md` | the charcoal clamp and kiln, the beehive coke oven, the by-product oven, the tar still, the collier and stillman, the burn and its yield |
| `kinetics.md` | shafts and gears, couplings, the water wheel, wind and windmills, the tachometer |
| `heat.md` | the fluid and thermal solvers, fuels, fireboxes, flues, the blower, instruments |
| `liquids.md` | pipes, tanks, intakes, the pump, wells and aquifers, the liquid view |
| `steam.md` | boilers: the shape, the drum, safety valve and fusible plug, bursting; engines to come |
| `claim-map.md` | the claim map and its survey views |
| `textures.md` | the texture scripts and what's still a placeholder |
| `dev.md` | profiling with spark, operator commands for testing |
| `visuals.md` | the optional Concord Visuals addon (`src/visuals`, its own jar): chimney plumes |

## Rules that cut across systems

- **Bodies and no bodies work the same.** A villager without a body does exactly what one in the
  world does, through the same plan.
- **A job is a list of duties** (`WorkPlan.duties`, villagers.md): where each is done, what's done there, its name.
  Hauling, stores, timed work, waiting and reach are `WorkPlan`'s, written once: a job's file has none of them.
- **One list of jobs.** `sim/Professions` and `Jobs.professionAt`; never add a second.
- **Ask the structure kind**, not block classes (`structure/StructureKinds`). What the settlement asks of a
  kind (what it hauls, its crew, its Buildings row, how it's marked) is its line in `settlement/KindRules`
  (logistics.md): never a chain of "is it a kiln, is it a farm" in a caller. A settlement's
  structures of a kind are `settlement/Structures.of`; its stockpiles `Stockpile.places` / `of`.
- **Everything is path-based.** Only complete paths to stand spots count.
- **Pure logic goes in `sim/`** with tests; the game side adapts it.
- **A worked structure holds** what its workers hold, what its machines hold, and what's in its own stores
  (`settlement/Stores`, logistics.md: containers marked with the marking tool; `WorkPlan` stores and carts, no job's own code).
- **A structure's settings are one record**: everything kept per controller (marks, name, priority
  and cap, mix, links, draws, rules, sent, allowed imports, mine target) is a field of
  `ConcordData.Kept`, so `forgetStructure` (a controller broken, a settlement disbanded) is one
  removal. A new setting is a field there plus its save list; the save layout is a list per setting.
- **The server tick is `TickSchedule`** (`dev.concord`): named steps run in a written order (Town
  Hall rooms, calendar, research, settlements, heat, liquids, power), and every cadence is named
  there with its offset spread over the pass. A system that ticks adds a step and a cadence there,
  never its own `LevelTickEvent` listener or `% N`.
- **A structure with a shape has an example** in `structure/Examples`: JEI's Structures pages show
  it, and `gametest/ExampleTests` asks the game's own rules whether it stands (dev.md).
- **Whoever takes something in checks it has room** (the owner's rule): a villager's hands never hold more
  than a load (`Carrier.limit`), kept by `Carrier.carry` (it hands back what didn't fit; `collect` leaves that
  lying at the place), never by the caller. A job asks `fits` or `room` first and hauls if it can't collect.
  A tree with more logs than a load is left standing.
- **Never scan stockpiles on a hot path**: read stock through `Economy.stock`'s cache.
- **Screens refresh every second** (`RefreshPayload`); market history and reading charts are
  fetched on demand, never pushed in a snapshot.
- **Small things already written once, to use and not write again**: `sim/Since` (when something
  was last told or looked at: `within`, `due`; hand-written ones got "never yet" wrong three times),
  `sim/Mean` (a readout's mean over a second's ticks, by weight too), `sim/Timed` (what was found
  looking at a place, by dimension and position, looked at again when stale or when a block near it
  changes; all cleared when the server stops), `liquid/ParcelTags` (a parcel or a list of numbers
  in a block entity's tag).
- **Golden traces only guard the paths play went through** (economy.md, before moving economy logic).

## Code map (`src/main/java/dev/concord/`)

| Package | What's there |
| --- | --- |
| `settlement` | Server logic: settlements, farms, jobs, economy, logistics, workshops, mines, research, homes, soils, naming |
| `sim` | Pure, unit-tested logic: `econ`, `forecast`, `chains`, `logistics`, `process`, `mining`, `kinetics`, `wind`, `flows`, `soil`, and the top-level rules (`Professions`, `JobAllocation`, `Techs`, `Loyalty`, `Hunger`, `Market`, `Works`) |
| `structure` | Structure kinds and the one view of a machine |
| `power` | Kinetics in the world: networks, parts, wheel, windmill, readouts |
| `heat` | Heat bodies and rooms, flues, readings |
| `liquid` | Liquid networks, wells, fluids |
| `steam` | Boilers: the front and its shell, valves, the per-level registry, the screen's data |
| `world`, `room` | Ore deposit field; room and enclosure checks (pure) |
| `entity` | `ConcordVillager` and its goals (each walks a plan from `settlement`) |
| `data` | `ConcordData` (saved: colonies, settlements, villagers, marks, links, rules, aquifers and more), `VillagerRecord`, `EconomyData` |
| `block`, `item`, `menu` | Blocks and block entities, tools, slot containers |
| `mixin` | `FarmBlockMixin` (farmland on a farm is Soils' to wet), `AnimalGateMixin` (an animal never plans a walk through a fence gate) |
| `network` | Payloads; `ConcordNetwork` registers them. `AdminSnapshotPayload` feeds the admin menu |
| `client` | Screens, world overlays (`StressView`, `FlueView`, `HeatView`, `WorldOverlay`), survey views, `ClientState` |
| `client/ui` | The UI kit |
| `client/admin` | Admin pages: Overview, Research, and per settlement Summary, People, Jobs, Economy (Wages, Prices), Buildings, Logistics, Policies |
| `debug` | Debug tool: controller inspect, mob path tracking |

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
  stand-in planner (`Access.check`, `Access.refresh`). Never mix the two. The re-plan follows any
  change to a block's collision near the path (`ServerLevel.sendBlockUpdated`): a wooden door opened
  re-planned every villager walking near it, 77% of the slow ticks with 64 bodies, so the villager's
  navigation ignores wooden doors (it plans through them shut or open).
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
- A search for a spot that can't be reached spends the whole node budget. So never plan a search a
  spot (`Access.path` is one `createPath(Set, 0)`), and never plan every tick while a path has run
  out short: the goals plan again a second on (`WorkGoal.REPLAN`). Each of a forester's thirty spots
  round a tree boxed in by leaves planned in turn, every tick, once made the tick 62 ms.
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

- Asking the world generator for a chunk's ground (`getBaseHeight`) is instant in a flat world and
  about a millisecond in real terrain: never thousands on the server's thread (the water survey froze
  the game that way). Work them out on another thread, from the generator alone, and test in a real
  world as well as a flat one.
- A block's `onPlace` and `onRemove` also run when only one of its state's properties changes: guard
  with `old.is(this)` before treating it as placed or removed (a channel's water flag would
  otherwise rebuild its network every second).
- Vanilla's ordinary wet farmland is moisture 7, so nothing can give 7 a look of its own.

## Discussed but not built (don't start without being asked)

Things only discussed for one system are at the end of that system's note.

- More for the Workbench screen (it has search and groups by system): ingredients as item icons,
  a line on what a thing is for, a quantity stepper.
- Zoning: marking internal job zones (where to eat, etc.).
- Meals moving from the Town Hall to canteens or homes; fuel is stocked by hand until a kiln exists.
- A settlement walk graph (cached Hall/home/work/stockpile distances) for when hauling grows.
- Pathing hardening: hysteresis on reach, flip counters.
- Optimism as −1..1 instead of 0..1.
- Commute numbers in the Farm screen (they're in People → Work for now); desk renaming.
- Structure integrity as publish/subscribe (the owner's design, paused): one publisher sees every
  block change; an index from chunk section to the structures covering it; each structure subscribes
  to its footprint and filters changes that can't matter; a change marks it dirty, and it's
  revalidated when something next asks plus a small background drain a tick. Structures publish
  "changed" for those depending on them. Open: path reach has no footprint. Rooms first, then farms.
- Declined: openings rounding to nearest; walking credit with the daylight cycle off.
