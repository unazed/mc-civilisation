# Liquids: pipes, tanks, pumps and wells

Package `liquid` (game) over `sim/flows` (`PipeGraph`, `Pumping`, `Aquifer`, `FluidNetwork`: see
heat.md for the solver). Tech: Plumbing (after the Workbench). Numbers are placeholders.

## Networks (`liquid/Liquids`)

- The package, split by job: `Liquids` (anchors, what changed, the rebuilds and the tick),
  `LiquidGraphs` (reading the blocks into a `PipeGraph`, carrying an old network over),
  `LiquidSteps` (pumps, intakes, channels' wet flag, spills, bursts), `LiquidStores` (tanks written
  back; what settlements take: `takeFromChannel`, `freshIn`, `drawFresh`), `LiquidReadouts` (the
  gauge, tank screen, charts, the flue view's pipes), `WellDraws` (wells' second, their screen),
  `LiquidNet` (one network as kept).

- **Nothing joins by itself** (the owner's call, after GregTech's pipes). A pipe has six sides, each
  open or shut (its blockstate's flags, `PipeBlock.sides`). Set down it opens toward what it was set
  against if that joins it (else toward what joins it on the placer's side: the pipe before it, laid
  along a floor), and a pipe it opened toward opens back. The wrench does the rest. Two pipes join
  only where both are open to each other; a pipe joins a tank, pump face, intake, channel or well
  head on an open side. An open side with nothing on it is an open end and spills, anywhere along a
  run. Ports and well risers have no flags: they work theirs out as before (`PipeGraph.AUTO`: open
  to what joins them, and with one thing on them, on the far side from it). Channels are the same
  between themselves (four sides; a pipe joins one anywhere). Worlds from before keep the sides
  they had, but an end that spilt then is capped until its side is opened.
- What joins what is `sim/flows/PipeFlood` (pure, tested): `Liquids` only says what stands at each
  cell (`standing`) and reads the blocks it took. Change a joining rule there, with a test.
  `PipeGraph` reads the same rules again to join the cells up; `FloodGraphAgreementTest` runs one
  after the other, as the game does, and checks every pipe the flood takes is joined. Cells,
  sides and AUTO are `sim/flows/Cells` (BlockPos.asLong's layout); collapsing runs is
  `sim/flows/Runs`, shared with flues. The pipe and flue blocks share `block/ConduitBlock`.
- Every tank, intake, pump and well head anchors a network: the pipes, ports, tanks, intakes,
  pumps, well heads and channels joined to it, of one fluid (the first a tank holds, else water).
  A tank of another fluid doesn't join and nothing joins through it: the flood stops at it, a pipe
  against it is a shut end, and it's a network of its own. Anchors are walked in a fixed order, so
  where two fluids could each take a pipe the same one always does. Fluids are data
  (`liquid/Fluids`, `data/<ns>/concord/fluid/*.json`).
- Stepped every tick (0.05 s). Only what a change touched is built again, as Power does
  (`Liquids.changed(level, pos)` marks the place; `sim/flows/Rebuilds` says what that takes apart):
  the networks at the place and beside it (`byCell`, every cell a flood took), and any network asking
  (an intake gone dry, a well's water past a pipe), then every network sharing a stretch of joined
  cells with those (`PipeFlood.reach`: what any flood from in there could take, through a tank of
  another fluid too), until none is left out. The anchors in that stretch are flooded again in the
  level's order, which is exactly what a level-wide rebuild makes of it: no flood from outside comes
  in. So a pipe laid between two networks makes one, and one taken out (or shut with the wrench)
  leaves two; networks elsewhere aren't touched. `RebuildsTest` changes random worlds a cell at a
  time and checks against flooding everything again. A stretch past 16384 cells, and every 30 s
  whatever happened, the whole level is built again (the safety net: it has caught real misses).
- A network whose signature is unchanged carries on as it was, and isn't built again to find that out
  (the signature is what it's built from: cells, tanks, pumps and which way they face, wet well
  pipes, channel runs, and which cells round its ends are open). A changed one keeps its pipes'
  flows and its gauges' charts by place (`sim/flows/Carry`), not by node number.
- What rebuilds: placing or breaking a pipe, port, tank, pump, intake, well head or channel (guarded
  with `old.is(this)`, so property changes don't), an anchor loading or unloading, a pump turned, a
  valve stepped, a side opened or shut, a tank set to run over, and a cell an end could spill into
  going open to shut or back (`Liquids.neighbour`, from `PipeBlock.updateShape` and
  `ChannelBlock.updateShape` for what's beside a channel's open side, asks the networks
  beside the cell, each of which keeps what it found there: crops, farmland and flowing water beside
  a pipe don't). An intake's depth is read again each second and only moves its node's pressure; it
  rebuilds only when it goes dry or gets wet. Anything new that changes a network calls
  `Liquids.changed` with its place: there's no level-wide "touched" any more.
- Pipes are always full (no air pockets). A rebuild carries how full each key junction is over by cell
  (`FluidNetwork.filled`: mass over its own full mass), not its mass: a liquid junction's pressure
  goes with that share, so the same kilograms in a smaller junction read gigapascals and burst pipes.
  It carries each pipe's flow too, as flues do (`LiquidGraphs.flows`, `carry`: by a path's first and last
  cell, either way round; a pump's and a well's seep by their cell), so a changed network doesn't
  start from still.
- Liquid can't be pulled under its vapour pressure (`FluidNetwork.VAPOUR`, 2 kPa absolute: about
  −99 kPa on a gauge). There its column breaks: the junction reads that pressure, held out of the
  solve like a fixed node, and what it's short of full is a gap that fills before its pressure
  climbs (mass is still carried exactly). So a pump on a tank run dry stops at −99 kPa and picks up
  a few seconds after the tank's filled, and a siphon can't lift over a crest about 10 m high: the
  legs run back down. A gap closes softly, on purpose: the water filling it loses its momentum
  rather than hammering the pipe.
- Tank blocks that fill a box exactly (no wider than 16 either way) are one vessel, the owner's ask
  (`sim/flows/Vessels`, tested): one water level over a floor of w × d m², one temperature, one
  float valve, keyed by its lowest, most westerly and northerly cell. Any other group (an L, a box
  with a block stuck on) falls back to columns, each stack its own vessel as before. The flood joins
  tanks on any face and Vessels sorts them; a tank of another fluid still stops it. Merging tanks
  of two fluids isn't handled (the other one's left out and the rest fall back to columns).
- Each tank's six `JOINED` flags (vanilla's `north`… booleans) say whether its vessel carries on
  that way, for the connected look; `TankBlock.reshape` sets them for everything joined to a tank
  placed or broken (and the wrench, for tanks from before). Tanks from before boxes keep their
  seams until then, though their physics joins straight away.
- Tanks keep what they hold in their block entities, written back bottom up a layer at a time
  every second (a layer's blocks alike).
- A pipe meets a tank at the pipe's own height (`FluidNetwork.port`, set by `PipeGraph`: the foot
  of the cell it touches from the side or below, its top from above; so a pipe on a tank's lowest
  block still drains all of it). Under the water it's as
  before. Over it the port is in the air: the tank can be filled through it, against the outside's
  pressure there (so a pump has to lift the water that high), and nothing is drawn out. Across the
  port's own width it's throttled like a weir, so an overflow pipe settles the tank at itself.
  Channels are troughs: pipes meet them at their floor.
- A tank has a float valve on every pipe into it (`FluidNetwork.floatValve`, set by `PipeGraph` on
  real tanks, not channel runs): it closes over the last 2% of the tank's depth, and full the tank
  takes nothing more, so the water backs up and goes on to a tank higher up and nothing runs over.
  Water still leaves by the same pipes. Before it a full tank spilt what it was fed without a sign,
  and a tower over a full cistern never filled.
- A tank can be set to run over instead (the wrench on it; `TankBlockEntity.overflows`,
  kept by its key tank, `TankBlock.key`; `PipeGraph.Tank.overflowing`): then it has no float valve, and what it's
  fed past full is lost.
- **An open tank catches rain** (the owner's call, 2026-12-11: no cistern block, "a tank that's in open
  mode"): a water tank set to run over gains what falls on each of its top blocks the rain reaches
  (`level.isRainingAt` over it), once a second (`LiquidStores.rain`, `sim/flows/Rain`, tested): 50 g a
  second a square metre where the rainfall is 1 (2.5 mm a game hour, 60 L a square metre over a game
  day of rain), times the place's rainfall (`Soils.climate`), up to full. Rain is fresh, so the tank's
  salt thins by it, and it comes at the outside's temperature. The dev worlds have no weather cycle:
  `/weather rain`. Game test: `LiquidTests.anOpenTankCatchesTheRain` (batch "sky": its `@BeforeBatch`
  sets noon and rain for the sky tests alone).
- An end in the air spills, one way: it can't draw. So does a pump's outlet with nothing on it.
- The check valve (`CheckValveBlock`, Plumbing; the owner's ask, 2026-12-06): a swing flap inline in
  a run, `facing` its outlet. Joined as a pump is (`LiquidGraphs.ports`) with nothing driving the
  link: a one-way 50 mm pipe a metre long. Placed, the water comes from what it's set against; the
  wrench on a face makes that the outlet (on the outlet, it turns round).
- The stop valve (`StopValveBlock`, Plumbing; the owner's ask, 2026-12-10): a cock inline in a run of
  any liquid or piped gas, open or shut. Joined as a check valve is, but both ways
  (`PipeGraph.Pump.oneWay` false), its link's valve set each tick from its `open` state
  (`LiquidSteps.pump`). Placed, it runs along what it's set against; the wrench on a face runs it
  that way, and sneak-used opens or shuts it. It's how a gas burner's gas is turned off.
- Valves in series add up: a run's loss is each part-open valve's 1/open² − 1 added together, each
  counted once (`PipeGraph`, through `sim/flows/Runs`, as flues' dampers). Before, a run took only
  its tightest valve, so two half-open valves in a row passed as much as one.
- **Pipes are a material and a bore** (`sim/flows/PipeMaterial`, the owner's ask, 2026-12-11: the three
  there were felt few and arbitrary). Each material has a ladder of bores, and its numbers come from a
  rule, not a pipe at a time: a working stress, a wall (a base and so much of the bore), a density, a
  roughness, the heat it stands.
  | material | bores (mm) | bursts (MPa) | stands | made of |
  | --- | --- | --- | --- | --- |
  | bored log | 50, 75, 100, 150 | 0.24 to 0.08 | 100 °C | a log each |
  | lead | 15, 25, 40, 50 | 0.52 to 0.24 | 250 °C | lead ingots |
  | wrought iron | 15, 25, 40, 50, 80, 100 | 2.4 to 0.68 | anything | wrought iron |
  | cast iron | 80, 100, 150, 200, 300 | 0.69 to 0.36 | anything | pig iron |
  | copper | 15, 25, 40, 50 | 2.1 to 0.96 | 400 °C | refined copper |
  - Burst is the hoop stress of a thin tube, 2 σ t / D: so the wider, the weaker. The stresses are working
    figures far under the metal's own (seams, threads, rust), set so the first three pipes kept their
    ratings (wrought 25 mm 1.6 MPa, 50 mm 1 MPa; cast 100 mm 0.6 MPa). Those three keep their block names
    (`pipe_small`, `pipe_medium`, `pipe_large`); the rest are `<material>_pipe_<mm>`. No fresh world.
  - Friction takes the material's roughness (bored log 0.5 mm, cast iron 0.26 mm, wrought iron 0.045 mm,
    lead and copper drawn smooth). A run (`PipeGraph`) is as rough, bursts as soon and fails at heat as
    soon as its weakest cell, and that cell is the one that breaks (`Built.weak`, `soft`). The first two
    wrought pipes were cast iron's roughness before, so they pass a little more now.
  - Past the heat it stands a pipe fails as a burst does (`LiquidSteps.bursts`): lead and a log on a
    steam line, copper's soldered joints on raw oven gas.
  - Cost is the metal in a metre of it (wall's ring × density) against an 8 kg ingot: thin tube comes
    several to the ingot (eight at most), a 300 mm main is sixteen pig iron a block (`made`).
  - **The metals are items ahead of their works**: pig iron, wrought iron, lead ingot, refined copper
    (`ConcordRegistry`). Until a blast furnace, puddling and lead and copper smelting exist, the
    Workbench makes each from what there is (a vanilla iron ingot, two galena, a vanilla copper ingot:
    its "Metals" group). Those stand-in recipes go when the works come. Wrought iron's has
    gone (smelting.md: a bloom, hammered).
  - **Two bores meet only through a reducer** (`PipeReducerBlock`, two from a wrought iron): a pipe in
    every way, as wide inside as the narrowest pipe on its open sides. A pipe won't open onto one of
    another bore (placing, or the wrench, which says what's wanted), and where two already stand open
    to each other the network takes that side as shut: nothing passes, nothing spills
    (`PipeBlock.sides(level, pos, state)`). Any materials of one bore join. Ports, tanks, pumps and
    valves take any bore as before.
  - All of a pipe's files (blockstate, models under `models/block/pipes`, loot, tags, names) are written
    by `tools/textures/pipes.py` from the enum: a new bore is a number there and a run of the script.
- A network carried on unchanged now takes the intakes its flood found afresh: an intake set down
  dry beside one used to be missed for good (dry intakes aren't in the signature), and never joined
  when the water came.

## Blocks

- The wrench (`item/WrenchItem`, any `block/Wrenchable`): the face looked at is a 3×3 grid
  (`sim/Grid3`: the middle is that face, the strips the sides round it, the corners the far side;
  `client/WrenchView` draws it, with an X on the side a thing faces and a mark on each open side).
  Use opens or shuts that side of a pipe, flue or channel, turns a pump's outlet or a firebox's
  mouth to it, or sets a tank to run over or not. Any other of the mod's blocks that faces a way or
  turns on an axis (shafts, cogwheels, clutches, the wheel and windmill, take-up, blower, oven,
  trough, stamp battery) is turned to face that side (`block/Turning`: sideways-only blocks ignore
  up and down; kinetic parts keep their cog rules and rebuild); a rope pulley only with no rope on
  it. Sneaking, use opens a pipe's valve or a flue's
  damper a quarter and a hit shuts it one (`Wrenchable.step`; it stops at each end). A valve or
  damper not fully open shows as an iron body with a handle (a damper's pull bar, a valve's handwheel)
  on the first side that isn't open, standing a pixel lower each quarter shut; shut, it lies flat with a red mark.
  With it in hand pipes and flues are picked as whole blocks, so every square can be reached.
- `PipeBlock` (25, 50, 100 mm; the wrench, sneaking, steps its valve in quarters), `PipePortBlock` (crosses a
  room's wall), `TankBlock` (1 m³; a box of them is one vessel; `client/TankScreen`),
  `IntakeBlock` (set under water: feeds at the head of water over it, as much as is taken; salty
  in ocean and beach biomes).
- `PumpBlock`: a piston pump, a kinetic block. Outlet faces the placer, inlet opposite, shaft
  across; its faces are marked (green in, orange out, an arrow along the sides;
  `tools/textures/pump.py`). It joins a pipe, tank, intake or channel on its inlet and outlet
  faces only, and a well head above or below.
- `WellBlock`: a well head, a riser. Pipes join it only above and below, so a pump on top draws up
  through it.
- Creative test gear (no recipes; `FeedBlock`, `FeedBlockEntity`, `sim/flows/Feed`): the pipe
  source and pipe sink (ids `liquid_source`, `liquid_sink`; any liquid, or steam up to 400 °C), and
  their gas twins on flues (heat.md). Their flow is held as stiffly as a cylinder's admission
  (`Feed.STIFFNESS`), so a source into a vacuum gives what it's set to. Known: a sink set to no
  pressure and to more flow than reaches it, fed by a source, can jam both at the source's whole
  stiffness (the solver's relief choice flips between rounds; deciding it on last step's flow broke
  the cylinders). Sinks start at 100 kPa, which doesn't. A source also sets what its fluid
  carries, a row in its form for each of `Fluid.carries` (water: salt, 3.5 % is sea water; gases:
  smoke), back to the fluid's own on changing fluid. Each is a reservoir that never runs
  dry or fills, joined one way to a small volume the pipes open toward it join (any face, as an
  intake), and a tank, intake or boiler valve set straight against it (`PipeFlood.At.source`,
  `LiquidGraphs.creativeJoins`: a 50 mm stub; a boiler's own valves never join each other). A flow (kg/s) and a pressure (Pa) are both set, as limits, like a bench supply's current
  and voltage: the link pushes its flow as the pump does (`Pumping.STIFFNESS`) with its relief valve
  at the pressure, so it moves its flow until that takes more push than its pressure, then holds the
  pressure and the flow drops; and never more than its flow, pushed or not (a sink at 0 Pa takes what
  comes, up to its flow; one pulling on nothing stops at the vapour limit). The screen says which
  it's on. Saved before both were set, one held to a pressure loads with its flow unbounded. A source says its fluid to the flood, as a tank does (a liquid by id, at its temperature;
  a fixed node held at a temperature now reads as it, not the outside's). Settings are in the
  network's signature, so a change rebuilds it. Screen: `client/SourceScreen` (`TestSources`,
  `SourceViewPayload`), refreshed every second, showing what it's moving now.
- `ChannelBlock`: an irrigation channel (farming.md). A run of them is an open trough in the
  network (`LiquidNet.channels`), no block entity. Which channels make a run, and the trough a run
  is, are `sim/flows/ChannelRuns` (tested).

## The pump (`sim/flows/Pumping`)

- Positive displacement: 0.5 L a turn, either way round, so flow follows speed whatever it pushes
  against. In the solver it's `FluidNetwork.displacement`: a push k(set − Q) with k 6 MPa a kg/s,
  so a little slips back with pressure.
- Torque follows pressure, not speed: Δp × displacement ÷ 2π ÷ 0.85, about 0.92 N·m a metre of
  lift. It has a relief valve at 400 kPa (`Pumping.RELIEF`, 40 m of lift, about 37 N·m): against
  something shut (its tanks full, a valve closed) it holds that and turns on. Without one a shut
  valve took it to megapascals in a second and burst the pipe (the owner found it filling tanks).
- Suction: full flow up to 6 m of lift, none past 8, on cold water. It goes by NPSH (how far the
  inlet's absolute pressure stands over the water's vapour pressure at its temperature,
  `Pumping.suction` with a vapour pressure), reckoned so cold water lifts as before; water near
  boiling or under a condenser's vacuum needs the pump set below it (other liquids count as cold
  water). It goes by the inlet's pressure averaged over a second (`Pumping.felt`, kept by
  `PumpBlockEntity.feel`): fed back raw, a tick's kick from its own change of flow switched it off
  and on every tick. To lift further, put the pump lower.
- The shaft is loaded by the pressure averaged over a second, told after each step
  (`LiquidSteps.pushed`, `PumpBlockEntity.charge`).
- Test pumps through `PumpTest.drive`, which runs the game's loop; setting `displacement` alone
  misses the suction loop and starting from rest.

## Wells (`liquid/Wells`, `sim/flows/Aquifer`)

- Each chunk has a water table (the generator's ground at its middle, not as built, less a depth
  from noise and the biome's wetness) and a 200 m³ store. Drawing it drops the water up to 8 m; it
  refills at recharge × the share missing, so exponentially (`rest` in closed form while unwatched).
  `ConcordData.aquifers` keeps what's missing.
- A well gives by how far it's drawn down: the ground's water seeps into the well's own
  (`PipeGraph.Well.resistance`) at `Aquifer.given`, (1 + 6 × recharge) kg/s a metre × the share of
  the store left. Drawn hard, its water stands under the water around it and the pump feels that
  as lift; an emptying store gives less, down to about what refills it.
- Wells on one chunk share what its ground gives: each well that gave water last second
  (`WellDraws.BUSY`) gets the yield divided by how many did (`Aquifer.seep(…, wells)`), so two wells
  give no more than one. A well nobody draws from costs the others nothing.
- A well head sits over a shaft open straight down (pumps don't block it). Pipe cells in its
  column whose floor is under the well's own water draw from it: the water around it less what
  it's drawn down by (`WellDraws.PULLED`, from what it gave over the last second against the
  ground's resistance; it comes back up 0.1 m a second once drawn less). A wet pipe leaves when
  the water is at its floor, a dry one joins when it stands 0.25 m over its floor (`JOIN`), and
  either rebuilds that network within a second (`WellDraws.wells`, `risen`). The rules (in the
  shaft, wet or dry, drawn down and rising, wells sharing a chunk) are `sim/flows/Shaft`, tested. So a pump can't draw a
  well down past its lowest pipe: drawn harder than the ground gives at that depth it sucks air,
  stops, and starts again as the water comes back. To get more, set the pipe deeper.
- Headings (the owner's design, 2026-12-05; Well Sinking, `sim/flows/Headings`, tested): a tunnel
  dug out from the foot of a well's shaft, from a block under its lowest open cell to two over, out
  to 48 blocks. Each column of it is a metre; one whose floor is under a chunk's water is wet, and
  16 wet metres into a chunk reach all its ground (fewer, that share). The well then draws on each
  chunk reached as on its own: what it gives a metre of drawdown is the sum, each part shared with
  the other wells drawing on that chunk (`BUSY` now lists a well under every chunk it drew from),
  and what it draws comes out of each chunk's store in step with what each gives. The well head
  looks again every 10 s (`Wells.headings`, none unless whoever claims its chunk has the tech; an
  unclaimed well has none) and keeps what it found (`WellBlockEntity`), so a heading into a chunk
  not loaded still counts; a look that meets one keeps the last. Only cells under cover count (not
  open to the sky): a well head sunk in a dug-out floor counted the whole floor as heading, four
  chunks of it. A cave at a well's foot counts as heading. The well screen's Headings row: chunks reached and metres dug (hover: each chunk).
- `Wells.water` asks only the generator, never a chunk or the level's biomes, so the claim map's
  survey can work chunks out on its own thread (`Wells.survey`).
- In a flat world wetness and depth are made up from the seed (farming.md). Its few blocks of ground leave a
  metre or two of water over the lowest pipe (on the bottom of the world), where a well drew dry in
  a second and averaged 0.1 L/s (the owner's find): so that water stands for the 8 m a well works
  in (`Aquifer.scale`, `Wells.Water.scale`): the store's fall is shrunk to fit it and each metre
  drawn down gives as much more. The well screen's "drawn" is in a real well's metres.
- `client/WellScreen`: water depth in the well itself, drawn down, refilling, drawing, shaft, a
  chart. The prospector's pick says how far down the water is.

## Reading it

- The pressure gauge reads pipes (kPa, L/s, % of rating), tanks (m³ of m³, kPa at the foot) and,
  held, channel runs (L of L, cm deep); its popup has a chart.
- The flue view shows liquid pipes: lines coloured by the worse end's pressure against the rating.
  Pressure is written where it's read, not over a pipe's middle (`FlueViewPayload.Joint` from
  `LiquidReadouts.joints`): each joint of pipes, each face of a pump (suction and delivery), a tank's
  foot, an intake. Flow and the rest stay on the pipe.

## Coal gas and tar (2026-12-10)

- Pipes carry coal gas as they do steam (`Fluids.piped(id)`: liquids, steam, coal gas; other gases
  are the flues'). `Fluid.COAL_GAS`: R 777, 2.8 kJ/(kg·K), carrying tar, ammonia and water (raw gas
  off an offtake; a condenser cleans it). `Fluid.TAR`: 1180 kg/m³, 0.05 Pa·s. Water carries ammonia
  as well as salt (a condenser's liquor). A gas network's flows read in kg/h (`LiquidNet.gas`); a
  pump moves none.
- `liquid/PipeFeed`: a block that joins the pipes as a feed of its own says how the flood sees it
  and what it's built as (offtake, heating wall, gas outlet, tar tap; a tar still's pot, worm and
  receivers); each is a `FluidPort`, set each tick by `FluidPorts` (charcoal.md, steam.md). A
  receiver gives its cut at the foot of what it holds (a metre square).

## Barrels (2026-12-10)

- The gasholder (`GasholderBlock(Entity)`, By-product coking; the owner's ask, 2026-12-11): the
  blocks set against each other are one holder (`liquid/Gasholders`, up to 256, remembered until one's
  placed, broken, loaded or unloaded), 1.2 kg of coal gas a block (softened, 2.5 times real), held at
  1.5 kPa whatever it holds, as a bell's weight does: under an offtake's 3 kPa bleeder, so it fills
  before anything's bled. Each block is a feed on any face (`GasholderPorts`), its reservoir held at
  that pressure: a sink while its holder takes, a source while it gives. A feed's link goes one way,
  so the holder turns (and its network's built again): after a second with nothing moving, to giving
  once the main's 100 Pa under it, to taking once it's 100 Pa over. Its gas is spread evenly over its
  blocks (one broken loses its own); `level` (0 to 4) is the gauge strip. Full, it shuts, and the main
  backs up to the bleeder as before. No screen: used, it says what it holds and its flows. Game test:
  `LiquidTests.aGasholderTakesGasFromAMainAndGivesItBack`.
- **A hot gas main wants the wide pipe.** Raw gas at 750 °C is about 0.13 kg/m³: a 50 mm main passes
  about 32 g/s at the bleeder's 3 kPa, a 100 mm one 80 g/s (measured on the test oven, which peaks
  near 90: piped 8.6 kg of 41.5 in ten minutes on 50 mm, 32.8 kg on 100 mm). A pump moves no gas.
- A barrel stand finds the stockpile its container lines once a minute (`Barrels.stockpileOf`, a room
  scan a stockpile) and opens only that one between (`Barrels.store`). A stop valve left open to the
  air pours from either end.
- The barrel stand (`BarrelStandBlock(Entity)`, Plumbing): set against a container (`facing`), a
  feed on its other sides (`FluidPorts`). Filling (`filling`), it takes an empty barrel from the
  store, is a sink of what the pipes carry until the barrel's full, then puts the full one back.
  Emptying, it takes a full barrel (of what it last emptied, else the network's liquid; any only while its pipes carry nothing yet)
  and is a source of it at the foot of what's in it (0.28 m²), then puts the empty back. At most
  4 kg/s filling and 2 emptying (by the barrel's head, so it slows as it empties). The store is the stockpile the container lines (`Barrels.store`: through `Stockpile.insert`
  and `extract`, so filters hold, and what's taken counts as used), else the container on its own.
  It looks to its store once a second, every five while it's waiting on one. A barrel loaded or
  taken off rebuilds its network (emptying, its fluid is the barrel's). The wrench sets its side
  and sneak-used switches; a barrel in hand puts one on; used, it says what it's doing. Broken, it
  drops its barrel with what's in it: a part-filled one keeps its amount in its data
  (`Barrels.stack`, `kgIn`), so it doesn't stack with full ones and is for putting back on a stand by hand. Game test:
  `LiquidTests.aBarrelStandFillsAndEmptiesBarrels`.

## Parcels: what crosses between systems (the owner's rule, 2026-12-11)

- `sim/flows/Parcel` (tested): so much of a fluid with everything true of it (fluid, kg, K, what it
  carries), never changed, with `plus` (mix, all by mass), `part` / `less` (split), `weighing`,
  `carrying`, `stood`. **Anything that takes fluid out of one system or puts it into another passes
  a Parcel, never a bare number**: a crossing that passes kilograms has dropped the temperature and
  the shares (a washing table's water once came out at the outside's temperature). A new property
  of a fluid is a field there.
- The crossings: `LiquidStores.draw` / `drawFresh` give one and `pour` takes one (the node's own via
  `held` / `hold`, also how rain mixes in); a machine's `FluidSlot` holds one (`add`, `take`, `lot`,
  `drain`; it comes to the outside's temperature over ten minutes, `settle`); a pipe run into a slot
  is `LiquidStores.of` the node; a worker's pail is one (`Machine.pour`); the solar still takes one
  and reads its salt; a washing table's run-off is the parcel it took, `carrying` its silt.
- Audited 2026-12-11 (every place fluid is handed over; barrels and drinking left out by the owner):
  - A rebuild keeps what pipes held: each key junction's parcel goes over by its cell with how full
    it was (`LiquidGraphs`: before, only how full; a pipe set down wiped a main's heat and what it
    carried, and a gasholder turning does that every time). A channel run's water is a parcel a cell,
    in a network or loose (`LooseChannels`), and a plot takes a parcel (`takeFromChannel`).
  - A gasholder's blocks each hold a parcel (`Holder.held` / `put` / `take`): it gives back gas as it
    took it, tar and all (it once made raw gas clean), cooling to the air's over ten minutes.
  - A heating wall is fed a parcel and burns all of it but the water. A still's tar is charged as warm
    as it came. A beehive door's water keeps its temperature (warmer water, more of it to quench).
  - A still's worm is a way through (see charcoal.md): its water comes in as a parcel and goes on warmer.
  - Measured: `LiquidTests.aGasholderTakesGasFromAMainAndGivesItBack` feeds gas a fifth tar, and
    reads that share in the holder and in the main after the holder's turned.
- A boiler's feed is a parcel too: what it carries stays in the drum or boils off (steam.md, Scale
  and blowdown). Still dropped, the owner's to decide: a plot ignores what its channel's water carries.
- Not parcels, on purpose: a barrel (an item: a good in a stockpile is at the outside's temperature
  and its liquids carry nothing), drinking (only the kilograms matter), and the sources a network
  holds at a set state (an oven's offtake, a condenser's hotwell and outlet, a trap: the machine's
  own temperature and shares, set each tick).

## A block on the pipes is a port

A block that gives fluid to the pipes or takes it is a `liquid/FluidPort` (and a `PipeFeed`, which
says what the flood sees it as and what the network builds it as). It does one of two things, with
a parcel: it **offers** one (`offers`: the parcel as it leaves, its mass the most there is this
tick, and the pressure it stands at) or it **takes** one (`takes`: the most a second, and the
pressure of its far side if it has one). `liquid/FluidPorts` does the rest in one pass before a
network's step and one after, handing the block the parcel that crossed (`gave`, `took`: none of
it when nothing did, still as the line's fluid stands there). There was a class a machine doing
this (nine, each walking every feed every tick) and the list of them written twice in
`Liquids.step`.

- A new block on the pipes implements the two interfaces and nothing else: no line in
  `LiquidGraphs`, none in `Liquids.step`.
- Not ports: a way through (a condenser's water box, a still's worm, a cylinder: they're built as
  pumps, `CondenserPorts`, `StillPorts`, `EnginePorts`), and a gasholder, which turns itself from
  sink to source (`GasholderPorts`).
- Which way a port faces is as it was built (`PipeFeed.feed`): a source that's asked to take, or
  a sink to give, is shut.

## The parcel is where a fluid's physics is done (the owner's rule, 2026-12-11)

Agreed with the owner: **the parcel is the source of truth for reactions and for what the
simulation conserves.** The rules live in the fluid's data; the parcel enforces them for the state
it's in; a machine says what it does to a parcel and takes what comes back, and never does the sums.

- A parcel is a whole state: fluid, kg, K, **Pa (absolute)**, what it carries. Pressure is a field
  because a gas isn't described without it (the owner's point); a liquid's hardly matters.
- The rules: `sim/flows/Phase` on both fluids of a pair (`Fluid.phase`; water and steam stay two
  fluids, linked): what it boils into, the curve ("water": the steam tables' fit), the heat of
  boiling at one atmosphere, what it carries that goes over with the vapour (`boilsOff`: ammonia; the
  rest stays), and how much stronger the vapour is in that (`volatility`, 10). In `water.json`:
  `boils_into`, `boiling_curve`, `latent`, `boils_off`, `volatility`. `Fluid.of(name)` finds a fluid
  for a parcel (built-in, and what `liquid/Fluids` read).
- The operations, each giving parcels that hold between them the mass, every carried thing and the
  heat that went in (`Parcel.enthalpy`; `ParcelTest.balanced` checks all three for each):
  - `plus`, `part`, `less`: mix and split. Two fluids don't mix: an error (see below).
  - `heated(J)` / `cooled(J)` give a `Change(liquid, vapour)`: a liquid warms to where it boils
    under its pressure and the rest boils it, the vapour taking what boils off; a vapour cools to
    there and condenses, the liquid carrying what it did. Boiled dry, what stays is all that's left.
  - `at(Pa)`: let to another pressure through a valve, nothing done. Hot water let down then
    `heated(0)` flashes by its own heat: there's no flash of its own (the owner's point).
  - `worked(Pa, J)` gives `Worked(left, J)`: a gas let down having done so much work cools by
    exactly that, and never by more than an ideal expansion gives (`expanded(Pa, efficiency)`).
    Steam left colder than it condenses at is wet: `cooled(0)` says how much of it is water.
  - `stood`: left standing (cooling to its surroundings; silt's settling is to move here).
- Heat is counted so it's the same whichever way a state was reached: the heat of boiling at a
  temperature is the one-atmosphere figure less what the liquid's greater heat took getting there
  (Kirchhoff). 2148 kJ/kg at 150 °C against the tables' 2114.
- On it so far: a blowdown valve's flash (`BoilerBlockEntity.blown`), and ammonia from a drum's
  water to its steam (`Drum.vapours`, `steamShares`, the phase's volatility), along the pipes (steam
  carries ammonia), into a condenser's hotwell and a steam trap's water.
  `SteamTests`: 1% in a drum's water gives steam a tenth ammonia; 2% in 50 kg/h of steam is 5 g in the hotwell in 18 s.
- An engine's steam (steam.md): each cylinder's work comes out of what went through it.
- Two fluids don't mix (the owner's call: an error, shown). A line holds the fluid its first tank
  or source named; what its pipes reach of another is left out (`PipeFlood.Found.refused`,
  `LiquidNet.refused`), the pressure gauge aimed at that line says so ("not joined to the tar it
  reaches"), and the log says it once for each. A rule between two fluids in the data could later
  make that a reaction: nothing that calls `plus` would change.
- What a gas carries falling out of it as it cools is a rule of the gas too (`sim/flows/Falls`,
  `Fluid.sheds`; coal gas: tar a fog settling between 400 °C and 30 °C at 300 kJ/kg, water down to
  what the gas holds saturated, by water's own curve and heat, ammonia down with the water).
  `Parcel.shed(K)` gives `Shed(gas, fell, J)`: the gas left, each liquid that fell, the heat given
  up. Cooled again to where it is, nothing more falls; in two steps what falls is what one gives.
- `saturated()` puts a parcel under the pressure it boils at as warm as it is (a pan drying in the
  sun: `heated` then goes all to vapour at its own temperature); `toCondense()` is the heat to
  bring a vapour all down as liquid; `latent()` a kilogram's at its temperature.
- Moved onto it (2026-12-11, each with what changed):
  - The solar still: the pan is a parcel, the sun's heat dries it (`saturated().heated`), the glass
    takes it back (`cooled(toCondense())`). Its rate is unchanged at 15 °C (the sun's heat a
    kilogram is water's at 15 °C, 2431 kJ, was 2260: the recipe's joules a salt count 7.5% more for
    the same salt), a pan at 30 °C gives 1.4% more. New: ammonia in the pan goes over with the
    distillate, silt stays in the pan (both were counted as water), and the distillate keeps its
    own temperature.
  - The tar still's worm: its water's side (`TarStill.worm`). No number changed. Tar's own
    distilling stays `sim/TarStill`'s: its vapour isn't a fluid.
  - The gas cooler (steam.md): `GasCooler` asks `shed` for what falls and the heat. Coal gas's heat
    is the fluid's 2800 J/kgK (the cooler had its own 2500) and water's heat of condensing its own
    at the outlet (2.40 MJ/kg at 30 °C, was a flat 2.44). On 60 g/s at 800 °C and 1.5 kg/s of water:
    three shells 24 → 27 °C out, 161 → 173 kW, liquor 64.6 → 63.2 kg/h, tar the same 23.6 kg/h;
    one shell 114 → 138 °C out, tar 18.3 → 16.7 kg/h.
  - The boiler's drum, the condenser and the pipes' walls: `Boiler.latent` is the phase's (was
    Watson's rule), so steam leaving a drum takes exactly what a parcel of it holds (`BoilerTest`).
    At 150 °C a kilogram of steam costs 2148 kJ where it cost 2090 (2.8% less steam from the same
    fire; the tables say 2114), and gives the same back condensing. The drum still finds its own
    temperature from its mass and heat (`settle`): that's a vessel's sum, by the phase's rules.
- An intake's water comes in as warm as it stands there (`PipeGraph.Intake.kelvin`, held on its node; it was read and never used, so it came in at the network's own).
- Not built: `react` (no two fluids have a rule between them yet). Solids stay items.

## Silt (2026-12-11)

- Water carries silt as it does salt and ammonia (`Fluid.WATER`, `water.json`; rules in
  `sim/flows/Silt`, tested): a washing table's tailings are 5% of it. Water with more than 0.5% isn't
  fresh (`LiquidStores.clean`): nobody drinks it, and no machine's slot or pail takes it. In a tank it
  settles out, falling to 1/e every two minutes (`LiquidStores.settle`, each second; softened from
  hours); in pipes it stays. So a sump its water waits in gives clean water back. Tanks saved before
  have two shares, read as no silt: no fresh world.

## Fluids in JEI (2026-12-11)

- `compat/jei/FluidIngredient`: every fluid in `Fluids` (liquids, then gases) is a JEI ingredient of
  its own type, drawn as a square of `FluidTray.colour` (a gas as a loose cloud). Its tooltip is its name and
  formula; the rest is on its page. A new fluid
  wants a colour in `FluidTray.colour`, a name, and a formula. What a fluid carries that's neither a
  fluid nor an item (ammonia, silt, smoke) is listed the same way, drawn as grains.
- **Substance pages** (`compat/jei/SubstanceCategory`, the owner's layout): clicking a fluid, a
  carried thing, a mineral or anything with a formula opens its page: name and formula, what it's
  like (a fluid's figures; the deposit families a mineral is found in), then up to five rows of
  slots to click through (carries, carried in, boils or distils to, used at, and a row a machine
  for what an item is made into and from, out of `Processes.all()`). A fuel of the fuel table (`Fuels.listed`: every
  one gets a page) adds its heat and what lights it as lines, and rows for what it holds (water, volatiles, sulphur), leaves (ash) and burns in (air), each slot with its share beside it: nothing a page names goes unlinked (the owner's rule), so "volatiles" and "wood gas" are entries of their own, and so is each deposit family (`FluidIngredient.family`: its page has its minerals, depth, size and shape; a mineral's page has a Found in row of them). A row's slots are inputs to JEI, so asking a thing's uses brings every page that names it. A mineral not yet read shows
  only itself. Recipes and families are the server's data, so the rows are there in single player
  only until they're sent to clients. Machines' own recipe pages aren't in JEI yet.
- **What's an entry, and states** (agreed with the owner, 2026-12-11, so the pages stay consistent):
  an entry is something a pipe or tank can hold, or a substance with a formula. A vapour is an entry
  only if it's piped by itself: steam is, so water and steam are two entries joined by "Boils to" /
  "Condenses to" (with the temperature at 1 atm); tar's and the oils' vapours aren't, so they have
  none. What a stream carries is named for what it is, never its state (a gas carries "water", not
  steam): a page's temperatures say what state it's in. And a mixture has no
  name of its own (no "liquor", "raw gas", "tailings", "brine" in anything the player reads): it's
  the fluid and what it carries, "water with ammonia", "Water, 3.5% salt". Carrying is mixing, never
  a reaction: reactions happen in machines, not pipes.
- **Formulas** (`sim/Formulas`, tested): fluids, things carried (silt is ground gangue, SiO₂), and
  items by id (minerals, a few made things and vanilla metals). `mixed` joins a fluid's with what it
  carries ("H₂O + NaCl"). Items show theirs in yellow under the name (`ConcordClient.onItemTooltip`),
  a mineral's only once the colony has read it in full (`ClientState.formulaRead`; the tests' world
  starts with every mineral read). A mixture (tar, the oils, coals, rocks, silt) gets its chief part
  and a "?" for the rest, as GregTech does. Fluid trays' tooltips open with the formula
  (`FluidTray.formula`), a tank's with what it's carrying on the end.

## The solar still (2026-12-11)

- `SolarStillBlock(Entity)`, Plumbing; rules in `sim/flows/SolarStill` (tested). A square metre of pan
  under glass, a second at a time: it tops its pan (20 L) up from the water tanks against its four
  sides, salt and all (`LiquidStores.draw`, any salt: a parcel); the sun moves water from the pan to its distillate
  (it keeps 10 L; pan and distillate are parcels and the parcel does the sums, see the parcel's physics above); the distillate runs into the tank under it (`LiquidStores.pour`, which thins
  what that tank carries). No pipes join it: tanks beside and under it do the plumbing.
- It gives 2 L a game hour at noon in a temperate place, by the sun's height (a sine over the day),
  the place's warmth (half in the cold to 1.75 in a desert) and the sky: a fifth under rain, nothing
  by night or with no sky over it (`canSeeSky`: glass passes). About 15 L a day, softened about
  three times over a real still.
- The salt stays in the pan. Past what the brine holds (0.36 kg a kg of water) it crusts out, and each
  kilogram of crust is a salt item (`concord:salt`), up to 64; full and still crusting, it stops
  ("crusted up") until the salt's taken. Sea water (3.5%) leaves a salt about every 28 L.
- No screen. Used, it hands over its salt and says how it's doing (pan, % salt, L/h or why not).
- As a workshop's machine (`solar_salt.json`: no inputs, a salt for 62.3 MJ of heat, its `drive()` the
  latent heat of what it's giving) its workers haul the salt; the workshop wants a glass roof. The
  workshop's map doesn't show the water it takes (it isn't the workshop's fresh water).
- The salt tank and the fresh tank mustn't touch: tanks set against each other are one vessel.
- Game test: `LiquidTests.aSolarStillGivesFreshWaterFromSeaWater`.

## Known gaps

- A drained store takes real-world days to refill at these numbers.
- A pipe's burst can pick no block when the over-pressure sits beside a pump, tank or port.
- A boiler's feed and steam valves are feeds whose reservoir is held at the drum's pressure each tick
  (`FluidPorts`; steam.md).
- Steam networks share these pipes (steam.md: gas junctions, walls condensing).
- Fluid slots in machines are `block/FluidSlot` (workshops.md): the kneading trough's and the washing
  table's water, from tanks or piped (`FluidPorts`; game test `LiquidTests.aKneadingTroughFillsFromAPipe`). Rain doesn't fill channels, and an open tank loses nothing to the sun.

## Discussed but not built

- Pipes of truly any bore and wall, set at a draw bench or pipe mill (a ladder of bores a material is
  built: above). A free bore can't be a block state (pipes are already ~3200 states), so each pipe
  would keep its bore and wall in a block entity, with a model that reads its width from it (NeoForge
  `ModelData`); different pipes no longer stack. Judged to buy little over the ladder.
- The works behind the pipe metals (the owner, 2026-12-11: "backfill their processing later"): coke to a
  blast furnace for pig iron, a cupola to cast it, puddling for wrought iron; galena roasted and
  reduced for lead (silver with it); copper by its ore: malachite reduces straight to metal, chalcopyrite
  wants roasting, matte and blister copper, then fire refining, and all of it ends as the one refined
  copper. Whether vanilla's iron and copper ingots stay as stand-ins is the owner's to say.
