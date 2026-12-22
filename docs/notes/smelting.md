# Smelting

`sim/Smelting` (pure, tested: the smelt), `settlement/Smelters`, `settlement/SmelterWork`,
`block/ShaftFurnaceBlock` (the top, the controller), `block/ShaftFurnaceBlockEntity` (the smelt as a
heat body), `block/TuyereBlock`, `client/SmelterScreen`. The owner's design, 2026-12-22: copper first (tech Smelting:
Charcoal Burning and Mining, in Hand and Hearth). Raw malachite smelts; crushed and washed it gives
more (the owner's call).

## The furnace

- Built: a top on a shaft one block across and 2 to 4 high inside (`Smelting.LOWEST`, `HIGHEST`;
  the flood is a kiln's, `Kiln.scan`, and `Smelters.shaft` holds it to a straight column), walled in
  masonry (`concord:masonry`, as a kiln) on any floor that won't burn; a flue on the top; a tuyere at
  the foot of a wall, facing out (set facing whoever places it, turned with the wrench). A gap or a
  wall that isn't masonry is "open"; anything wider or taller is "no shaft".
- Its charge is in the top's block entity, not blocks in the shaft: ore and fuel by item id,
  8 ore a cell (`PER_CELL`: a three-high shaft holds 24). Ore or anything that burns used on the top charges it
  by hand; flint and steel or a torch lights whatever's in it. Breaking the top drops what isn't lit.
- In the flue network the top is where a firebox would be (`heat/FlueFire`): its tuyeres the inlet
  (`TUYERE_LOSS`, twenty kiln vents' loss each: a hand's width; plugged when it isn't burning), the
  hot shaft a push of its own (`Kiln.draught`), no mouth. Capped for 30 s it goes out.
- A blower set against a tuyere's face (its `FACING` toward it) adds its push (`blown`, spread over
  the tuyeres). Off a shaft it's `BlowerBlockEntity.pascals`; with none, its smelter's hand while
  they're at it: `HAND_PA × Smelting.STROKE` (0.6 of a full crank, kept up). The blower's load on
  its shaft is by the furnace's air (`BlowerBlockEntity.furnace`).
- Tapped at the tuyere with an empty hand once it's done, or from its screen's Tap row (a blower
  against the tuyere covers the only face of it a hand could click): copper ingots and slag. Part ingots and
  part slag are kept for the next tapping; fuel not burnt stays in for the next charge.

## The smelt (`Smelting.Burn`)

- The air burns charcoal (25 MJ/kg: short of air on purpose, part of it only to carbon monoxide);
  while there's charcoal the ore is reduced, a share a second rising with heat (1/600 at 1000 °C,
  E/R 9000, nothing under 500 °C), taking 0.9 MJ a kg of ore.
- What's reduced only gets to the hearth as the slag lets it down: 30% of it under 950 °C (beads
  picked out), all of it by 1175 °C (`runs`; the temperature is the shaft's as a whole, and before
  the tuyere it's hotter, which is why that's under copper's 1085 °C). Copper reduced cool runs down
  once the shaft's hot enough. The slag keeps 0.04 kg a kg of rock melted.
- Malachite as mined is half copper (softened), copper concentrate three quarters.
- The heat body is the charge and the shaft's gas; its walls a body beside it (`WALL_HEAT` 4 kJ/K a
  face, `WALL_LINK` 50 W/K, `WALL_LOSS` 4.5 W/K: softened, as an oven's). Its temperature settles
  where the air's heat meets what the gas and walls take, so it's the draught that sets it, and a
  furnace kept going is hotter and cheaper than its first charge.
- Done when 97% is reduced, or its charcoal's gone (short: what was reduced is all it gives, the
  rest of the ore is slag).
- Where the numbers sit (24 malachite, a three-high shaft; `SmeltingTest`'s stand-in under 4 m of
  flue, third charge): its own draught 1000 °C, 4 ingots (41%), 12 charcoal, 0.6 days; a smelter's
  hand at a blower 1070 °C, 7 ingots; a shaft blower at 60 rpm 1125 °C, 9; at 240 Pa 1180 °C, 11;
  washed ore off a shaft 14. A first cold charge takes about twice the charcoal and time. The game
  test (3 flues, cold, on its draught): 922 °C at most, 3 ingots and 10 slag after 1873 s, 27
  charcoal burnt.
- **Any fuel burns in it** (the owner's call, 2026-12-22: no fuel's barred anywhere; its smelter charges it with what its
  Fuel tab allows, charcoal to begin with). Each by the fuel table, measured by charcoal (`shaftHeat`, `shaftAir`): half
  its volatiles' heat is lost off the top, its water costs what it costs, its ash goes in the slag; several burn together
  by weight. 24 malachite, third charge, on its draught: coke 1073 °C and 7 ingots, charcoal 1001 and 4, coal 963 and 3,
  planks 802 and 3 (2.2 days), logs 643 and 3 (8.5 days). It has to catch (`catches`): some of it lights from cold, or the
  shaft's still hot enough. So the smelter lays 4 of what does before coke; with none, "no fuel".
- The usual charge is 1.5 fuel (items) to an ore (`Smelting.Setting`, kept in `ConcordData.Kept.smelter`:
  the ratio, 0.5 to 3, and "keep it going": off, its smelter taps it and leaves it empty).

## The smelter (`Professions.SMELTER`, any hour, heavy; skill `Works.SMELTING`)

`SmelterWork`'s duties, in order: tap it when it's done and their hands have room; haul; stop for
what's wrong with how it's built; work the blower while it burns, if one's there with no shaft to it
(`Smelters.watch`: the furnace is tended for a while, as a kiln is); wait while it smelts; charge it
from the stockpiles it draws from, 16 at a go, the richest ore first, then fuel for what's in
it; light it once it holds a full charge of ore, or half of one with no more in stock.

## The screen (`client/SmelterScreen`, the owner's yes 2026-12-22)

On `WorkedScreen`: the state with a bar while it smelts (open: hover to outline the gaps); a form of
Charge, Inside, Walls, Tuyere (how many, and its blower: none, by hand, off a shaft), Flue, Air,
Tap (a link, only once it's done),
Expect (lit: what tapping now would give; charged: at `Smelting.onDraught` of its fuel or as hot as it is),
Fuel to an ore (stepper) and Keep it going; a chart of inside, walls and air; Fuel; Smelters; Distribution.
`SmelterViewPayload`, `SmelterPayload`; refreshed as "furnace".

## Alloys (`sim/Alloys`, pure, tested; the owner's design 2026-12-22: bronze first, co-smelted)

- An ore carries one metal (`Smelting.Ore.metal`: malachite and copper concentrate copper,
  cassiterite and tin concentrate tin, each as rich as copper's and smelted by the same rules). A
  burn keeps the metals it was lit with as shares (`Burn.mix`; its `copper0`, `hearth` and
  `copper()` are all its metal together, named from when copper was the only one).
- What's tapped is `Alloys.cast` of the metal that ran down: an alloy is a base metal and one added
  at a share (bronze: copper with an eighth of tin, softened from a tenth so a charge of 24 takes a
  whole 3 of tin ore). The rule is soft (the owner's): as much alloy as the scarcer metal allows, and
  what's over of either cast as itself (copper ingots, tin ingots), never spoilt. A new alloy is a
  line in `Alloys.ALL`; a crucible to come would hand the same rule metals instead of ores.
- Part ingots are kept by ingot (`left`), slag as before. The screen's Expect names each ("~2
  bronze, 1 copper · 10 slag": `Charge.ingots`).
- The smelter charges for bronze whenever the stockpiles it draws from hold tin ore and copper ore
  both (`Smelters.tinWanted`: `Alloys.added` of the shaft's charge, the tin first, room kept for it);
  tin ore is never charged without copper's (tin smelted alone couldn't be alloyed afterwards), and
  doesn't count as ore in stock. To make copper where there's cassiterite, don't let the furnace draw
  it (Logistics). By hand anything can be charged.
- Bronze ingots heat on a forge (450 °C) and forge at the anvil to a pickaxe, an axe and a hoe
  (`BRONZE_TIER`: 230 uses, speed 5.75, a villager's rate 1.29; copper 1.25, iron 1.3). Tin ingots
  have no use yet.
- Game test: `FurnaceTests.aFurnaceOfMalachiteAndCassiteriteTapsBronze`.

## Iron (the owner's yes, 2026-12-22)

- A bloomery is this same furnace: nothing new to build, no tech of its own. Magnetite (0.55 iron),
  hematite (0.5) and limonite (0.4) smelt; siderite wants roasting first and isn't an ore here yet.
- Iron never melts here: what's tapped is `concord:iron_bloom` (`Alloys.IRON`'s "ingot"), one to a kg.
  Its `Smelting.Way` (`BLOOMED`) asks more heat than copper's (`POURED`) and its slag keeps more, so
  it's the blower that matters. 24 hematite, third charge: 3 blooms on its draught (26%), 5 with a
  smelter's hand at a blower, 7 off a shaft at 120 Pa, 9 at 240 Pa.
- Iron's ore is charged by itself (`Smelting.together`, `ShaftFurnaceBlockEntity.takes`): refused by
  hand with copper's or tin's in it.
- A smelter whose furnace may draw both adds to what's in it; empty, it takes whichever of copper's
  and iron's ores its stockpiles hold more of (`Smelters.charging`). A part charge with no more to be had
  is lit, however small, if the other kind is waiting. To keep a furnace to one, stop it drawing the other.
- A bloom is heated on a forge (550 °C, softened: 650 took a forge with a chimney 8000 ticks from cold: `heating_iron_bloom.json`) and hammered at the anvil into a
  wrought iron ingot (`hammering_iron_bloom.json`). The slag beaten out, a fifth of one a bloom,
  goes in the anvil's second slot out (the part kept till it's a whole one). Items don't cool, so what's tapped is a cold bloom, never a hot one.
- Wrought iron comes only from blooms (its 1:1 swap at the Workbench is gone); pig iron keeps its swap
  until there's a blast furnace. Vanilla's iron ingot stands for the cheapest iron, wherever plain iron does.
- Next (the owner's yes to the order): tools of wrought iron at the anvil, the gaps between the
  metals' tools widened; then the boiler shell in different irons as the trial for parts that keep
  what they're made of (a data component, one palette a metal; irons differ in kind, not as tiers).

## Ore dressing

Malachite is a crushable (`crushing_malachite.json`, the stamp battery) and crushed malachite washes
to 0.8 of a copper concentrate (`washing_malachite.json`, `_powered`), as cassiterite does.

## To come

Chalcopyrite, roasted first. A use for
slag. Other metals. A crucible (metals melted together, tin ingots' use). A setting for what a furnace makes.

## The journal

- "Bronze" (Mining, after the shaft furnace, the smithy and the tools; Smelting): its tasks are a bronze ingot and a
  bronze pickaxe held. `bronze.tin` is `Alloys.added` for a three-high shaft of malachite and cassiterite.
