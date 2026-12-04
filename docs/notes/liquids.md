# Liquids: pipes, tanks, pumps and wells

Package `liquid` (game) over `sim/flows` (`PipeGraph`, `Pumping`, `Aquifer`, `FluidNetwork`: see
heat.md for the solver). Tech: Plumbing (after the Workbench). Numbers are placeholders.

## Networks (`liquid/Liquids`)

- Every tank, intake, pump and well head anchors a network: the pipes, ports, tanks, intakes,
  pumps, well heads and channels joined to it, of one fluid (the first a tank holds, else water;
  a tank of another fluid doesn't join). Fluids are data (`liquid/Fluids`,
  `data/<ns>/concord/fluid/*.json`).
- Stepped every tick (0.05 s). Rebuilt when something in it changes and every 30 s; a network whose
  signature is unchanged carries on as it was. Open ends are part of the signature.
- What rebuilds: placing or breaking a pipe, port, tank, pump, intake, well head or channel (guarded
  with `old.is(this)`, so property changes don't), a pump turned, a valve stepped, and a cell an end
  could spill into going open to shut or back (`Liquids.neighbour`, from `PipeBlock.updateShape`:
  crops, farmland and flowing water beside a pipe don't). An intake's depth is read again each
  second and only moves its node's pressure; it rebuilds only when it goes dry or gets wet.
- Pipes are always full (no air pockets). A rebuild carries each key junction's pressure over by cell
  (`FluidNetwork.pressure(node, Pa)`), not its mass: a liquid junction's pressure goes with mass over
  its own full mass, so the same kilograms in a smaller junction read gigapascals and burst pipes.
- Tanks keep what they hold in their block entities, written back bottom up every second.
- An end in the air spills, one way: it can't draw. So does a pump's outlet with nothing on it.
- A pipe past its rating bursts: 100 mm 0.6 MPa, 50 mm 1 MPa, 25 mm 1.6 MPa (`Liquids.rating`).

## Blocks

- `PipeBlock` (25, 50, 100 mm; sneak-use steps its valve in quarters), `PipePortBlock` (crosses a
  room's wall), `TankBlock` (1 m³; stacked tanks are one column; `client/TankScreen`),
  `IntakeBlock` (set under water: feeds at the head of water over it, as much as is taken; salty
  in ocean and beach biomes).
- `PumpBlock`: a piston pump, a kinetic block. Outlet faces the placer, inlet opposite, shaft
  across; its faces are marked (green in, orange out, an arrow along the sides;
  `tools/textures/pump.py`). It joins a pipe, tank, intake or channel on its inlet and outlet
  faces only, and a well head above or below.
- `WellBlock`: a well head, a riser. Pipes join it only above and below, so a pump on top draws up
  through it.
- `ChannelBlock`: an irrigation channel (farming.md). A run of them is an open trough in the
  network (`Net.channels`), no block entity.

## The pump (`sim/flows/Pumping`)

- Positive displacement: 0.5 L a turn, either way round, so flow follows speed whatever it pushes
  against. In the solver it's `FluidNetwork.displacement`: a push k(set − Q) with k 6 MPa a kg/s,
  so a little slips back with pressure.
- Torque follows pressure, not speed: Δp × displacement ÷ 2π ÷ 0.85, about 0.92 N·m a metre of
  lift. A shut valve loads the shaft; whichever is weaker gives, the pipe (its rating) or the shaft
  (150 N·m, about 1.6 MPa).
- Suction: full flow up to 6 m of lift, none past 8. It goes by the inlet's pressure averaged over
  a second (`Pumping.felt`, kept by `PumpBlockEntity.feel`): fed back raw, a tick's kick from its
  own change of flow switched it off and on every tick. To lift further, put the pump lower.
- The shaft is loaded by the pressure averaged over a second, told after each step
  (`Liquids.pushed`, `PumpBlockEntity.charge`).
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
  as lift; an emptying store gives less, down to about what refills it however deep the pump.
- A well head sits over a shaft open straight down (pumps don't block it). Pipe cells in its
  column whose floor is under the water draw from it. The network is rebuilt when the water leaves
  a pipe.
- `Wells.water` asks only the generator, never a chunk or the level's biomes, so the claim map's
  survey can work chunks out on its own thread (`Wells.survey`).
- In a flat world wetness and depth are made up from the seed (farming.md).
- `client/WellScreen`: water depth in the well itself, drawn down, refilling, drawing, shaft, a
  chart. The prospector's pick says how far down the water is.

## Reading it

- The pressure gauge reads pipes (kPa, L/s, % of rating) and tanks; its popup has a chart.
- The flue view shows liquid pipes: lines coloured by the worse end's pressure against the rating.
  Pressure is written where it's read, not over a pipe's middle (`FlueViewPayload.Joint` from
  `Liquids.joints`): each joint of pipes, each face of a pump (suction and delivery), a tank's
  foot, an intake. Flow and the rest stay on the pipe.

## Known gaps

- A drained store takes real-world days to refill at these numbers.
- A pipe's burst can pick no block when the over-pressure sits beside a pump, tank or port.
- Rebuilds don't carry pipe flows yet, so every changed network restarts still.
- Still to come: cisterns, the solar still, fluid slots in machines, the washing table, steam.
