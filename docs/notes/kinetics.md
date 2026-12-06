# Kinetics: rotational power

Package `power` (game) over `sim/kinetics` (pure, `KineticsTest`). The owner's design: physically
realistic and visible, so a processing room feels like a factory; mistakes are meant to happen and
must be easy to spot. All numbers are placeholders.

## The model

- Torque and speed are separate (power = τ·ω). Gears trade one for the other. A source has a
  torque-speed curve τ₀(1 − ω/ω_free). Loads slow a network rather than switch it off. Parts have
  inertia (spin-up, coasting) and torque ratings; past its rating a part breaks (sound, particles,
  a chat line to players within 48). Loops whose ratios disagree jam.
- A connected network has one degree of freedom: every part turns at k times the root, k along a
  spanning tree, and everything reflects to the root (I = Σk²I, torque A − Bω − C·sign ω). A tick
  is O(1) a network; only building or breaking is O(size). A part's torque is what's beyond it on
  the tree (loop links carry nothing).
- `Kinetics.build` turns parts and links into networks (factors, jams). `Network`: `step` (drag
  implicit, friction that stops but never reverses; a drive that beats friction takes it through
  nought within the tick), `settled`, `update` in O(1), `torque` per part (nothing for the root),
  `carried` (the worst of a part's links, the root's too: what an unrated part's reading shows),
  `worst` for breaking, `loads` (every part's load: the worst of its links), `join` (momentum kept
  across a rebuild), `external`, `across` and `ahead` (for couplings).
- `Kinetics.slip` is a slipping clutch's torque: what brings its two sides to one speed by the end
  of the tick (each side's own drives, drag and friction counted, through `Network.ahead`), up to
  its capacity. The full capacity for a whole tick threw a light side past the other, which read
  as the speeds meeting: it locked, overloaded, let go and chattered.
- A jammed network holds like an anchor at the jam. At rest, friction holds against the drives in
  proportion to what each part can hold, so a stalled source's torque reaches whatever holds it
  whichever end the tree grew from.

## Parts

- `KineticBlock`: axis, which faces have an axle, gear kind, its `Kinetics.Part`. `seals()` says
  which kinetic blocks still count as wall for a room (the wall bearing, a quern's body, a pump).
- `ShaftBlock` by `Gear`: shaft (oak, 1200 N·m), cogwheel (800), large cogwheel (1600).
  `GearboxBlock` (1000; axles on every face, straight through reverses).
- The step-up gearbox (`StepUpGearboxBlock`, Gearing; joinery's under Joinery, 1600): 2:1 in a
  block, the owner's ask (a large and small cogwheel's ratio without the 3 × 3). Axles at its two
  ends only, the `fast` one turning twice the other, the same way (a layshaft inside). Its own speed
  is its slow end's, so its rating (1000) is at that end. Placed, its slow end faces what it's set
  against; the wrench on an end makes it the fast one. `KineticBlock.axleSpeed` is each face's speed
  against the part's own (the links' ratio is one face's over the other's): ±1 for a gearbox, 2 here.
- The joinery tier (`KineticBlock.Tier`, the Joinery tech after Gearing): the same four parts better
  made, from chosen timber (dark oak shaft bound with iron hoops, clasp-arm wheels with cherry
  teeth, dark oak gearbox with iron straps): half as strong again (shaft 1800, cogwheel 1200, large
  2400, gearbox 1600, rope pulley 1800), 20% heavier, cogs and gearbox a little smoother. Same geometry, so tiers mesh
  and join freely. The plain tier is any planks; joinery's recipes ask for the right woods. Iron
  gearing (2500+) is for later.
- Links: axle to axle on facing faces. Cogwheels on one axis: small-small side by side −1,
  large-small corner to corner −2, large-large two apart −1.
- The flywheel (`FlywheelBlock`, steam engines, steam.md): 800 kg·m², 8000 N·m, no teeth.
- Placement (`power/Cogs`): a large cogwheel or a flywheel (`KineticBlock.wide`) fills the 3 × 3 in its plane, where nothing kinetic
  may stand but small cogwheels on its axis at the corners. A shaft or cogwheel set against the side
  of another takes its axis. A see-through ghost shows where one would go, red where it can't
  (`client/PlacementGhost`).
- Couplings (`Coupling`): each belongs to its input side and joins the far axle only while locked;
  `Power.couple` decides each tick before the step, summing slip torques by part before putting them
  on (two clutches on one shaft both count). `ClutchBlock`: right-click toggles; engages
  slipping (up to 700 N·m across, `Kinetics.slip`) and locks when the speeds meet or it needs less
  than its capacity to bring them together; locked, it slips again past capacity, so it's a torque
  limiter below the cogwheel's 800. `FreewheelBlock`: lets go when power would flow
  back into its input, locks when the input catches the output. Each change holds 10 ticks. A coupling in a chunk that
  unloads is forgotten, and met again by the rebuild when it loads.
- The large rope pulley (`LargePulleyBlock`, Rope Drives; joinery's under Joinery): the rope runs
  twice as far out (13/16 m), so a rope from a large pulley to a small one turns the small one twice
  as fast (the mills' step-up from a slow engine to a fast line shaft). A rope's ratio is the two
  pulleys' radii (`PulleyBlock.radius`: the link, the coupling's slip, its grip at the owning end,
  the strands' tangents and pulls, the rope items). It fills its 3 × 3 as a large cogwheel does;
  10 kg·m², 1200 N·m at the hub.
- Rope drives (`PulleyBlock`, `PulleyBlockEntity`, `Ropes`; the sums `sim/kinetics/Rope`, tested):
  a grooved pulley on a shaft (the rope 6.5/16 m out, in the groove; 1200 N·m). Drive rope (`item/DriveRopeItem`) used on one pulley, then another, strings
  a rope from the first (it owns the rope; the other is its far end): both on one axis and not offset
  along it, 2 to 32 m apart, each strand clear of anything solid as it hangs at rest. It takes a
  drive rope item per started 8 m (both strands and a turn on each pulley); sneak-use with the rope
  gives them back, a pulley broken drops them, and a block put in a strand's way knocks it off (checked at
  `POWER_CHECK`). The owning end is a `Coupling`: while it grips it's a 1:1 link (`Power.links`), and
  past `Rope.capacity` it slips like a clutch (the rest of `Power.couple` as is). Grip is the capstan
  equation: strung at 800 N with the strands sharing 1600 N, it slips when the tight side pulls
  e^(μθ) = 9 times the slack (μ 0.7 in a V groove, half a turn of wrap): 520 N·m. A rebuild takes in
  any network a rope reaches (it's past the 2-block area round a change).
- The strands hang as catenaries at their own tensions (`Rope.tensions` from the torque on the far
  pulley, sent at `POWER_SYNC`): the + strand (n = axis × span, `Ropes.strands`) pulls when that
  torque is positive. `client/RopeRenderer` draws both from the owning end, the rope's lay running
  at the rim speed; the slack side visibly droops as the load nears slipping.
- Tension (`TakeUpBlock`, a take-up bearing: mechanically a shaft, its housing a still model and only
  the shaft drawn turning): set next to either pulley on its shaft, its screw (sneak-wrench: use
  tightens, hit slackens) strings the rope at 400 to 3200 N in 400 N steps (`Ropes.strung`; the
  tighter if both ends have one). Sneak-wrench on either pulley does the same (`Ropes.tension`),
  screwing any take-up on the rope to match; with none, the setting is kept on the owning end
  (`PulleyBlockEntity.setting`, 800 N for a new rope). Wrench use turns a pulley with no rope on it. Grip scales with it (`Rope.capacity`, no longer
  capped). Each strung pulley's bearing takes `Rope.bearing` more friction (μ 0.05 on a 20 mm
  journal, both strands' pull: 1.6 N·m at 800 N, 6.4 at 3200; a rebuild picks a new setting up).
  Past `Rope.SAFE` (4 kN) on its tight side the rope wears (`Rope.wear`: 10% over wears it through in
  5 minutes, twice the limit in 30 s), checked on the owner at `POWER_CHECK`; worn through it snaps,
  dropping its items less one; a rope whose far pulley went while the owner was unloaded is found
  then too, and comes down. Stacked pulleys hang their rope straight, so it's checked for floors
  between them. A new rope starts unworn. The tachometer shows strung, both sides,
  the slip limit and wear. So strung for the load it carries is the sweet spot: up to 2000 N the
  tight side can't pass 4 kN however it's loaded (it slips first, at 1.8 × strung).
- `WallBearingBlock`: the only way power crosses a room's wall (see rooms.md).
  `WallBearingBlock.intoRoom` gives the power going in.
- Creative `TestEngineBlock` and `TestLoadBlock`: settings in `TestBenchBlockEntity`, typed in
  `client/TestBenchScreen` (stall torque, free speed, direction; friction and drag).
  Their shaft face is the one they're set against; the wrench turns it to another (not into a large
  cogwheel's teeth).
- Loads: a powered quern, the stamp battery, the blower (see workshops.md, heat.md), the pump
  (liquids.md).

## In the world (`Power`)

- Per level. A change marks its place; next tick the networks within 2 of it are taken apart and
  flooded again, speeds kept. Every tick each network steps. Speeds go to block entities every 2
  ticks (`KineticBlockEntity` saves a part's speed). Every 10 ticks the most strained part of each
  network past its rating breaks.
- `Power.update` hands a part's new numbers to its network without a rebuild; `Power.networkAt`.
- A rebuild reads each block's `part()` afresh, so a block whose load changes must hand out a
  steady number there, never a one-tick reading (a pump once sheared this way).
- A network spanning unloaded chunks is cut at the edge (the cut part stops).
- Rendering: `client/KineticRenderer` turns rotor models (`block/shaft_rotor`, `cogwheel_rotor`,
  `large_cogwheel_rotor`) onto the axis and by the angle.

## Water wheel

`WaterWheelBlock` (hub, an axle out of both ends) and `PaddleBlock`. Build a ring of paddles round
the hub, radius 1 to 16; right-click the hub with an empty hand to assemble (the ring is checked:
gaps, strays, anything solid inside), sneak-right-click to take it apart. Paddles are kept in
`WheelBlockEntity`, their cells left empty for water. What the water does to the paddles is
`sim/kinetics/WaterWheel` (pure, tested: the push, the caught weight, a river's one current); the
block entity reads each paddle's water and hands it over.

- Every second each ring cell is read: the water's speed along the wheel's tangent (flowing 2 m/s,
  falling adds 4 m/s down, a river biome's still water 0.4 m/s: one current for the whole wheel, along the longer way the
  water reaches from the first wet paddle, its sense fixed by where the wheel stands). Each wet paddle pushes
  100 N·s/m × r × v and drags × r², so the wheel freewheels where its rim keeps pace. Water on both
  sides cancels.
- Falling water is also caught and carried down: its weight, 40 kg × g × r, fading as the rim nears
  the water's speed. That's where an overshot wheel's advantage comes from.
- Anything solid in the disc holds it still. `BaffleBlock` keeps water out of its cell but has no
  collision: for shielding half a wheel.
- Mass 20 kg hub + 25 kg a paddle; bearing friction 16 N·m at radius 1, more with every ring; hub
  rated 2500 N·m. `client/WheelRenderer`.

## Wind and the windmill

- `sim/wind/Wind` (pure, seeded): speed = base × local × gust × height. Base 3 to 6 m/s over days,
  × 1.25 in rain, × 1.6 in thunder; local ±6% in patches 384 blocks across; gusts ±4%; height
  (h / 64)^(1/7). One prevailing bearing a world, veering ±30° over days. `power/Winds` reads it off
  a level (none under a ceiling, nor in the End). It's a survey view on the claim map.
- `WindmillBlock` (hub; front is towards the placer, axle out of the back) and `SailBlock`: four
  equal arms of 2 to 16 sails, assembled like the wheel (`WindmillBlockEntity`). Only wind blowing
  straight at the front turns it: stall ½ρ·head²·Σr, freewheeling at a tip-speed ratio of 3.
  Facing is the player's to find out: the tachometer says the wind it feels, never the angle.
  Shelter: the nearest solid block within 24 m upwind takes up to 40% off. Hub rated 2500 N·m.
  The sums are `sim/wind/Sails` (pure, tested: the wind taken, stall, drag, a shelter ray).
  Sails spill what a storm adds over the strongest fair wind at their height (`Wind.taken`: 6 m/s
  × 1.06 × 1.04 × height): weather gives more on a calm day but never shears a mill that stands its
  best fair day. The tachometer still shows the wind that blows.
- `FantailBlock` right behind the hub: the cap turns to the wind (up to 0.1 rad/s), and the drive
  comes out of the bottom as an upright shaft. The sails then turn round the block in front of the
  hub, which must be clear.

- A locked clutch at rest is asked for the least torque that keeps both sides still
  (`Network.least`), not friction's proportional share (`across`): static friction can hold a load
  many ways, and the share once had a stalled clutch let go and lock again every 30 ticks.

## Reading it

- The tachometer, held: `client/StressView` tints every link of the networks around by its load
  (green under half, yellow, orange past 80%, red past 100%), writes each link's use of its rating
  within 16 blocks, flashes a jam's link, and shows the aimed part's numbers above the hotbar.
  Drawn through everything. Sneak-use pins it (`Power.togglePin`). Loads go out as `StressPayload`
  every 10 ticks, only to a player holding or pinning the tool.
- Used on a part it says its numbers in chat (`power/Readout`): speed, torque against rating,
  network size. A wheel adds water and push each way; a windmill adds Wind, Held still (its stall
  torque), Now, and Freewheels at.
- A source is weakest where it's fastest: at freewheel speed it has no torque left, and its most
  power is stall × freewheel ÷ 4, at half speed.

## Later

Steam replacing the river, wires replacing shafts.
