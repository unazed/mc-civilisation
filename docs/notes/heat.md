# Heat and gas

Packages `heat` (game) over `sim/flows` (pure, tested). Realistic, like kinetics; the owner's
calls throughout. One solver idea for heat, gas and liquids, the circuit analogy: pressure or
temperature is the voltage, flow (kg/s) or heat (W) the current, pipes and walls resistors, vessels
and bodies capacitors, pumps and fires sources. Liquids are in liquids.md. Numbers are placeholders.

## The solvers (`sim/flows`)

- `FluidNetwork`: one fluid a network. Junctions (closed volumes: gas by the ideal gas law, liquid
  by its bulk modulus), open tanks (with an area), fixed nodes (the outside pressure plus a gauge).
  Pipes have Darcy–Weisbach friction (`Friction`: laminar, Swamee–Jain, a blend), momentum, the
  upstream node's weight between their ends, valves, minor losses, a pump's boost, a linear
  resistance (`resistance`), a positive-displacement pump (`displacement`), and can be one-way.
  Heat and whatever the fluid carries (smoke, salt) move with it. Steps are implicit, friction
  linearised and refined twice; masses are carried exactly. Solved by `Spd` (conjugate gradients).
- A one-way pipe pushing backwards is shut inside the solve (and gets another round if it shuts in
  the last one), never zeroed afterwards: zeroing left the node behind it at −1 MPa.
- A gas step is solved by energy, not mass: each pipe's flow is weighed by the temperature it's
  carried at (`leaving`, the sender's as it'll leave; into a node held at a temperature, a fire, by
  that), so hot gas let into a small cold volume reads the pressure that pushes it and no more
  (weighed by mass with the warming a round late, a 5 kPa source read 4.5 MPa: charcoal.md). A node's
  final temperature is its solved energy over its new mass, kept between the coolest and hottest of
  what it held and took in. `leftAt(pipe)` is the temperature a pipe's flow left at, for the flue's
  heat bookkeeping. That keeping-between makes or loses heat when it bites: `trimmed()` counts it, and it's under a
  part in a million of what a gas main holds through its outlet opening (`GasMainTest`), nothing in a
  closed ring sloshing (`GasHeatTest`).
- A network's step keeps its working arrays (`ds`, `is`, `bs`, the one `Spd`): 200 kB a tick of
  garbage otherwise, and a collection is a 10 to 30 ms tick.
- `ThermalNetwork`: bodies, fixed temperatures, conductances; implicit. Nothing goes under 1 K
  (`FLOOR`): heat taken at a set rate stops at what the body has.
- `Fluid`: water, air, flue gas, more from data; a fluid lists what it carries. SI units, a block
  is 1 m.
- `FlueGraph` and `PipeGraph` turn block cells into a network: runs collapse into one pipe between
  key cells. A flue network's gas is `Fluid.FLUE` (air's R, 1200 J/(kg·K)): it weighs as the outside
  air does at a temperature, and a gas in a pipe is weighed by its temperature alone (at the ground's
  pressure, as the outside air is), so a cold flue draws nothing and only heat makes a draught. Specific heats come from the network's fluid, never a
  number in `Flues`.
- `FlueGraph.Built` also holds the pure half of a flue's second, which `Flues` and the tests both
  run: `fire` (hold the node, add the burnt fuel), `walls` (the pipe walls' loss), `step`, and
  `given`: the heat the fire gave its gas, which is everything that came into its node colder than
  the fire (grate air, air through the door's gaps, gas pushed back down the flue, the fuel's own mass).

## Heat in the game (`heat/Heat`)

- **`heatIn()` is asked once a body a second** (`Heat.step` keeps it for the readout): ovens, kilns
  and heating walls do their second's work in it.
- Once a second a `ThermalNetwork` is built from every loaded `HeatBody`, the rooms they stand in
  (capacity from cells and lining, walls from the lining's U values) and the outside air (by biome,
  25 × its temperature − 5 °C). Touching bodies exchange 150 W/K.
- A room is two bodies (`Heat.roomNodes`; the owner's yes, 2026-12-27): its air, which a fire warms in minutes, and its walls'
  inner skin (100 kJ/K a block), which the air warms over hours (8 W/K a block) and which keeps it warm after. The walls' U values
  are from air to outside, so where a room settles is what it was. As one body, 100 kW for a minute warmed a small room 0.06 °C.
  Measured in 5 × 5 × 3: 10 kW is 6 °C in 100 s (planks); a firebox of planks takes stone to about 50 °C under a flue, 130 without one. Nothing minds a hot room yet.
- A room's temperature is kept by its key. A warm room nothing heats any more (no body, nothing from
  a flue) still cools through its walls, and is dropped within 0.05 K of outside, or at once if
  it's been opened up; unloaded, it waits. Rooms, their smoke and their warmth belong to one level:
  each level's second only touches its own.
- Which room a place is in (`Heat.room`) is asked a lot (every flue node and vent, every second), so
  answers are kept: a room for 5 s, outdoors for 30 to 40 s (spread by place; finding no room is the
  dear answer, a flood to `maxRoomVolume` from each face). An open cell of a room scanned in the last
  5 s is in that room without a scan. Stale answers are swept every 10 s. So walling in a firebox or
  a flue outdoors takes up to 40 s to count as a room.
- Fuels are data (`data/concord/concord/fuel/*.json`, by item or tag: MJ/kg, kg an item, moisture,
  volatiles, ash, sulphur, air a kg, ignition; `sim/flows/Fuel`, `settlement/Fuels`). Anything
  without data comes from its vanilla burn time: 28 MJ for a coal's 1600 ticks is what it gives as
  it is (`effective()`), its dry value worked back through 10% moisture. Air sets how fast a fuel
  burns, so burn time follows the draught; a grate needs 50% more air than the burning itself
  takes (`Fuel.EXCESS_AIR`), which goes up the flue with the rest and cools the gas.
- The firebox (`FireboxBlock`, after Baking): its grate is a square metre (the owner's call, 2026-12-06); fuel and ash slots; 60 g/s of air on its own (40 to burn with, 20 excess: about 15 kg of coal an hour), less what
  ash chokes (2 kg chokes it, 90% at most); kindles from its own fire or what kindles easily; heats
  what touches it. Ash (`concord:ash`) is raked out with a shovel, its screen's Rake button (its own machine only) or by a workshop worker.
  It's hot inside and cooler outside: an inside body joined through the lining (40 W/K) to
  a shell that loses to the room by convection and radiation (`Heat.shellLoss`). It's firebrick: past 1300 °C it
  cracks, whole to broken in a minute; a brick mends a quarter. Its recipe `burning.json` is a
  BURN effort.
- Grates (`block/Grates`, the owner's call 2026-12-05): fireboxes face to face in a layer are one
  grate. Its lead (the lowest position) keeps the bed, the ash, the fuel and ash slots and whether
  it's lit; any of them opens the lead's screen, raking any rakes the lead, and a workshop counts the
  grate as one machine (`Workshops.machines`). Each block burns its share of the bed with its own
  air and heats what it touches, so a 3 × 3 grate burns about 9× one firebox. A grate lights when any
  block is hot enough and goes out when all are well below. Ash chokes by area (2 kg a block), the
  stock workers keep is 16 a block (64 at most), and a joined firebox hands its own fuel and ash to
  the lead. A flue off any block draws for all of it: `Flues` gives that block's node its share of
  the grate's smoke (`flueFuel`) through its share of the grate's area (`flueGrate`; the loss goes as
  1/area²), and every block takes an equal share of the air drawn. Blowers on any of its doors push the flue's
  grate together, their push averaged over the grate's area (`grateBlown`). Found by flooding when asked,
  kept per level until a firebox comes or goes.
  Drawn as one box: the block keeps a joined flag per side (`FireboxBlock.NORTH`…, set by
  `updateShape`, caught up each second by the block entity), and its multipart model
  (`tools/models/firebox_models.py`) leaves joined sides out and takes each face's edge strips from
  the edged or plain texture. Diagonal flags (`NE`…, set in `joined`; a firebox placed or broken
  tells its diagonals, which `updateShape` doesn't) turn the ring round an L-shaped grate's inside corner.
- Where the numbers sit (retuned 2026-12-06 to a square metre of grate burning as one did, 10 to 20
  lb of coal a square foot an hour under a natural draught (Kent's Mechanical Engineers' Handbook);
  planks, outdoors at 15 °C, measured by `gametest/HeatTests` at their hottest after about a quarter
  of an hour): a bare firebox 1000 °C (24 kg of planks an hour), under 5 m of medium flue 1060 °C at
  10 Pa (40 kg an hour; the door's gaps let a little cold air past the fire), a capped chimney 620 °C. The flue's bore is what holds a fire back now:
  5 m of 0.2 m draws about 0.12 kg/s of air at 900 K, 0.4 m under twice that (the grate's loss
  takes over), and a good
  chimney's 100 Pa through the grate alone about 0.3 kg/s (some 70 kg of coal an hour, 500 kW). A
  fire with nothing to heat runs towards what its gas carries off (flue gas 1200 J/kg·K, the fuel's
  own mass in it): about 1390 °C for coal in a temperate biome, 1370 planks, 1430 anthracite. Blowing
  doesn't raise that (its air and its heat grow together), only closes on it, so the firebrick is
  softened to 1300 °C: only coal drawn or blown very hard cracks it. Ash chokes at 25 kg a block
  (a quarter choked after some 1.5 hours of coal under a good chimney). A room loses heat with the air
  it changes as well as through its walls (`roomLoss`: 6 changes an hour, as its smoke clears). An oven on a firebox reaches 180 °C in 11 to 13 min and bakes at 200 to 215
  (its hearth lets 11 W/K through: `HeatBody.contact`, the lesser of a pair's; iron plate 150). Nine
  coal fireboxes under a boiler with no chimney give its water 400 kW. Before (2026-12-04) a
  firebox drew 9 g/s and sat at 450 °C, and a boiler took days to raise steam. Set by `AIR`, the
  grate (`FlueGraph.GRATE_BORE`, `GRATE_LOSS`), the lining, `Fluid.FLUE`'s heat and `Fuel.EXCESS_AIR`.
- Each flue network is stepped its second on its own tick of the second (`Flues.spread`, the "flues"
  step, a phase from its lowest cell), not all on heat's: twenty fires on one tick was 6 to 9 ms. A
  network reads its fires as heat's last step left them and heat's next takes what it gives, once
  each either way, so the tick makes no odds to the balance (reviewed). Two things it does change: a
  network is looked over for changes on heat's tick only, so a damper shut mid-second can draw for
  one step more; and a fire just given a flue is unflued for heat's one step before its network's first.
- What a vent, a mouth or a grate drawing down puts into a room is the whole second's: the gas that
  passed and its smoke (`FlueGraph.Built.passed`) and the heat it carried (`carried`), counted part
  by part, less what that much gas holds at the room's own temperature (`Flues.let`). It used to be
  the last part's flow and temperature times the second, wrong for a fire that puffs.
- A flue network's step is split when its gas would leave a cell faster than the cell holds it
  (`FluidNetwork.turnover`, `FlueGraph.Built.step`, up to 128 parts): past that the mixing clamps and
  heat isn't carried exactly. A damper's loss is set against the grate's and the flue's together:
  half open gives about 87% of the air, a quarter 50%.
- A gas burner (`block/GasBurnerBlockEntity`, the owner's call 2026-12-10) is a firebox for piped
  coal gas: a heating wall's burning (its gas, air register, flue and pipes: up to 10 g/s, about
  1100 °C) with its heat going by contact, as a firebox's, into what touches it. Lit whenever gas
  reaches it (a pilot), never stoked; under a tar still it takes gas only while the still has a run
  to do. Not part of an oven (that's a heating wall). Under By-product Coking. Game test:
  `StillTests.aGasBurnerHeatsAStillOnIt`.
- The oven has no fuel slot and sits on a firebox: bakes at 180 °C or more, 200 kJ a loaf, about
  28 s a loaf once hot.
- `heat/Readings`: 150 points over 3 game hours, in memory, sent as `HeatReadingPayload` (kinds
  heat, GAS, LIQUID, TANK, WELL). The thermometer (`ThermometerItem`): held, the aimed block's °C
  above the hotbar, or the air's where you stand, a room's or outside's (`client/HeatView`; the server sends it, `AirPayload`); used, `ThermometerScreen` with a chart (`client/HeatChart`).
  The firebox screen has the same chart.

## Gas: flues (`heat/Flues`)

- Which flues and fireboxes make one network is `sim/flows/FlueFlood` (pure, tested): one firebox,
  one network, going on through a joined firebox's other faces. `Flues` says what stands at each cell.
- `FlueBlock` in three bores (`flue_small` 0.1 m, `flue_medium` 0.2, `flue_large` 0.4) joins flues,
  `FluePortBlock` (crosses a wall) and a firebox on any face but its mouth. Like a pipe (liquids.md)
  it joins only on the sides it's open on: set down it opens toward what it was set against, the
  wrench opens and shuts the rest, and an open side with nothing on it vents, if the cell
  beyond is open. A port works its sides out as before. The wrench, sneaking, steps its damper in quarters
  (dampers in a run add up; a venting cell's damper is on its vents) and turns a firebox's mouth.
- A network's anchor is a `heat/FlueFire`: a firebox, a charcoal kiln's crown, a beehive oven's top, a by-product oven's heating wall (charcoal.md) or a gas burner. It
  gives its gas (`flueFuel`), its inlet's loss and push (a grate and its blowers; a kiln's vents and
  its hot chamber), its mouth's loss, and hears back the air, draught and exhaust.
- Networks are built from fireboxes with a flue beside them and stepped a second before Heat. A
  change marks its place (`Flues.changed(level, pos)`: placing or breaking a flue, port or firebox, a
  side opened or shut, a damper stepped, a mouth turned, a firebox's chunk loading, and a cell a flue
  opens into going open to shut or back, `Flues.neighbour`), and at the next second only what it
  touched is built again, as liquids do (`sim/flows/Rebuilds` with `FlueFlood.reach`; liquids.md):
  the networks at it and beside it, any sharing a stretch of joined cells with them, flooded again
  from the fireboxes in that stretch. A network whose firebox has gone asks for itself. Every 30 s
  the whole level is built again anyway, as a safety net.
  An unchanged one carries on without being built again (its signature is its cells, fireboxes and
  which cells round its ends are open); a changed one keeps its temperatures, its pipes' flows
  (either way round) and its gauges' charts by place (`sim/flows/Carry`).
  The flood goes on through a firebox's other faces, so a firebox is in exactly one network. The
  fire holds its node at the firebox's temperature; the grate's flow is the fire's air; the
  exhaust's heat goes up the flue, and the firebox pays for all of it (`Built.given`, handed to the
  firebox as its `exhaust()` W/K for the next second), so firebox, flue and room balance.
  Hot gas is light, so a chimney draws by itself, and a cold one smokes until it warms. Pipe walls
  cool the gas and warm their room.
- A vent indoors puts gas, smoke and heat into the room. Smoke is a room's flue gas (`Heat.vent`,
  `Heat.smoke`), six air changes an hour, particles past 0.2%; only visible and measurable so far.
- Creative gas source and sink (`FeedBlock`, as liquids.md's): to `FlueFlood` a firebox with no
  mouth (joins a flue open toward it on any face), built by `FlueGraph` as a feed: flue gas (all
  smoke) or air at a set temperature, up to a set flow and a set pressure (at most 5 kPa). They anchor
  flue networks (`Flues.addFeed`), and their networks step with no heat body about.
- The heat source (`HeatSourceBlockEntity`, creative): a heat body (5 kJ/K, 20 W/K to its room)
  putting in a set power (±100 kW; negative cools), or as a thermostat what brings it to a set
  temperature in a second and holds it: its room's air (`Heat.toWarm`), or outdoors itself. In a room a fan moves its heat
  (1000 W/K, not 20). It warms its room and any body it touches as every body does.
- The blower (`BlowerBlock`, a kinetic load) faces a firebox's mouth and pushes air through its
  grate: by hand a crank's push (80 Pa) fading over 4 s, off a shaft 120 Pa at 60 rpm growing as
  rpm², no cap. A workshop worker cranks it while what its firebox heats is short of its
  temperature. Blown harder than its flue carries, smoke comes out of the firebox's mouth.
- A blower set against a shaft furnace's tuyere blows into the furnace instead (smelting.md).
- The pressure gauge (`PressureGaugeItem`): held, a flue's Pa and g/s, a firebox's draught or the
  room's smoke; used, the thermometer's popup in its gas kind. `item/Instruments`: the reading
  tools pass through machine screens.
- The flue view (`client/FlueView`, `FlueViewPayload` once a second): while the gauge is held or
  pinned, every flue step within 48 blocks as a line coloured by pressure, flow, temperature or
  smoke (sneak-hit cycles), chevrons crawling the way the gas goes, a box at each vent. It shows
  liquid pipes too (liquids.md).

## Still to come

Boilers are in (steam.md: a held body over many blocks, flues giving heat to its water). Steam pipes and engines at 5 to 10%, the kiln, coke ovens and coal gas, firebrick
and steel fireboxes, the rest of the ore chain. Heat as a market good and district heating: not for
a long while. Lag plan: only things that matter are nodes, pipe runs collapse to one link, heat
steps once a second, fluids every tick, unloaded chunks freeze (a flue network with any of its cells or fireboxes unloaded waits as it is).
