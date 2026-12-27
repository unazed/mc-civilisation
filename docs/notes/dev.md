# Profiling and test commands

## Profiling (spark)

`run/mods/spark-1.10.124-neoforge.jar`; `/spark` is the integrated server, `/sparkc` the client.

1. Copy the world folder in `run/saves` first and restore it before every run (sprinted days bring
   births, deaths and fuller stockpiles, so runs from different states don't compare).
2. Stand still at the settlement.
3. `/spark profiler start`, `/tick sprint 3d`, `/spark profiler stop --save-to-file --comment <name>`
   (files in `run/config/spark`).
4. A second run with `--only-ticks-over 50` and `1d` for the spikes.

The sprint's "ms per tick" line in the log is the headline number. Read the files with
`tools/profile/profile_report.py` (share, top, drill). On Windows spark falls back to its Java
sampler (4 ms), so small entries are fuzzy. Scale with `/concord villagers add <count>`.

Last measured (2026-12-02, one settlement, one farm, 71 villagers, 16 bodies): 1.07 ms a tick in a
sprint, the mod 0.21 of it, 6 ticks over 50 ms a day (about 110 ms each, the farm reach check).
On top after that, about 3% each: the Hall's bed reach (`Homes.checkFromHall`),
`ConcordData.villagersOf` (scanned and sorted every villager, 56 callers), `Economy.tick`.

2026-12-06: sprints were 76 ms a tick, walk planning 95% of it: `Access.path` planned a search a
stand spot (a forester's ring round a tree is about thirty, a clamp's 48), and `WorkGoal` planned
again every tick while a path had run out short or ended on a spot past its reach. Now one search
for all the spots (plus the stand-in's when it fails), a spot reached counts as there, and the work,
eat and study goals plan again a second on. 4.9 ms a tick after the first half of that; the rest
not measured yet. The reviews' leftovers (2026-12-06), after a spark run of the works test (the
mod 20% of the tick, 0.34 ms; the rest vanilla's): a sower's and a forester's "anything to plant?"
ask the settlement's cached stock (`Economy.stock`) before opening a stockpile; a farm's or lodge's
reach check, once stale or touched, is done again a couple of searches a tick while the old answer
stands (`Reaches`; only the first, and one after `forget`, is whole); an unchanged tank isn't marked
to be saved; steam traps are counted by main once a tick. Left as they are, under the profile's
noise: a grate's getters summing the grate, liquid ports looking their block entities up. On top
now: the stranded check's reach (`Access.reached`, 5% of the tick) and `Shifts.week` (1%). Day 1 of
a load test still has a few ticks of 40 ms (the first network builds and allocation); day 2 none
over 50.

Done since (not measured yet): `villagersOf` reads a per-settlement index (`bySettlement`: the
sorted, unmodifiable roll, dropped when one of its villagers comes, goes, moves or has their
arrival set, made again on the next ask); and the admin snapshot builds only what the open page
needs (economy.md). Found and not done: spreading the farm reach check over ticks; staggering the
100-tick pass by settlement (`TickSchedule`, done). Static caches that belong to
one world are cleared on server stop: each system clears its own in its `register`, the rest in
`Concord`'s one listener (`Walking`, `Travel`). A time-stamped cache checks `now >= at` too, so a
second world with an earlier clock doesn't read the first one's entries as fresh.

## The tick (`TickSchedule`)

Every system's level tick is one listener, `TickSchedule`: named steps in a written order (rooms
touched, Town Halls, calendar, research, settlements, heat, liquids, power; the order the `register`
lines used to give them), and every cadence named with an offset. Offsets over the 100-tick pass:
settlements 0, Town Hall rooms 25, research 50 (both were on 0 with the pass); over a second:
liquids' half-second 3 and 13, power's check and stress view 4 and 14, heat 7, liquids' second 18
(liquids and power were on 0). Block entities' own once-a-second jobs (blower 3, pump 7, wheel and
windmill 0) still run in their own tick. Goals stay out of it: a running goal is checked every
other tick by entity id, so never gate one on the game time. Each settlement passes at its own
offset over the 100 ticks (`TickSchedule.passOf`, from its id): with all on one tick, ten of a
hundred made about 80 ticks a day over 50 ms (the load tests). Not done: splitting one big
settlement's pass over several ticks.

## Game tests (`gametest/`)

Tests that run in a real server world: the blocks, the networks and the tick, which the pure tests
under `src/test` can't reach. `.\gradlew.bat runGameTestServer --offline -q` starts a server with
no window, runs every test (ticks sprinted, a few seconds) and stops: exit 0 is clean, and the log
ends "All N required tests passed". In the game, `/test runall`. **Some of them:** `-Ptests=herder,walk`
keeps the tests with one of those words in their method's name (not the class's) (`gametest/Only`: neither
vanilla nor NeoForge has a switch for it); the pure tests take Gradle's own `--tests "*HusbandryTest"`.

**The tests' world** (`.\gradlew.bat runTestClient --offline -q`): a client in a flat world of its own
("concord-tests", made new each launch; `-PkeepTests` keeps it), apart from the owner's world on
`runClient`. There `/test run <name>` (the test method's name in lower case, no `concord:` in front: `akilnoflogsburnsthroughitsfluetocharcoal`; tab lists them) sets a test's build down by the player and runs it, and it
stays standing to walk round (on joining, a player with no colony is given a hall six blocks off, a settlement founded in it and every tech, so a build nearby is in a claim and its screens open: `DevTweaks.testGround`); `/test clearall` wipes them; `/tick sprint` hurries a long burn. When a
feature's finished, name its test for the owner to run there.

- A test is a static method in a `@GameTestHolder(Concord.MODID)` class, with
  `@GameTest(template = Build.ROOM)`. Every test is built in an empty room
  (`data/concord/structure/empty.nbt`, 7 × 9 × 7, or the work tests' `yard.nbt`, 17 × 5 × 17, both
  written by `tools/gametest/empty.py`) and sets its own blocks in code through `gametest/Build` or
  `gametest/Yard`, so what it tests is all in the test. The ground's top is y -1 (stone; bedrock at
  y -4), feet at y 0. Random ticks are off: set crops ripe by hand.
- Places are counted from the room's corner. Wait with `helper.runAfterDelay`, check with
  `Build.between`, end with `helper.succeed()`. Tanks write what they hold back once a second, so
  read one at least 40 ticks after it should have changed.
- They're in the main source set (the game has to load them) but only registered when game tests
  are switched on, which the dev runs do and a released mod doesn't.
- So far: `LiquidTests` (a capped pipe holds, an open end spills, a high tank fills a low one, a
  pipe laid between two networks joins them, a network shut in two by the wrench stops flowing) and
  `HeatTests` (a firebox on planks bare, under 5 m of chimney, and with the chimney capped, each
  watched for 45 game minutes and held to a band round heat.md's numbers). The heat ones log what
  they measured (`heat test ...` in the run's log): after a retune, read the new numbers off a
  run and move the bands and heat.md together.
  `ColonyTests` is a smoke test: a Town Hall in a plank house founded through a mock player,
  32 villagers, five days with nothing else built. It checks nothing throws and the settlement is
  still there, that the admin snapshot's brief is the same whichever page it's built for, and logs each day's head count and ms a tick (`colony test ...`; 0.29 ms a tick on
  2026-12-04).
- Work tests (`FarmTests`, `MineTests`, `WorkshopTests`): the safety net for merging the three
  work plans. Each builds a small settlement in the yard (`yard.nbt`, 17 × 5 × 17; `gametest/Yard`:
  a Town Hall house founded through a mock player, a stockpile house with three barrels, controllers
  placed through their own `setPlacedBy`, one villager given the job by `Jobs.act` "assign" and the
  workplace capped at one, the clock at 09:00), runs the real tick and checks what came of it. Every
  case runs twice, with a body and without one (the body cap set to 0 for that test), the same
  setup and checks, so the two must agree. Steps (`Yard.Step`): "until" a check passes within so
  many ticks, or "hold" one at every look; each logs how long it took (`work test ...`).
  - Farm: nine ripe plots harvested, hauled (9 wheat) and sown again from the seed stocked; bare
    plots and no seed, nothing sown for 600 ticks, then nine seeds stocked and all sown; a field
    walled off three high, nothing picked; one ripe crop mid-field picked and stocked.
  - Mine: digs (the body out of sight, the chunk surveyed), comes up off shift (clock to 19:00) and
    stocks it; a shaft blocked mid-shift, nothing more dug, the miner let go, and what was dug
    carried in jobless; a mine walled off, nothing dug ("unreachable"). "Nothing left" can't happen (traces never run out).
  - Workshop: eight wheat fetched, milled at a quern and eight flour stocked; no wheat, waits,
    then four wheat stocked and four flour back; the door walled off, nothing milled and no wheat lost.
  - Three once documented bodies and none differing, fixed in the merge into `WorkPlan`
    (villagers.md): an unseen miner dug a walled-off mine (Unseen started them by their workplace,
    reachable or not); a jobless unseen villager kept their load for good; an unseen farmer
    couldn't measure a walk to a plot inside a field (walks were measured to cells standable round
    the block, and a plot ringed by farmland has none: they're now measured to its stand spots).
  - Each work test is a batch of its own: claims of tests side by side would overlap, and the body
    cap is global. The mock player goes before the tick runs (its connection takes no mod payloads:
    a survey's lore would crash the server).
- `SourceTests`: the creative test gear (liquids.md, heat.md): a liquid source fills a tank and a
  sink drains one at their set 5 kg/s, a gas source pushes its 10 g/s up a chimney, the heat
  source's thermostat holds 200 °C.
- `DataTests`: a save in the layout from before each structure's settings were kept together (a
  list per setting) loads, writes back the same lists, and `forgetStructure` clears every setting.
  Built off the world, on an empty `ConcordData`. A new per-structure setting goes in it.
- The whole run is about a minute and a half (34 tests).
- The long two (`StillTests.longOnes`: coal to pitch, and a barrel of tar through a still; they measure
  the journal's tar figures) only run with `-PstressTest` too (`-PstressOnly=tar` for them alone, `pitch` for coal to pitch without the barrel). In
  the tests' world they're always there to run by name.
- The economy's baselines (`BaselineTests`), only with `-Pbaseline` (with `-Ptests=baselinetests` for them alone, about
  7 minutes): eight people on coin wages with free meals off, left on a healthy farm for 16 days and on one too small that's
  made bigger for 24, with random ticks on and no births or old age. A line a day in the log ("baseline ..."), limits
  checked over the last 8. `-PbaselineDays` runs them longer, `-PbaselineSizes=28,48` a run for each of those many plots
  (neither checks anything).
  Known touchy (2026-12-26): crops grow by chance, and with both running one in a few fails on food against wages, on code
  that passes the next time. After a red, run it again beside the commit before it, set up the same way, before blaming a change.
- Load tests (`StressTests`), only with `-PstressTest` (`-PstressDays`, 3; `-PstressBudget`, 10 ms):
  a thousand villagers as one settlement, and as ten of a hundred (founded as the game does: a
  capital, then each with settlers from it, a chunk apart), nothing else built, each its own batch.
  Each day logs ("stress test ...") heads, bodies, the tick (mean, 99th percentile, worst, ticks
  over 50 ms) and each `TickSchedule` step's mean and worst run (`TickSchedule.measure`, counting
  nothing when off). Fails if the mean tick passes the budget. On 2026-12-04, over three days: one
  of 1000 ran 0.5 to 1.3 ms a tick, worst 81 ms; ten of 100 ran 0.9 to 3.2 ms, worst 126 ms, about
  80 ticks a day over 50 ms. The worst runs are all the settlements step (75 to 113 ms; nothing else
  passes 5 ms): every settlement's pass on the same tick. Spread by settlement since; the step's
  parts are timed too ("pass: stranded", ...).
  - Rough ground (`stress_rough`, `gametest/Terrain`): one settlement on noise hills over its
    claim (-PstressSeed, else random and logged), the body cap raised to -PstressBodies (64), every
    body put down at random, an eighth in walled pits or on sheer mesas. Logs how many can walk to
    the Town Hall at the start and at the end, and fails if any that started stuck still can't.
    Any load test fails if villagers die (this one found cramming deaths, villagers.md). On
    2026-12-04, seed -123643762051774719: 42 could walk home at the start, 8 couldn't (the pits and
    mesas), 14 not yet on their feet; all 8 rescued; 0.8 to 1.8 ms a tick.
  - At work (`stress_works`): one settlement of -PstressBodies, all bodies, on flat ground with the
    works that walk most built round the Town Hall and left to the job allocation: a stocked
    stockpile, a workshop and quern, 3 farms (144 plots, half ripe), 2 lodges in a dense oak wood
    (20 oaks, every other crown low enough to walk into), 3 clamps; and a steam plant: a boiler
    (hollow 3 × 2 × 3) on a 3 × 3 coal grate driving an engine, started at 4 t and 150 °C (a fire of
    about 100 kW takes days to raise steam from cold), plus an engine and a condenser on creative
    steam. Each day logs the plant (boiler, both engines' rpm, the vacuum). The test to run after changing
    work plans or walking: the colony test has nothing built, and missed the 76 ms walk planning.
    `-PstressOnly=works` (or `one`, `ten`, `rough`, comma-separated) runs only those. On
    2026-12-06, with the plant, day 2: 1.9 ms a tick mean, 13 ms 99th (the pass, every 100 ticks:
    stranded about 6 ms of it), 51 ms worst (stranded); day 1 also has the start's liquid and heat
    builds (38 and 27 ms) and the jobs and walking parts' first reach checks (35 to 43 ms).
  - 2026-12-06, the pass in stages (`TickSchedule.pass`: births, sleep and bodies; homes; jobs;
    clamps and walking; productivity; a tick each) and the stranded check a body a tick: day 2's 99th
    percentile stayed at 13 ms. A spark profile of the ticks over 10 ms (`-PstressSpark
    -PstressSparkArgs="--only-ticks-over 10"`) had the mod at 9.5% of them: 77% was vanilla
    re-planning every walking villager near a door each time one opened or shut. The villager's
    navigation ignores wooden doors since: 2.05 to 1.46 ms a tick mean, 99th 13 to 7.2 ms.
  - The stranded check asking only bodies that moved took its share of ten of 100 from 12.9% of the
    server thread to 5.3% (spark). The rest of the pathfinding there is vanilla's: idle strolls and
    paths recomputed (about 36 s of 183 in that run, which was slower all round than the one
    before: compare runs from one sitting).
  - 2026-12-11, the ticks over 10 ms hunted down (the owner's line: no 10 ms tick from anything of
    the mod's). Ticks over 10 ms in a game day of each test, before and after (the tar pair is about
    three days; a third to a half of what's left has a collection of garbage in it or is the autosave):

    | test | before | after | the mod's own doing |
    | --- | --- | --- | --- |
    | at work | 82 | 18 | 1 |
    | ten of 100 | 49 | 12 | 0 |
    | rough ground | 21 | 8 | 0 |
    | one of 1,000 | 8 | 6 | 0 |
    | the tar pair | 53 | 30 | 1 |

    What they were, dearest first, and what was done:
    - The tests' own harness: vanilla's `GameTestHelper.onEachTick` adds its task once for every tick
      to the timeout and scans them all each tick, 92% of the server's tick under a ten-hour test.
      `Build.eachTick` is one listener. Nothing to do with play, but nothing could be measured through it.
    - Idle wanders (35 to 39% of the slow ticks' time with 64 to 160 bodies): vanilla plans a stroll of
      ten blocks with the mob's whole reach. `StrollGoal`: planned no further than it goes, one a tick.
    - Path searches in crowds (a shift starting, the day turning): a tick's searches share an allowance
      (`Access.spare`: bodies stop at 2 ms spent, the pass at 4), and whoever would start one waits a tick.
    - A search that can't get there, 10 to 25 ms in one go for a stand-in's: `SlicedSearch`, vanilla's
      search with our loop, a millisecond a tick, for the stranded check and the reach checks
      (`Reaches.tick`, the first check of a world loaded included: it was a 50 ms pass of the jobs).
    - Every flue network on heat's tick (6 to 9 ms, 19 at worst): one a tick (`Flues.spread`, heat.md).
    - Every settlement sitting down on the tick the hour turns (8 ms for ten): each asks who's due on
      its own tick of the second. One settlement's sitting is still whole (rationing is across those sat).
    - Garbage: a liquid network's step made 200 kB a tick (now 40; the thread's 440 to 250), and the
      autosave copied the whole of the mod's saved tag (`ConcordData.save` hands it over uncopied).
    - A day's walking plan, three to five searches: only with searching to spare, keeping those done.
    Left, known: the autosave tick (11 to 25 ms, about a third of it the mod's data, mostly villager
    records; vanilla's chunks the rest); collections of garbage (rarer, no shorter: 10 to 30 ms); a
    day's close with a thousand villagers in one settlement (8 to 11 ms, once a day); the first sitting,
    jobs pass and network builds after a scene is made (code run for the first time); a body's own walk
    planned to somewhere it can't reach (vanilla's search, up to its whole budget, about 8 ms); and
    one-offs not caught twice: a flue network's step of 20 ms, a liquids' build of 23, an engines' of 19.
  - What a slow tick was is in the log: `TickWatch` writes a "slow tick" line for each over 10 ms (when
    in the second, the 30 s and the autosave's 5 minutes it fell, collections of garbage in it, and each
    step and timed part over 0.2 ms: `TickSchedule.timed` and `spent` name parts of a step), and counts
    those where one thing of the mod's took over 10 ms by itself with no collection to blame, after the
    first 600 ticks. A load test fails past four of those a day (`StressTests.OURS_A_DAY`). Slow ticks
    alone profiled: `-PstressSpark "-PstressSparkArgs=--only-ticks-over 10 --interval 1"`.
  - `-PstressSpark` (spark in `run/gametest/mods`) profiles each to `run/gametest/config/spark`.
    `tools/profile/profile_report.py html OUT.html PROFILE...` makes a page to read them in a
    browser (set up a local venv first: the script's own help).
- The tests' world is kept between runs (`run/gametest/world`: the test server has its own folder, since `run/mods` holds client-only dev mods), so a test that founds anything disbands it
  at its end, and clears what an earlier run left before it starts.
- Not for anything seen (overlays, screens) or real terrain (the room is in a flat world).

## Structures in JEI (`structure/Examples`, `compat/jei/StructureCategory`)

- The owner's ask, 2026-12-11, after GTNH's and Create's structure views. Every shaped structure has
  an `Example` or more (a size each) in `structure/Examples`: its blocks and states from its low
  corner, the block a player thinks of as it, and a check that asks the game's own rules about it
  once it stands in a world (a kiln's `Kilns.state` "ready", a boiler's `shape()`, an engine's
  `Engines.at(...).shape`, a wheel's `assemble`, a rope's `Ropes.tie`...). `sim/forecast` has a
  `Blueprint` of its own, hence the name.
- `gametest/ExampleTests` makes a test of each (`@GameTestGenerator`): set down in the room at
  (0, 1, 0), asked two seconds on. An example the game wouldn't take fails the build, so the pages
  can't drift from the rules. An example must fit the room, 7 × 8 × 7. The room's floor isn't ground
  to a clamp: its example carries its own.
- The page: the blocks drawn in the round with `BlockRenderDispatcher.renderSingleBlock` (drag turns,
  the wheel zooms; the turn and scale as vanilla draws an entity in the inventory, z flipped and half
  round about z), cut to the view's box; the layer line peels it from the top; what it's built of in
  slots beside it (a coal bed counts as its sixteen coal). A block hovered is named (the nearest the
  eye of those whose middle the mouse is near); clicked, its recipe opens. One structure's sizes are
  JEI's own pages. Uses of any part lead there, and so does the recipe of its controller. Parts with
  a renderer of their own (a rope, a wheel's turning) show as their block model only.
- The drawing is `client/StructureView`, shared with `client/StructureScreen`: the page's "Full view"
  opens the same example over the whole window (Escape or "Back" returns). A block that draws itself
  in the world (`ENTITYBLOCK_ANIMATED`: shafts, pulleys, hubs, flywheels) is drawn as its block model,
  since `renderSingleBlock` draws nothing for those (the rope drive's pulleys were missing).
- Not there: the formless (farm, workshop, house, stockpile, Library, mine, lodge) and the well,
  whose depth is the ground's.
- **A new structure with a shape gets an example**, and a changed rule that breaks one shows in
  `ExampleTests`.

## Cards: items' hover text (`item/Card`, `client/CardTooltip`)

- The owner's layout (2026-12-27): what it is in a line, what it needs and stands as a label and a value each, then how it's
  used; the numbers always shown. A block or item implements `Carded` and says its facts from its own constants
  (`card.num(Card.Fact.SHEARS, RATING)`); `Card.Fact` has their order, names and units, so never `appendHoverText`.
- Words: `concord.card.<item>` (what it is), `.fact.`, `.button.`, `.value.` and `.does.`; makes of a thing share them (`cardKey`,
  and "joinery_" and "large_" by name). `concord.card.<item>.more` is what a card's too small for, shown in the journal's index: items as links and figures by name, as in an entry. Only where there's something the card doesn't say
  (the owner, 2026-12-27: no filler; an obvious part of a larger group is fine as its constraints alone).
- Hovers inside the screens say their figures the same way (the owner's yes, 2026-12-27): `client/ui/Rows`, `Rows.row("savings", days)`, with the words
  `concord.row.<key>` (the label) and `.value`. A row is a line in the tooltip's ordinary list and is lined up as any tooltip is
  drawn, so a screen does nothing else. A hover that's one plain sentence ("Click to rename") stays one. `RowsTest` finds missing and leftover words.
- Tools have no line saying what they are, only figures from their material and attributes (`Card.tool`). Their tooltip leaves out attack damage and speed, which the game prints itself; the index has them.
- Raw minerals and what's crushed of them say nothing: a colony may not have read them yet.
- The journal's index (`sim/Index`, `client/IndexPage`; the owner's layout, 2026-12-27): everything with a card under a few headings,
  searched by name and by all that's said of it, and what goes with what (`Index.together`). Things not researched are grey with
  their tech, but read the same. The creative tools are only there for operators, and "How it's made" only where JEI has something that makes it (the owner, 2026-12-27). The journal's key over an item (any inventory, JEI's list) opens its page.
- Liquids and gases are in the index too (`Index.FLUIDS`, by their ids), laid out as JEI's substance pages are (the owner, 2026-12-27): `client/Substances`
  says what's on a page for both, from the simulation's own numbers, and doesn't touch JEI. Silt, smoke and volatiles have only JEI's page.
- `CardTests` builds every item's card and fails on a block with no line, a word missing or something the index hasn't got (`-Ptests=everycard`; each card is in the debug log).

## The journal (`sim/Journal`, `settlement/Journals`, `client/JournalScreen`)

- The owner's ask and layout, 2026-12-11, after GTNH's quest book: what each stepping stone is for. Opened
  with a key (N). Topics by system down the side, grouped by age; a topic is a run of entries, first met
  first. An entry opens with a tech and has tasks: a tech researched, an item held, an item made, a
  structure standing. A topic shows only once its first entry's tech is researched; the entries past it
  are grey ("Needs ...") until theirs are.
- Marks: a blue "!" open and unread, an orange dot read and underway, a green tick done (all its tasks);
  a topic wears the first of those its entries have. Shown is read.
- Tasks are ticked by the game and stay ticked (`Journals`, every two seconds for each player, only for
  open entries): research is the player's own colony's (`colonyOf`: the owner's; members' journals see
  nothing researched yet), held is their inventory, made is heard from the Workbench and crafting grids,
  and a structure is its controller within 8 blocks of the player standing by its own rules (`formed()`:
  a new structure with a task wants a line there). Kept on the player (persisted data), so no save layout.
- The words are lang keys: `concord.journal.topic.<id>`, `concord.journal.entry.<id>` and its `.why`
  (paragraphs split on newlines) and optional `.todo.1..n` (the suggested list: advice, never checked).
  **Tone (the owner's):** second person; start from what the player's been putting up with, then what
  answers it; the physics in plain words, no equations; where a number matters, a suggestion they can
  act on. An entry points back at what came before it ("the charcoal from your kilns", "the coal from
  your mine") and says how a thing's done by hand where a villager also does it. A by-product oven is a
  beehive oven with an offtake and heating walls, never "sealed" against an open one. Every entry is written. An entry may only lean on parts an earlier entry introduced (Power comes before Mining so the stamp battery can speak of cogwheels and the clutch).
- Nor a key's letter: `{key.admin}`, `{key.map}`, `{key.journal}` say what it's bound to (a message from the server: `Component.keybind`).
- **No entry writes out a number of the game's** (the owner's rule, 2026-12-11: nothing runs out of date).
  Its words name a figure, `{kiln.yield.cool}`, worked out in `sim/JournalFigures` from the rule it
  comes from each time it's shown (`Kiln.yield`, `Charring.TENDED`, `Coking.FULL`...). A number that's a
  name or an example and not a measure is written `{=50}`. `JournalTest` fails on a bare digit or an
  unknown figure in any entry. What only a game test can measure (a burn's length, a charge's yield) the test records with
  `gametest/Measured.record`, into `assets/concord/journal/measured.properties` (committed: a build with
  no test run quotes the last figures); `JournalFigures` reads it (`kiln.burn`, `beehive.burn`,
  `beehive.yield`). So after a change to a burn, run the game tests and commit the file. Numbers spelt as words ("three
  heating walls") slip the test: keep those to advice that follows from a shape, not a tuned constant.
- Items are links when JEI's there (`compat/jei/JeiLinks`, touched only then): a task's item, and any
  item an entry's words name, written `[quern|concord:quern]` (the words shown, then the item). Underlined;
  clicked, JEI opens on how it's made. Without JEI they're plain words. Link the block meant: a "beehive
  oven" is `concord:beehive_oven`, not the baking `concord:oven`.
- "Show structure" opens the entry's example in the full view (`StructureScreen`). No link to the tech
  (the owner wasn't sure of one).

## Commands for testing (operators)

- `/concord market clear [item]`: the Prices tab's history; the live economy is untouched.
- `/concord villager <name> birth` (their child is due now), `villager <name> fatigue`.
- `/concord villagers add <count>`, `villagers reset`.
- `/concord claim|unclaim`: the chunk you stand in, for the nearest of your colony's settlements, touching its claim or not
  (`SettlementService.claim`). Never one already claimed, nor a Town Hall's own. Claimed chunks stay loaded.
- `/concord deaths on|off` (the whole world, saved; alone it says which): off, nobody dies of old age, and what would have
  killed a body sends it back to the Town Hall (`Villagers.spared`; `/kill` and the debug tool still work). On again,
  whoever outlived their lifespan gets a few days more, spread out (`Births.reprieve`). Births go on either way.
- `/concord time set`, `/concord timetable add|clear`.
- `/concord research add|remove <tech|all>`, `research mineral read|forget <mineral|all>`.
- `/concord deposit here|dig <hours>|survey|reset`.
- `/concord trace`, `/concord forecast export|run`.

See `docs/guide.md` (Commands) for the rest.

## Hot swap

`runClient` opens a debug port on 127.0.0.1:5005 (`-PhotSwap=false` leaves it shut, `-PdebugPort`
moves it) and copies its classes to `build/hotswap/running` as it starts. `gradlew hotswap` compiles,
compares against that copy, redefines the changed classes the game has loaded and copies them in
(`tools/hotswap/HotSwap.java`, JDI). Only method bodies swap: a class that gained or lost a field or
method (a new lambda is a new method), or changed its supertypes, is listed as needing a restart, as
do registries, statics, payloads and mixins. Running code finishes the old body; the next call runs
the new one. From a worktree: `gradlew hotswap -PhotswapGame=D:/Projects/mc-civilisation` (the
checkout the game was launched from). Assets: `processResources` then F3+T; data (recipes): `/reload`.

## Other mods in the game tests

The test server (`runGameTestServer`) has its own mods folder, `run/gametest/mods`, filled from build.gradle's
`testMods`: mods Concord has a compat layer for that run headless (Farmer's Delight, for `PaddyTests`; Immersive Aircraft only with `-Paircraft -Ptests=aircraft`, as it breaks tests with a mock player). A test
that needs one passes having done nothing when it's absent.

## The pack in the dev client

`gradlew runClient` puts the owner's pack in `run/mods` (`devMods`, `build.gradle`): Serene
Seasons, Biomes O' Plenty, Tectonic, Sound Physics Remastered, AmbientSounds, Xaero's Minimap, Jade,
Distant Horizons and their libraries, beside Sodium and Iris. `-Ppack=false` leaves the pack out,
`-Pdh=false` just Distant Horizons. Also in it: interface mods (AppleSkin, Mouse Tweaks, Xaero's World Map,
Controlling, Chat Heads, Better Third Person), movement in it and in the camera (Smooth Gui, Smooth Swapping, Chat
Animation, Immersive Hotbar, Camera Overhaul, First-person Model, Just Zoom), performance (FerriteCore, ModernFix, Entity Culling,
ImmediatelyFast, and Lithium: `-Plithium=false` leaves that out, the first thing to try if villagers
or networks act oddly) atmosphere (Falling Leaves, Not Enough Animations, Subtle Effects, Particle Rain), building blocks (Conquest Reforged, and what it draws with), exploring (Structory, Structory: Towers, YUNG's Bridges, Naturalist, Wakes Reforged, Small Ships, Traveler's Titles, Immersive Aircraft (aircraft.md), The Roads More Travelled: only players, their mounts and what they lead wear the ground, and a pen's worn grass isn't grazed till it's grown back; its worn grass and dirt are drawn from the resource pack's own textures by Concord's models, `tools/textures/worn.py`) and food (Farmer's Delight). The game test server has none of them (`run/gametest`).

- `tools/pack/config` holds the pack's settings as the owner has them (Distant Horizons: grass
  sides green, a 64-chunk radius, 4 threads, no fog); `packConfig` copies a file into `run/config`
  only where there's none, so what's changed in the game is kept. To change the kept one, copy
  `run/config/<file>` back over it.
- Sinytra Connector is in it for two Fabric mods Conquest Reforged wants: Westeros Continuity, and its own build of
  FabricSkyboxes (MIT), which is on no maven: `tools/pack/mods`, copied into `run/mods` with the rest. It needs an unpatched Minecraft
  jar, which a dev run lacks: `createMinecraftArtifacts` makes one (`cleanMinecraft`, `build.gradle`).
- Conquest Reforged also redraws the whole interface: screens, letters, menu words (some are pictures), names of vanilla
  blocks, JEI, and it empties ten of the vanilla creative tabs for its own blocks. `conquestPlain` (`build.gradle`) puts a copy
  of its jar without any of that in `run/mods`, its blocks in creative tabs of their own (Polytone's `creative_tabs.csv`).
  `-PconquestUi=true` uses the jar whole. The copy is for dev runs: don't hand it out in a pack.
- Puzzle replaces the loading screen logo's texture after NeoForge has noted the old one, which drew a black box (or another
  mod's picture) for the logo. Its setting for it (`puzzle.json`, off) doesn't stop that: `puzzlePlain` (`build.gradle`) takes the mixin out.
- Naturalist's animals are kept in pens if there's food in their loot (livestock.md). Some hunt a pen's: tigers pigs,
  alligators pigs, cows and sheep, snakes and komodo dragons chickens. Villagers are on none of its hunting lists. It also
  stops farm animals spawning in savannas and swamps, and pigs in forests.
- Only Beta's music plays (the owner's ask, 2026-12-27): `tools/pack/resourcepacks/beta_music` points every music event, menu, Nether and
  End and Biomes O' Plenty's too, at the twelve tracks Beta had, all still in the game. `packResources` copies it to `run/resourcepacks` and turns it on once. Music discs are left alone.
- No dynamic lights mod: Complementary lights what's held itself.
- Subtle Effects' easter eggs are off (`subtle_effects/general.toml`): in a dev run they put its author's heads in
  party hats round the player, all year.
- Conquest Reforged's painted sky is off (`fabricskyboxes-config.json`): it's laid over the sky already there, which under
  Complementary goes nearly black. Without shaders it can be turned on by FabricSkyBoxes' toggle key (none bound at first).
- The client runs on ZGC (`-Pzgc=false` for the default): Distant Horizons asks for it.
- With Iris in, Distant Horizons says some of its options are another mod's to set (its fog
  toggle among them): leave Iris out (`-Piris=false`) to set them.
