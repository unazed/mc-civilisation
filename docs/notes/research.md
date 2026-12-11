# Research

`settlement/Research`, pure `sim/Techs`. Colony-wide: a base rate plus Study Desks × skill (desks
belong to a Library, rooms.md). Points split by share; samples are optional per tech.

## The web

One branch a system, each an early step and a refinement; a machine joining two systems needs both
(it hangs from the first it lists, `Techs.ALL` is in layout order so the others come earlier).

```
Workbench
├─ Millwrighting ─┬─ Windmills
│                 ├─ Gearing ─┬─ Joinery
│                 │           └─ Timekeeping
│                 └─ Rope Drives
├─ Fire ── + Millwrighting → Forced Draught
├─ Agriculture ─┬─ Granary, Logistics, Irrigation
│               └─ + Fire → Baking
├─ Plumbing ── + Millwrighting → Pumps ─┬─ Well Sinking
│                                       └─ + Fire → Steam ── + Gearing → Steam Engines ── Condensing
├─ Mining ── + Millwrighting → Stamping
└─ Forestry ── + Fire → Charcoal Burning ── Charcoal Kilns ── + Mining → Coke Ovens ── + Condensing → By-product Coking ── Tar Distilling
```

## Ages

The owner's call (2026-12-06, going back on "no ages"): the web is shown a tab an age, by what does
the work (`Techs.Age`, `Techs.age`). Labels, not gates: a tech is researchable whenever what it
needs is. The point is to see there's enough to do in each before the next kind of power.

- Hand & Hearth: Workbench, Agriculture, Granary, Logistics, Irrigation, Fire, Baking, Mining, Forestry,
  Charcoal Burning.
- Water & Wind: Millwrighting, Windmills, Gearing, Joinery, Forced Draught, Plumbing, Pumps,
  Stamping, Timekeeping (the clock's escapement, c. 1300).
- Steam: Steam, Steam Engines, Condensing, Rope Drives (mill rope drives are 1850s on), Well Sinking,
  By-product Coking, Tar Distilling.

A tab (`Techs.tab`) shows its own techs and, at its left edge, the other ages' techs they need,
greyed and named by their age, each standing alone; picking one opens its own tab. The page first
opens on the newest age with something to research, then keeps the tab for the session.

- Millwrighting: shaft, cogwheels, water wheel, paddle, wall bearing, tachometer.
- Windmills: windmill, sail, fantail, baffle. Gearing: gearbox, step-up gearbox, clutch, freewheel.
- Joinery (after Gearing): the iron-bound shaft, clasp-arm cogwheels, the joinery gearbox and
  step-up gearbox, and the clasp-arm rope pulleys (small and large).
- Fire: firebox, flues, flue port, thermometer. Forced Draught: the blower.
- Irrigation: the channel and the soil probe (ditches before pipes, historically by millennia).
- Rope Drives (after Millwrighting): the rope pulley, the large rope pulley, drive rope and take-up bearing.
- Baking: the Quern (by hand, so no shaft needed), the Kneading Trough, the Oven.
- Plumbing: pipes (every material and bore), the pipe reducer, pipe port, tank, intake, check valve, solar still, well head, pressure gauge. Pumps: the pump. Well
  Sinking (after Pumps): no block, it makes wells' headings count (liquids.md); a tech like that
  says what it does on the Research page (`concord.tech.<id>.does`).
- Steam, Steam Engines, Condensing (after Steam Engines and Pumps): steam.md.
- Mining: the Mine, the prospector's pick. Stamping: the Stamp Battery, the Washing Table.

Instruments come with their system (needed to tune what was just unlocked). Free from the start
(vanilla recipes): the Workbench, Town Hall, Stockpile, Library, Study Desk, marking tool, wrench.
Kinetic parts are made at the Workbench (a `Construction.Recipe` can make several: shafts 4,
sails 2). Timekeeping (after Gearing) unlocks timetables, no block. Costs and
samples are placeholders; samples are single items, not tags. A tech's `unlocks` can be any item
the Workbench makes.

## The Workbench

`client/WorkbenchScreen` (kit): a search box (by name; opens every group with a match) over a
`Tree` of groups by system, `Construction.GROUPS` (buildings, machines, power, heat, water,
tools; instruments with their system, kinetic parts and anything unnamed under power), all folded
at first, folds kept
for the session. A row: icon (with its count if it makes several), materials as need (have),
green or red, and Make, or "Needs <tech>". Makeable first in a group, then short, then locked.

## The page

A web (the owner's call): the kit's `Graph` laid out by `Techs.web`, solid for researched, a dashed
line to a locked tech, and a `Split` panel for the picked tech (bar, share stepper, samples, what
it unlocks). Techs more than one step past what's open are in signs. Once Mining is researched it
has tabs: Web and Minerals (every mineral, in signs until read; mining.md).

`/concord research add <tech>` grants one (`all`: every tech; `remove` takes back).
