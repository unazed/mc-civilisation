# Charcoal

The charcoal clamp and the collier: `sim/Charring` (the pure rules and the burn's state),
`settlement/Clamps` (the world side), `settlement/CollierWork`, `block/ClampStakeBlock`,
`block/CharredStackBlock`, `client/ClampScreen`. The owner's design, 2026-12-06: built in the
world (a mound), not a machine block.

## The clamp

- The **clamp stake** is the controller. Logs stacked round it make the charge: every log joined to
  the stake face to face, up to `Charring.RADIUS` (4) out sideways and up, one below, at most 256.
- Every log face must touch something solid and full (earth, the ground, another log). A face open
  to air, a fluid or anything not a full block is a leak, and a clamp with a leak can't be lit. The
  flue straight up from the stake is the vent and may stay open: that's where it's lit and smokes.
- It's lit with flint and steel or a torch on the stake, or by its collier. Lighting saves the
  charge's cells as the clamp's marks (with the stake), and the log kinds it's built of, most first
  (`Charring.Clamp.kinds`): those are its imports.
- The marking tool doesn't bind to it (`concord.mark.clamp`).

## The burn

- `ConcordData.Kept.clamp` (save list "clamps") holds the burn: when it was lit (`UNLIT` is
  `Long.MIN_VALUE`, as test worlds start at time 0 and a burn moved on can start before it), the
  ticks watched, the logs, and when it went out.
- It goes on by game time, loaded or not. `Clamps.tick` (a part of the settlement's pass) moves it
  on for loaded clamps: opened while burning, it goes out and keeps what it had burnt (relit, it
  carries on); done, its logs turn to charred stacks.
- Two game days, a day more for every 128 logs, at most three; then a quarter of a day cooling.
- Yield: a charcoal for 2 logs for the share of the burn watched, 1 for 3 for the rest (softened:
  never nothing), rounded, at least one. `Charring.yields` spreads it over the charge, so some
  stacks give nothing (the `yields` property; the loot table follows it, for a player opening it).
- A tick watched covers `COVERS` (2) of the burn (softened: a day-shift collier sees to a clamp that
  keeps through the night, as the real ones did sleeping beside it in turns), never more than has passed.

## The collier

One per clamp, its own job (`Professions.COLLIER`, work "charring", hours 6 to 18). In order:
haul what's in hand; while it burns, watch (600 ticks, then a breather); cooling, wait; charred
stacks in it, open them a stack at a time (`OPEN_TICKS` ÷ skill), hauling when full; cells of the
charge empty, stack logs from the stockpiles (`STACK_TICKS` ÷ skill; "no logs" if there are none);
sealed and stacked, light it. The earth stays: opening leaves a hollow under it that's stacked
again. They work from any standable spot within 6 blocks of the stake, nearest first.

What a collier does to a charge is the same at a clamp, a kiln and a coke oven, so each answers
for its own through `settlement/Charge` (`Clamps.CHARGE`, `Kilns.CHARGE`, `Beehives.CHARGE`, a
kind's in `KindRules`): the cells ready to take out, taking one, the cells empty, filling one,
lighting, watching, where to stand. `CollierWork.work` is one loop over that; choosing what to do
next (`pickAt`, `pickAtKiln`, `pickAtOven`) stays apart, as their burns and states do (a clamp's
burn is a clock, the others' are fires). `Charge` also has what all three did alike: marking the
charge's cells, what it's built of, what the stockpiles have of it, a product with its rules.

## The screen

The top line is the state (burning with a bar and its day, cooling, open to the air at n places with
the gaps outlined on hover, ready, to open, restacking n / m, gone out); then Charge, and while lit
Tended and Expect; Colliers; Sharing with Logistics.

## The kiln

`sim/Kiln` (pure, tested: the chamber scan and the burn), `settlement/Kilns`, `block/KilnCrownBlock`
(the controller), `block/KilnBlockEntity` (the burn as a heat body), `block/KilnVentBlock`,
`client/KilnScreen`. The owner's design, 2026-12-06, after the clamp (tech Charcoal Kilns): burnt
through the heat model, honest yield, a burn-at stepper the only control.

- Built: a crown in the roof of a chamber up to 7 × 7 and 5 deep under it (100 cells at most),
  walled and roofed in masonry (the block tag `concord:masonry`: stone, brick, sandstone,
  terracotta and the like, for a pack to add to; the owner's rule, since a kiln of dirt is a clamp),
  on a floor of any full block that won't burn; a flue on the crown; kiln vents low in the walls,
  facing out (set facing whoever places them, turned with the wrench; one the other way round is
  only wall). Logs stacked inside are the charge. A gap (anything not full, a fluid, something that
  burns, a wall that isn't masonry) is a leak, outlined from the screen. Lit with flint and steel or a torch once it's sealed,
  stacked and has a flue.
- In the flue network the crown is where a firebox would be (`heat/FlueFire`, which the firebox
  implements too): its node held at the kiln's temperature, taking its volatiles, the burnt and the
  steam; the vents are the inlet (`Kiln.ventLoss`: a quarter-block hole each, adding areas, never
  quite shut); the hot chamber under the crown pushes as its own column (`Kiln.draught`); no mouth.
  Lit cold, the fire draws `KINDLES` through the vents by itself until the flue warms, but only if
  its flue lets the gas out somewhere (`FlueFire.outlet`): a capped flue gives it no air at all, and
  a burn with nowhere for its gas to go for 30 s goes out. The screen says "capped".
- The heat body is the charge, the chamber's air and the walls' inner skin (`WALL_HEAT` 5 kJ/K a
  face), losing `WALL_LOSS` 8 W/K a face (softened: a thin wall, so it cools in about half a day) and
  what its gas carries up the flue.
- The burn (logs 5 kg at 30% water): drying holds it at 100 °C while the water boils off (white
  smoke); then the dry wood carbonises at a rate rising with heat (1/240 a second at 450 °C, E/R
  8000, nothing under 250 °C; softened so a burn's about a day and a half), leaving `Kiln.yield(T)` of it as charcoal (40% at 350 °C, 32% at 450,
  27% at 550: Antal and Grønli 2003; FAO Forestry Paper 41). The vents' air (two thirds of it
  mixing) burns the volatiles first; air past them burns what's by the vents, wood and charcoal as
  there's of each. Smoke yellow-grey while it chars, thin blue once 15% of the wood's left.
- The collier works the vents (5% a second towards the burn-at) while on shift; untended they stay
  as they are (it runs hotter, for less). When the wood's down to 3% it's sealed (vents shut),
  tended or not (softened: left alone it would burn its charcoal away); it cools; at 150 °C it's
  done and its logs turn to charred stacks, which drop nothing of themselves: the kiln owes what the
  burn gave and each stack opened, by its collier or broken by hand, gives its share (the last what's
  left). To unload it yourself, break in through a wall. Opened while burning it goes out (lit
  again, it carries on); opened sealed above 200 °C, a quarter of its charcoal flares off.
- Where the numbers sit (a 5 × 5 × 4 kiln of 100 logs under 4 m of flue, tended; `KilnTest`): at
  450 °C dried in 0.4 days, sealed after 1.2, done after 1.7, 187 charcoal; 400 °C 197, sealed
  after 2.0; 550 °C 174 after 0.8; 350 °C slower than it can keep itself hot, 196 after 4.1 (it
  burns some of its own charcoal). The game test burns 18 logs in a 3 × 3 × 2 kiln set to 550 °C: 26 charcoal, sealed after
  1.3 days, done after 1.8. A small kiln spends more of its wood heating its walls and drying the
  charge, and is carbonised before it climbs all the way (480 °C at most).
- The collier at a kiln (`CollierWork.pickAtKiln`): while it burns, work the vents (600 ticks, then a
  breather); sealed, wait; then open the stacks, haul, restack the charge's cells, light. Standing
  anywhere round it down to its floor (`Kilns.REACH` from the crown).
- The screen: the state with a bar; a form of Charge, Inside, Burn at (stepper, 350 to 650 °C in
  25s, shift four), Smoke, Vents, Flue, Air (g/s and draught), Expect; a chart of the last three
  hours (inside °C, vents open %); Colliers; Sharing.
- Kept: the burn-at and the log kinds last lit (`ConcordData.Kept.kiln`); the burn itself (masses,
  vents, owed charcoal) is the crown's block entity's.

## The beehive coke oven

`sim/Coking` (pure, tested), `settlement/Beehives`, `block/BeehiveOvenBlock` (the top, the
controller), `block/BeehiveOvenBlockEntity` (the burn as a heat body), `block/BeehiveDoorBlock` and
its entity (the door, and its quench water), `block/CoalBedBlock`, `block/CokeBedBlock`,
`liquid/FluidPorts`, `client/BeehiveScreen`. The owner's design, 2026-12-10, after the kiln (tech
Coke Ovens: Charcoal Kilns and Mining). The by-product oven is below.

- Built as a kiln is (`Kiln.scan`: the same chamber, coal beds where its logs are, coke beds where its
  charred stacks are, its door where a vent is): a top in the roof, a flue on it, a beehive door low
  in a wall facing out. Coal (bituminous, or vanilla coal, which is bituminous) used on the floor of
  its chamber lays a coal bed; used on a bed, deepens it, up to 16. Lignite and anthracite don't coke.
- The door: shut, a slot along its top is its air while it cokes (`Coking.GAP_LOSS`, twice a kiln
  vent), luted once it's done; used, it opens right up (`OPEN_LOSS`), to draw the coke through, and
  lets in all the air the flue will draw (hot coke burns). A water pipe joined on its sides (not front
  or back) fills its spray (200 L at most, `FluidPorts`: a sink with no pull of its own, so the
  water has to be pushed: a pump or a tank above). Open on a chamber over 525 °C (red heat), it glows
  (light 11). The top and the door are built of firebricks (fireclay smelted to a firebrick, four to
  the block), and so are its walls and roof (the block tag `concord:refractory`; the owner's rule:
  anything else there is a leak, as a gap is); its floor is any full block that won't burn.
- The heat body is the charge and the chamber's air; its walls are a body of their own beside it
  (`WALL_HEAT` 10 kJ/K a face, `WALL_LINK` 50 W/K to the chamber, `WALL_LOSS` 6 W/K to the air:
  softened from tonnes of brick, so they warm in a charge and hold it about a day). The chamber
  loses heat only through them and up the flue.
- The burn: the coking front works down the beds from the top (a full bed's depth at 1/1000 a second
  at 800 °C, about as hot as a flue draws one; E/R 6000, nothing under 350 °C; a shallower bed is
  through sooner), giving off the
  coal's volatiles (32%: the fuel table's), which burn with the door's air (80% of it mixing). Air
  past them burns the solid, at most `CATCHING` 0.03 kg/s (the top of the bed: what lights a cold
  charge). Once it's hot the gas wants more air than the door lets in (a beehive's smoke), so none's
  left for the coke and there's nothing to tend: the collier only lutes the door. Done when the front's
  97% through; the coal beds turn to coke beds; coke is the coal's fixed carbon and ash, less what
  burnt.
- Its walls over `IGNITES` (600 °C) light a charge by themselves once its doors are shut: kept going,
  it's recharged while hot and never needs lighting. Cold, it's lit with flint and steel or a torch.
- Done, its coke is quenched (`Coking.quench`: the charge's heat over the boil, a third of a litre a
  kg of coke from 1000 °C) with the door's water, which leaves the walls hot; drawn hot unquenched, a
  fifth of each bed catches and is lost. Each coke bed drawn, by its collier, raked out through an
  open door with a shovel (the bed nearest the door, into your hands), or broken by hand, gives its
  share of the coke (the last what's left).
- Where the numbers sit (nine full beds, 144 coal, a 3 × 3 × 2 oven under 4 m of flue drawing about
  150 g/s, as the game's does; `CokingTest`): hot, done in about 0.8 days, near 850 °C, 90 coke
  (63%); a cold oven's first charge about 2.7 days and 77 (53%), most of the difference heating its
  walls. One door and flue only draw so much: a bigger oven takes longer (sixteen beds about 1.7
  days), so give it more doors or a taller flue.
- The collier (`CollierWork.pickAtOven`): while it cokes, nothing to do; done, quench it if its
  doors hold water, draw the coke and carry it off; kept going, lay coal from the stockpiles where the
  beds were, up to the depth they were lit at (never lit yet: across its whole floor, full beds);
  light it if its walls haven't.
- The screen: the top line and a bar while it cokes; Charge, Inside, Walls ("relights itself" while
  they're hot enough), Door, Flue, Air, Quench, Expect, and the "Keep it going" toggle; a chart of
  inside, walls and air; colliers; sharing.
- Its air is eased toward what its flue draws (`BeehiveOvenBlockEntity.EASE`, 0.4 a second), not
  taken outright: drying at 100 °C, the air burns the charge, the burning boils off steam, and the
  steam up the flue chokes the next second's air; taken outright it swung 130 to 50 g/s a second and
  grew. Game test: `BeehiveTests.aDryingOvenDrawsItsAirSteadily`.
- **An oven or kiln steps its burn in `heatIn`**, and a heating wall gives its heat there: the heat
  step must ask each body once a second (it asked twice until 2026-12-10, so charges burnt at twice
  the pace with half of what they gave off in no account, and heating walls gave double; a kiln's
  `RATE` was doubled then to keep a burn's length). `ByProductTests.allASealedChargeGivesOffIsPipedOrBled`
  holds the books: piped + bled = given off.
- What a sealed oven's offtake can't pass on is bled there (`OfftakeBlockEntity.BLEEDS`), tar and
  all: the test oven (one offtake, one condenser, one heating wall burning 8 g/s) pipes about a fifth
  of what it gives off, since nothing else takes its clean gas. (That oven was coked 77% after ten minutes with its heating wall giving nothing; 97% since the wall's heat arrives.)

## The by-product oven

The owner's design, 2026-12-10 (tech By-product Coking: Coke Ovens and Condensing, steam age). The
same oven with an `offtake` in its roof or walls, its opening facing out (`block/OfftakeBlock`,
placed facing whoever set it, turned with the wrench; found by the oven's scan as a wall cell facing
out, as a door is; not its floor: a one-cell oven's roof is all its top; a pipe joins its opening only) and `heating_wall`s in its walls, roof or floor (touching the chamber face to face) (`block/HeatingWallBlock`, a `FlueFire` of its own):
`Beehives.offtakes`/`heaters`, `offtakeOf`/`heaterOf`. Its gas through a condenser (steam.md: a
gas cooler) and back to its heating walls is the loop; `liquid/FluidPorts` puts the parts in the
pipes (`liquid/PipeFeed`). Game test: `ByProductTests`.

- Sealed (its doors shut, `sealed()`): no air at its charge (the door's gap 0), so nothing burns and
  its coke is all its coal's fixed carbon and ash (63%, as a well-run beehive's; the real gain is
  the by-products). Its front goes `SEALED_PACE` (2.5) times a beehive's: heated through its walls
  on every side (a by-product slot coked in some 17 hours to a beehive's 48 to 72).
- Its volatiles leave by its offtakes as raw coal gas (`Coking.raw`), with its charge's steam: of a
  tonne of coal some 180 kg of gas, 35 of tar, 2.5 of ammonia, 150 of liquor's water. An offtake
  pushes it into the pipes up to 3 kPa (`BLEEDS`); what they can't take flares off its top. The gas
  carries the chamber's heat off with it (`RAW_CP`).
- A heating wall burns the gas piped to it (up to 10 g/s, `BURNER`) as far as the air its flue
  draws goes (10 kg a kg), its air register set each second to a fifth over what it burns (its
  heater's job: a strong flue no longer cools it with air it doesn't need). Its flame (5 kJ/K) gives
  its oven's walls 700 W/K of its heat (`FLAME_LINK`, `BeehiveOvenBlockEntity.give`); the rest goes
  up its flue. It burns whenever gas reaches it (a pilot): a single oven makes none while its charge
  dries, and a burner that had to relight on hot walls went out for good.
- A cold oven is warmed as a beehive, its door open (it loses some coke to it), and sealed once its
  walls reach 600 °C (`to_seal`); sealed cold, nothing heats it (`too_cold`). Its collier opens the
  door (`UNSEAL`) and shuts it (`SEAL`); hot enough, it lights sealed by itself as a beehive does.
- Where the numbers sit (nine full beds, three heating walls; `CokingTest`): from cold, about 2
  days and 80 coke; then 0.5 to 0.7 days a charge, 90 coke, its walls ending hotter than they began
  (it keeps itself going), a quarter of its gas to spare; hotter walls, quicker and more spare. Two
  heating walls hold it just; one doesn't.
- Coked low (the owner's choice, 2026-12-10; the Coalite process; `Coking.Setting.low`, the screen's
  Coking row, from its next charge, sealed ovens only): its heating walls go out over 600 °C
  (`LOW_HOLD`, `HeatingWallBlockEntity.most`), it drives off three quarters of its volatiles, and a
  tonne gives some 90 kg of tar (2.5×), half the gas, 60 of water and 1.5 of ammonia (`LOW_TAR`
  …, `Coking.shares`, `yields`); its semi-coke counts as coke at 0.9 of the yield (`LOW_COKE`). Slower
  at 600 °C, softened by `LOW_PACE` (1.5) to about 1.4× a high charge. A 3 × 3 × 2 oven: some 12.6 kg
  of tar a charge to 4.9, still a third of its gas to spare.
- Bigger is better as it stands (`CokingTest`): heated in proportion (a heating wall for every three
  beds or so) a 7 × 7 × 2 cokes as fast as a 3 × 3 × 2 and spares about 40% of its gas to a
  quarter, its walls a smaller share of it; with too few heating walls it's slower. Nothing was added
  for it: the walls' loss already goes by their faces.
- Its screen adds Offtake (raw gas out, and flaring), "sealed" on the door, the heating walls on the
  walls' hover, and the gas, tar and liquor to expect (high or low); Coking (High, or Low · 600 °C); the chart a "Gas out" line.

## The tar still

The owner's design (2026-12-10): the by-product oven's tar run in batches through a pot still
(`sim/TarStill`, tested in `TarStillTest`; the pot's heat body `block/TarStillBlockEntity`; the rest
in `settlement/TarStills`). Tech: Tar Distilling, after By-product Coking. Its products are only
stored for now.

- The still is its pot (the controller) over a firebox or a heating wall, a worm tub beside the pot,
  receivers beside the worm or stacked in a column on one that is (up to 8 more; one cut each, the
  wrench steps it only while it's empty), and a pitch bay beside the pot. A firebox under a still is
  the still's: a workshop round it doesn't count it as a machine of its own (`TarStills.heats`). The parts are looked at every two seconds (`TarStills.seen`), or as soon as one
  beside it is placed or broken.
- A batch: tar piped in while its charging cock is open (0.5 kg/s, up to 295 kg; it shuts itself
  when full, or once the tar has stopped for 10 s: under 50 g/s, as a condenser's tar tap only
  trickles. Worked, its stillman shuts it on whatever's in; run by itself, it waits for 30 kg). Heat warms the pot and its
  charge (1800 J/kg K, and 150 kJ/K of iron); past 80 °C it boils off along the boiling curve, each kg
  taking 350 kJ plus what raising the rest to the next point costs. The head's °C is where the curve
  stands, and decides the cut: light oil to 170 °C, carbolic to 230, creosote to 270, anthracene oil to
  350 (the screen sets them, 100 to 400 °C, kept in order). Past the last cut what's left is pitch.
- The worm's water runs through it (2026-12-11): in on one face and out of the opposite one
  (`StillWormBlock.INLET`, underneath as set down; the wrench turns it), joined as a condenser's
  water box is (`LiquidGraphs.ports`, `StillPorts`). It cools by the temperature the water came in
  at, not the air's, and the heat goes into the water leaving: into a pipe, or over the ground with
  nothing on the outlet. So nothing sits on its inlet or outlet: a still built before with a receiver
  over its worm wants that moved (the examples have it stacked on the side one).
- The worm condenses what comes over with the water piped to it (up to 1 kg/s; the water leaves no
  hotter than 90 °C); short of water, the rest is lost as vapour. The distillate runs out at 40 °C
  into the receiver its run-off is turned to (120 kg each, giving it to pipes on any side); with none
  of that cut, or it full, it spills.
- Pitch is drawn hot (150 °C or more) into the bay (200 kg), sets in ten minutes once under 60 °C (what's short of a whole piece is kept and made up by the next draw),
  and is broken out as items (a hopper under the bay takes them, or the stillman, or a hand). Drawn
  cold it can't run: "pitch set in the pot" until it's heated again: with a bay to draw it into, the
  pot asks for heat again (`wantsHeat`: a gas burner relights, the stillman stokes) till 25 K over
  where it runs. A bay cools by its own clock (`PitchBayBlockEntity.settle`), so one whose still's
  gone still sets. Drawing needs the run over (`TarStills.draw`), by hand, screen or stillman.
- The stillman stokes only when the stockpiles hold fuel the firebox would take now
  (`TarStills.fuelInStock`: kindling if it wants that, else more of what's in its slot); the fuel is
  the grate's lead's (`TarStills.firebox`).
- A firebox or a gas burner under it gives by contact; a heating wall under it (not in an oven)
  gives through its flame, 700 W/K of its heat. Gas is burnt only while the still has a run to do.
- Worked or automatic (the owner's direction: every controller that can, gets one; `Kept.automatic`):
  automatic, it opens its own cock when empty, turns its run-off by its thermometer, and draws its
  pitch at the end; everything is expected piped (a gas burner or heating wall, not a firebox: "a firebox needs
  stoking" is a problem) and its pitch taken by a hopper. Worked, it wants a stillman: they open the
  cock, keep a firebox stoked (what its Fuel tab allows, coke, coal and charcoal to begin with, from the stockpiles it draws from, up to 16; a cold
  one with coke in it gets four pieces of coal or charcoal laid under first, as coke won't catch from
  cold: `FireboxBlockEntity.kindle`),
  watch the head and turn the run-off at each cut (till they do, the next cut goes into the last
  receiver), draw the pitch, and break it out and carry it off (`StillmanWork`). Their skill is
  Distilling.
- Its screen: the state with a bar and the cut it's in; Charge, Pot (and head), Heat, Worm, Run-off,
  Cuts (each typed), Pitch, Mode; what's wrong, worst first; a chart of pot and head °C and L/h
  distilled; its stillmen; a tray of the pot and each cut's receivers. Firing (a damper setting) was
  dropped: heat is what its heater gives. Game test: `StillTests`.
- Coal to pitch in one test (`StillTests.anOvensTarIsDistilledThroughEveryCutDownToPitch`, by hand): the
  by-product test's oven as `StillTests.heated` makes it (three heating walls on two chimneys, 100 mm gas
  mains, six blocks of gasholder), its tar tap piped down into a still beside it. Measured 2026-12-11: 144
  coal coked through in 480 to 540 s, its walls about 840 °C after; 2.2 kg of tar leaves in the gas and
  1.65 kg settles at the tap (the condenser drops three quarters); the pot's run takes 1100 s on planks;
  cuts 0.05 / 0.17 / 0.17 / 0.31 kg and 0.96 kg of pitch: a charge is just short of a piece, which the
  bay keeps.
- **Heating walls gave their oven nothing until 2026-12-11**: `HeatingWallBlockEntity.oven()` asked
  `now - Long.MIN_VALUE >= 40`, which overflows to less than nothing, so no wall ever looked for its
  oven; each burnt its gas (flames at 2400 °C) and the oven coasted on its first heat, stalling cold near
  95%. `ByProductTests` now asks that the wall gives. Shared chimneys starve the walls of air: three on
  one burnt 12 g/s between them, on two 22 g/s. Found (2026-12-11): with 100 mm mains and no gasholder the clean main burst as the oven lit, and no gas passed after. Two causes, both fixed at the root. The pipes' reckoning weighed a gas's step by mass alone and put its warming in a round late, so warm gas let into a cold main read a false 900 kPa for a tick (`FluidNetwork.leaving`: a gas's step is now solved in heat as well as mass; `GasMainTest`). And a charge thrown into a hot oven boiled off all its water in its first second, 7 kg of steam at once: its water now takes at least a minute (`Coking.DRIES`). The kiln's boil is still at once (it's always lit cold). The coal-to-pitch test's oven has no gasholder for this reason.

A barrel's worth (measured, `measured.properties`): a three by three oven's charge cokes in about 480 s and leaves about 1.3 kg of tar at the tap (it varied 1.3 to 1.65 kg between runs), so a 150 l barrel (177 kg) is about 134 charges, some 18 hours of play from one small oven. A barrel run through a still by hand: 367 s to charge, 3113 s to run, 103 kg of pitch left (`aBarrelOfTarIsRunDownToPitch`). The tar still's journal entry quotes these.

## Discussed, not built

- Smoke through the Visuals addon: thick white turning thin blue as it nears done.
