# Steam: boilers and engines

Package `steam` (game) over `sim/flows/Boiler` and `sim/flows/BoilerShape` (pure, tested). Tech:
Steam (after Pumps and Fire). The owner's design, 2026-12-05: multiblocks with a small controller
and the player's own shape; explosions are in, and the safety valve and fusible plug are both
optional protection. Numbers are placeholders.

## The boiler's shape (`BoilerShape`)

- A sealed vessel of any shape (the owner's call, 2026-12-05: whole like a GTNH multiblock, but no
  fixed blueprint). The shell is the front (`BoilerBlock`, the controller) and every block of
  boiler plate joined to it face to face, within 8 of it on each axis: plain plate
  (`boiler_shell`), feed valves (`boiler_feed`), steam valves (`steam_valve`), safety valves
  (`safety_valve`).
- The drum is the hollow the shell seals: each space beside the shell is flooded through anything
  but plate, and a flood that reaches the shell's bounds has got out. Up to 32 m³ (blocks) of
  hollow; more than one sealed pocket counts together.
- Fatal (not a boiler): no sealed hollow ("not_sealed": a hole anywhere, or solid plate), anything
  solid inside ("filled": air and things with no collision are room), over 32 m³ ("too_big"),
  the shell touching another front ("shared"), more than 200 plate to look over. Warnings: no feed,
  no steam valve, no safety valve; the screen adds no fire, fires out, no plug, low water.
- Found again when a shell block or a front within reach is set down or broken
  (`Boilers.changed`), and every 10 s whatever happened (so something put inside shows within
  10 s). `Boilers` keeps which front each shell block belongs to (`owner`), for valves and flues.
  An unformed boiler keeps what its drum holds.

## The drum (`sim/flows/Boiler`)

- One lump of water and steam at one temperature, kept as mass (kg) and heat (J over 0 °C water,
  the shell's iron with it: 40 kJ/K a block), so nothing is lost or made crossing 100 °C.
  Temperature, steam and pressure are worked out from those (`Drum.settle`).
- Under 100 °C it only warms (the steam room is air at the outside's pressure, gauge 0). At 100 °C
  heat drives the air out with steam; past it the water boils on the saturation curve (Antoine with
  NIST's constants: 476 kPa at 150 °C against IAPWS-IF97's 476.2), so its temperature says its
  pressure. Latent heat is water's phase's (`Phase.latent`, 2257 kJ/kg at 100 °C; liquids.md), the
  same a parcel of steam counts, so what a drum puts into steam a condenser gets back out of it.
- Each block of hollow is 1 m³ of room, each block of plate 40 kJ/K of iron (11 mm wrought iron, 85 kg a m²); water fills the
  hollow's layers bottom up (`Boiler.level`).
- Steam drawn leaves with its heat (so holding a draw steady takes its latent heat back, not more).
  Feed water brings its own heat and is mixed in.
- Safety valve: 100 to 600 kPa in 50 kPa steps (starts at 300; the wrench, sneaking: use up, hit
  down). It lets go what puts the drum over its setting (the plume and hiss); with several, the
  lowest counts. The feed pump relieves at 400 kPa, so a valve set past that starves its own feed.
- The crown: the fusible plug sits 0.1 m over the highest heated plate (a floor plate: over the
  hollow's floor; a wall plate: over its top). A plate under the hollow is wet with any water on
  it, one in a wall by the water up its side, one in the roof only when it's full. Heat onto plate above the
  water goes into the crown plate (20 kJ/K, losing 100 W/K to the steam) instead of the water.
  The heat network weighs it against the water's temperature, so it takes only (fire − crown) /
  (fire − water) of that, the rest going along the plate into the water: it never passes the fire.
  A fusible plug (an item used on the front; tin, 232 °C) melts when the crown passes that: the
  drum vents to the outside's pressure and every firebox against the shell is doused (out, and
  its grate too wet to light for 5 minutes). Fit a new plug.
- Bursting: past 700 kPa cold plate, less as the crown heats (all of it to 250 °C, a fifth by
  500 °C): so no safety valve, or a dry crown with no plug under a hard fire. It explodes from the
  drum's middle with power 4 + 2·log₁₀(stored J / 10 MJ), 2 to 8 (TNT is 4), stored being the heat
  past boiling at the outside's pressure.

## Scale and blowdown (the owner's yes, 2026-12-11)

- Scale keeps a flue's heat out too: a flue against the shell passes by the same share as the fire's plate (`Flues`, `BOILER_U` × the scale's).
- One fact for anything a liquid carries: does it go off with the vapour or stay (`Fluid.boilsOff`,
  from its `Phase`'s data: ammonia goes; salt, silt and anything not named stay). Every evaporator
  asks that, so there's no rule a chemical.
- The drum keeps what stays (`Drum.carried`, kg each in the order of water's carried things; saved):
  a feed valve takes a parcel (`BoilerBlockEntity.fed`), its water into the drum's mass and what it
  carries into that. Steam leaves it, so the water gets stronger (`Drum.fouling`, a share of the
  water with it). What boils off is kept apart (`Drum.vapours`) and leaves with the steam, which is ten
  times as strong in it as the water (`steamShares`; liquids.md, the parcel's physics): out of a steam
  valve into the pipes, or to the air by the safety valve.
- Scale (`Boiler.scale`, softened): nothing to 5%, then less of a fire's heat crosses the plate, down
  to half at 25%. It's the shell's contact with what touches it (`HeatBody.contact`), so the fire
  stays hotter and its heat goes up the flue: nothing's lost from the sums. Never a burst. Sea water
  (3.5%) tells once a third has boiled away. Not scaled yet: flues against the shell.
- The blowdown valve (`BlowdownValveBlock`, plate; optional, Steam tech; the wrench opens and shuts
  it): open and under the water (`wet`) it's a source of water in the pipes (`BoilerPorts`), up to
  0.5 kg/s at the drum's pressure there, into a pipe or over the ground. What leaves is no hotter
  than the boil: the share that flashes (the parcel's own sum, a tenth at 150 °C) is gone as steam, and the
  water carries the drum's solids, stronger for it. The drum loses that water, its heat and its share
  of what it carries (`Drum.blow`).
- Seen: the screen's water gauge names what it carries (its formula, and a line each from 0.05%),
  and "Scaling up" is among its problems. Measured: `SteamTests.aBlowdownValveLetsABoilersSaltOut`
  (300 kg at 150 °C with 30 kg of salt: 9.6 kg out in 20 s at 94 °C and 9.3% salt).

## In the world

- Heat: the front is one `HeatBody` over its whole shell (`cells()`), held at the drum's
  temperature (`held()`: a fixed node in Heat's network). Bodies touching any shell block exchange
  heat with it, a link for each face shared, so a firebox under two plates gives through both.
  What came in each block and what it lost is told to `took()`; then `heated()` steps the drum.
  The shell is lagged: 0.5 W/K for each face open to the outside air (not to the hollow).
- Flues against the shell: kept as nodes of their own (`FlueGraph.build(…, kept)`), their walls
  giving heat to the drum's water at 25 W/m²K instead of to the room (Lancashire boilers ran their
  flues round the shell). A boiler's shape changing rebuilds the flues beside it.
- Feed valves and steam valves are feeds in the liquid networks (`BoilerPortBlockEntity`,
  `liquid/BoilerPorts`): a reservoir standing for the drum, held each tick at the pressure at the
  valve (the drum's and the water over it), so no rebuild as the pressure changes. A feed valve is
  a check valve into it, its float shut at 75% of the shell's height (counting the water fed since the
  drum's last step); a steam valve is a source of steam at the drum's temperature, open while there's
  pressure. Valves have no cap of their own: they pass what the pressure across them and the pipes on
  them let through (the owner's call; it was 2 kg/s, and filling took minutes), but a steam valve
  never more a tick than the drum still holds (`drawable`), as the drum steps once a second.
- Coal kindles easily, so a firebox cooled by a boiler keeps burning; anthracite can go out.
- Screen (`client/BoilerScreen`, `BoilerView`, `HeatReadingPayload.BOILER`): pressure and
  temperature, safety valve, heat in, steam out, feed, shell and plug, the worst problem (hover:
  all), a chart of pressure and steam, and a `FluidTray`: water marked at the crown, steam in kPa
  against the safety valve's setting.

## Steam in pipes (slice 3)

- Steam is a built-in fluid (`Fluid.STEAM`: an ideal gas, R 461.5, about 2 kJ/(kg·K)) carried by
  the ordinary pipes: a network a steam valve anchors is a steam network (`LiquidGraphs` builds
  liquids and steam; other gases go in flues). No tanks join one (an empty tank would join
  anything), nor intakes, wells or channels. Its junctions are gas (`FluidNetwork`'s ideal gas),
  so its pressure follows the steam in it; pipes still burst at their rating.
- Walls (`sim/flows/SteamWall`, tested; `liquid/SteamWalls` each tick before the step): a bare iron
  pipe loses 12 W/m²K to still air (about 300 W a metre of 50 mm at 165 °C, as the old tables for
  bare mains). Superheated steam only cools; at its boiling point what the wall takes condenses it
  away (the traps drain the water: it's lost), about half a kg an hour a metre. Each node gets half
  of each pipe's outside at its ends; once a second the heat warms the rooms the pipes are in.
- An open end blows steam (cloud particles) and a burst steam pipe roars. Readings: kPa, kg/h and
  °C (the gauge's line and popup).
- What uses it: engines' cylinders, open ends, and the creative pipe sink (which takes any fluid). The pipe source (`liquid_source`) gives steam up to 400 °C.

## Engines (slice 5)

Tech: Steam Engines (after Steam and Gearing). Pure: `sim/kinetics/SteamEngine` (the cylinder's
sums) and `sim/kinetics/EngineShape` (which blocks make one), both tested; game: `steam/Engines`
(per level, its own `TickSchedule` step after the liquids and before the power), `liquid/EnginePorts`.

- The shape (the owner's yes, 2026-12-05): one to four engine beds in a row along the shaft (beds of
  one axis), each with one cylinder, standing on it, or lying beyond a crosshead guide across the
  shaft (bed, guide, cylinder: the mill engine). Sizes mix. A flywheel at either end of the row and a
  governor on any cylinder are optional (a warning each); a bed with no cylinder, or five in a row,
  isn't an engine. The first bed along the axis is the lead: it carries the drive and opens the screen.
- Cylinders: double-acting, small 150 × 300 mm, large 200 × 400 mm. Mean effective pressure from
  the indicator diagram, `p₁·c·(1 + ln 1/c) − p_back` times 0.8 (Rankine's diagram factor), against
  the pressure at its exhaust. At 600 kPa and ⅓ cutoff: about 490 N·m
  small, 1150 large, some 15 kg of steam a kWh. Cutoff (sneak-wrench) ¼ to ¾: earlier saves steam,
  later gives more torque.
- The work comes out of the steam (2026-12-11; it took none before, so a shaft's energy came from
  nowhere): each tick a cylinder's last tick of steam is a parcel, `worked` down to its exhaust's
  pressure by what its strokes took (mean torque × speed), then `cooled(0)` (`EnginePorts`). What
  leaves is steam at the boil for that pressure, and the rest water: the heat and the water come off
  its exhaust's node with the walls' own (`LiquidNet.exhausts`, `SteamWalls`), the water counted
  with what the walls condense, so a trap on the exhaust drains it. Measured (`SteamTests`, two
  small cylinders spinning a flywheel up on 600 kPa at 170 °C): out at 100 °C, 7% of it water.
- The crank: each cylinder's torque goes with |sin θ| (nothing at the dead centres), cylinders set
  π/n apart. The engine keeps its crank angle, so one cylinder with no flywheel surges and can stop
  dead; two or more start by themselves.
- At speed (the owner's yes, 2026-12-05): what's let in is the pipe's pressure through the governor's
  throttle (wide open below the last quarter of its setting, 60 to 240 rpm, sneak-wrench; it drops
  the pressure toward the air's), then wire-drawn by the ports, 1/(1 + n/400 rpm). Steam a second
  rises with speed and levels off (twice 300 rpm takes 1.4 times the steam); the push a turn falls.
  Each cylinder also loses 3 N·m per rad/s (a large one by its swept volume): about a tenth of its
  push at 120 rpm, and what stops an ungoverned engine with nothing on it at some 450 rpm (a real one
  ran away). Governed, it holds a few percent under its setting and droops a little under load.
  Throttling wastes steam (kg/kWh rises), as it did. The first version took steam that fell with
  speed past half an ungoverned engine's free speed, which no engine's did.
- Each tick the lead's part is the push at the crank's angle put in as a line touching its curve at
  the speed now (drive = push − slope·ω, drag = −slope + the losses), so the network steps it
  implicitly. Steam taken is the cutoff's share of the swept volume at what's let in, two strokes a turn.
- The valve chest (the owner's yes): steam in on one face across the bore (`inlet`, the wrench turns
  it; picked again, inlet and exhaust swap), out of the opposite face. In the pipes a cylinder is
  built as a pump is (`LiquidGraphs.ports`): two small volumes, a one-way displacement link between
  them set each tick to what its strokes want. An exhaust with nothing on it pours into the air
  (puffs at each stroke's end); a pipe open toward it takes the exhaust on, and its pressure is the
  engine's back pressure. Shut in, the exhaust fills to the inlet's pressure and the push goes
  ("exhaust choked" on the screen). The link's stiffness is a pump's × 1000: at a pump's, 600 kPa
  slipped 0.1 kg/s past it, four times what the engine wanted. Starved, it takes what comes and
  the pressure at its inlet falls, and so does its push.
- Beds: 4 kg·m², 8000 N·m, 15 N·m friction each (packing, slides). The flywheel
  (`power/FlywheelBlock`): 800 kg·m², 8000 N·m, fills the 3 × 3 in its plane (`KineticBlock.wide`)
  but meshes with nothing.
- The screen (`client/EngineScreen`, `EngineView`, the approved mock-up): speed against the governor,
  power and torque (hover: each cylinder's), steam in and kg/h, cutoff and kg/kWh, flywheel; the
  worst problem (hover: all); a chart of speed and power.
- Game test: `SteamTests.anEngineOnSteamSpinsUpToItsGovernor`.

## Condensers and steam traps (slice 6, the owner's design, 2026-12-05)

- A surface condenser: one to four `condenser` shells in a row along their axis, a
  `condenser_water_box` on an end (or both), `hotwell`s under any shell (`sim/flows/CondenserShape`,
  tested; `steam/Condensers` finds them, keeps each one's state in its lead shell's block entity, and
  steps it every tick after the engines, `TickSchedule` "condensers"). Tech: Condensing (after steam
  engines and pumps). Exhaust steam piped to a shell condenses on its tubes; cooling water runs in one
  face of the water box and out of the opposite one (the wrench turns them, across the shell's
  axis; placed, in underneath and out on top); the condensate falls to the hotwell.
- The model (`sim/flows/Condenser`, tested): each shell block 4 m² of tubes at U 1500 W/m²K; the
  water takes Q = ε·ṁc·(T_steam − T_in), ε = 1 − e^(−UA/ṁc), the steam that over its latent heat.
  The shell's pressure is stepped implicitly on its steam (0.6 m³ a shell): what comes in, less what
  condenses and what its relief valve lets go past 5 kPa over the outside (venting: puffs off the
  top). 5 kPa of air is always in it, so the best vacuum is the water's boiling pressure and that
  (about 95 kPa on 15 °C water). On 0.5 kg/s at 15 °C a small engine's 50 kg/h holds about 90 kPa of
  vacuum and warms the water some 15 K; a tenth the water, a poor vacuum.
- What the engine gets: `Engines` takes the exhaust's pressure as it is, down to 2 kPa absolute (it
  was floored at the air's). At 600 kPa and ⅓ cutoff that's about 30% more torque for the steam.
- The hotwell holds 200 kg before the water rises over the tubes; past that they drown (a shell's
  500 kg drowns it all), so a hotwell nothing empties slowly loses the vacuum. Its water comes out
  only as a pump draws it, against the shell's vacuum and near boiling: pump suction now goes by
  NPSH (liquids.md): the margin over boiling at the hotwell is only the shell's 5 kPa of air, so a
  pump draws nothing within 1.7 m under it and all it can from 3.7 m (the extraction pump's pit).
- In the pipes (`liquid/CondenserPorts`): a shell is a sink of steam held each tick at the shell's
  pressure; a hotwell a source of water held at the pressure at its foot and its water's temperature,
  given no more than it holds; a water box is built as a pump is (`LiquidGraphs.ports`, a one-way
  100 mm link for its tubes), and the steam's heat goes into its outlet node.
- Steam traps (`steam_trap`): set against a steam main (the wrench turns that side), they give the
  water its walls condense (`SteamWalls`, `LiquidNet.condensing`) as water at 99 °C into the pipes
  on their other faces, shared by every trap on the main. Without one it's lost, as before. A feed
  joined on some faces only is `PipeFlood.At.feed(fluid, sides)`.
- The screen (`client/CondenserScreen`, `CondenserView`, `HeatReadingPayload.CONDENSER`, the
  approved mock-up): vacuum and steam in, hotwell °C (hover: the water it holds) and condensed,
  cooling water in and out and its flow; the worst problem (hover: all); a chart of vacuum and
  condensed.
- Game test: `SteamTests.aCondenserPullsAVacuumAndCondensesTheSteam`.

## Cooling coal gas (the by-product oven, 2026-12-10)

- The same condenser cools a by-product oven's raw gas (charcoal.md): coal gas piped to a shell
  puts it in gas mode (`Condensers.Unit.gas`: gas within two minutes, or some still held), which
  steps `sim/flows/GasCooler` (tested) instead of the vacuum. Counterflow at U 80 W/m²K over the
  shell's 4 m², the outlet temperature where the heat the gas gives up (its own, the water's and
  tar's latent) is what the tubes pass at the log-mean difference. What falls and the heat it gives
  up are the gas parcel's sums by coal gas's own rules (`Parcel.shed`, `Falls`; liquids.md): tar
  between 400 °C and 30 °C; water down to what the gas holds saturated; ammonia with the water (the
  liquor). On 60 g/s at 800 °C and 1.5 kg/s of water, one shell leaves it at 138 °C, three at 27 °C.
  The gas it holds is mixed with what comes (it took the new gas's temperature and shares whole),
  and all that falls is kept (it was cut off at the hotwells' brim; drowned tubes cool nothing, so
  it stops by itself).
  Its water takes no more than brings it to the boil: short of water the gas goes on hot (the
  water used to leave at 600 °C).
- No vacuum: the gas it holds over the outside (`State.gas`, 0.6 m³ a shell) is its pressure, and
  its relief valve lets go past 5 kPa (an offtake stops pushing at 3 kPa, so it flares first).
  The valve never takes the shell below where it shuts (`Condenser.relieved`). It used to let go
  the flow at the pressure before for the whole tick: a tick's slug of an oven's first, steamy gas
  (9 g at 1,100 K is 13 kPa in one shell) emptied the shell to the outside's pressure every tick,
  the main met no pressure and ran at 190 g/s out through the valve, tar and all, for the minute
  the charge dried. Whether a cooler fell into that or held its 2 to 3 kPa hung on the tick it was
  built on: the coal to pitch test gave 589 s and 2.08 kg of tar on sixteen ticks of the second,
  539 s and 1.42 kg on four. Now 538 s and 1.42 kg on all twenty.
- `gas_outlet` (`steam/GasOutletBlock`): set against a shell (the wrench turns that side), the clean
  gas out into pipes on its other faces at the shell's pressure, no push of its own. Nothing taking
  it is a problem ("gas_held").
- The hotwells take the tar and the liquor: the liquor is water carrying ammonia (`Fluid.WATER`'s
  second share) drawn as before; a `tar_tap` (`steam/TarTapBlock`) under a hotwell lets the tar out
  into pipes on its other faces (a cell can be in only one network, so tar and liquor can't share a
  block). Tar and liquor together drown the tubes past what the hotwells hold.
- The screen in gas mode: Gas in, Gas out (hover: what it still carries), Hotwells (tar and liquor
  held; hover: per hour), Cooling water; the chart gas out °C and tar and liquor kg/h.

## Still to come

- Lagging for pipes; compounding a small cylinder into a large one; reversing gear.
