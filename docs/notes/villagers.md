# Villagers: bodies, jobs, time and homes

`entity/ConcordVillager` and its goals, `data/VillagerRecord`, `settlement/Jobs`, `WorkPlan`,
`Unseen`, `Sleep`, `Homes`, `Naming`; pure `sim/Professions`, `JobAllocation`, `Timetables`,
`Calendar`, `Pass`.

## Bodies and no bodies work the same (the owner's rule)

A villager past the body cap (or stranded) does exactly what one in the world does, unseen: same
steps, same machines and stockpiles, walks costed from path lengths. Hands are a `Carrier`
(`ConcordVillager`, or `Unseen`'s kept in `ConcordData.hands`, saved, handed to a new body in
`Villagers.spawnBody`).

Work at a structure is one machinery (`settlement/WorkPlan`), and a job is only its list of duties:

- **The plan.** `WorkPlan` picks a target (`choose`), the runner gets there, then `arrive` does
  what's done there and picks the next; a walk that can't be made (`giveUp`) leaves the place alone
  600 ticks; breathers (100); statuses (one map, read by `Labour.status`, `Mines.status`,
  `Workshops.status`); and hauling, every plan's: a haul round the stockpiles by the workplace's
  rules (`Logistics.round`), a stop at a time, spilling on to the ones not tried; and the
  workplace's own store (logistics.md). Off shift a plan only hauls, and goes on errands. `WorkPlan.Hauling` is a
  villager with no job and a load: they carry it in.
- **Free time is a list of errands** (`Errands.ALL`, each an `Errand`; the choosing is `sim/FreeTime`): who wants to go,
  how hard it pulls (1 can't wait, 0.5 would be nice), where, how long it takes there, what's done. Being off shift and
  rested, setting off at their own moment, time there and back before the next shift or bed, giving up and thinking again
  are written once, a body or not. `done` may hand back the errand's next stop (fuel to a fire), gone to with whatever's in hand; cut short, a load is
  carried in as any is. There's shopping (economy.md, Currency) and stoking (`Hearths`, below); a new thing to do in free time is
  a class and a line in the list, never another step in `WorkPlan`.
- **A job is a list of duties** (`duties(Turn)`, the most pressing first; `FarmerWork`,
  `ForesterWork`, `MinerWork`, `CollierWork` (a list each for clamp, kiln and oven), `StillmanWork`,
  `HerderWork`, `WorkshopWork`). A `Turn` is who, where they stand and their workplace. A duty is three things:
  where it's done right now (null: not due), what's done there, and its name (the status). On
  shift a haul under way goes on, then the first duty that's due is gone to. The rest of the
  vocabulary, all in `WorkPlan`:
  - `HAUL` / `haul(when)`: hauling's place in the list (with something in hand, when it holds).
  - `blocked(why)`: the duty's due and can't be done; they wait, with that status, and nothing
    below is tried. `stopIf(reason)` is a line that only blocks (`QUIETLY`: no status).
  - where: `spot` (a place worked from one spot: blocked if it can't be got to), `nearest` (of
    many, their own share first), `anyOf` (a random one). Places being left alone are passed over.
  - what's done: `once` (a moment), `after` (once so long's been spent), `pieces` (one at a time,
    each taking so long, while there's more), `stay` (up to so long while it holds, then a
    breather); or a method of the job's own returning ticks used, `NEXT` or `BREATHER`.
  - `full(t)`, `t.carrying()`, `t.skill(work)`; `laden` (something didn't fit: set by the job,
    cleared here when the load shrinks); `begin(t)` for what a job looks up once a pick (a kiln's state).
  - hooks: how near a body comes (`reach`: a farmer 1.9, else 2.5), out of sight (a miner down),
    claims kept up (`keep`, a workshop's task), a hop costed as the crow flies (plot to plot), a
    pass's presence (tending), no breather after a haul (a workshop).
  A new job is a class with a list, a line in `WorkPlan.TRADES`, and its profession (`sim/Professions`).
  A workshop's list is short because its duties come off a board (`Tasks`): carry on the task
  under way, haul, take the board's next.
- **Which plan.** `WorkPlan.follow`: on shift, the workplace's profession; off it, the first of
  their week's places that has one; no job and a load, `Hauling`; else none. A plan that's no
  longer theirs is stopped and replaced. The professions with plans (and what their time on shift
  adds to the workplace's day, `WorkPlan.worked`, from `Jobs.tick`) are `WorkPlan.TRADES`, keyed by
  `sim/Professions`; the structure's profession is `Jobs.worked` (the kind's).
- **With a body:** `entity/WorkGoal`, one goal for all three: walks (`Access.path`, stand spots,
  accuracy 0), arrives, hides a miner, learns from hauling walks. When a body's own search falls
  short (its 48-block follow range, its node budget) and the stand-in's (128) gets there, the body
  follows the stand-in's path (`Access.go`, `ConcordVillager.Navigation.follow`, which re-plans to
  that path's end): following its own partial one stood a forester in a dead end looking at the tree.
  A walk is given up after 20 s without getting a block closer, not 20 s in all (a forester walking
  back from the meal hour used to give up tree after tree on the way).
- **Without:** `Unseen.tick` (from `Jobs.tick`, in the settlement pass: `TickSchedule`) gives each
  villager not in person their pass: `TickSchedule.PASS_TICKS` (100) ticks less the shift's walking share (`Walking.workShare`), or 100 off shift with a load.
  `sim/Pass` spends it (walks carried over passes, time in 20-tick pieces, a step a tick, 64 steps
  at most). A walk is `Walking.walk`: the path a body would take to the place's own stand spots
  (accuracy 0), so what a body can't reach can't be reached unseen. Someone first taken up unseen
  starts by their workplace only if that can be walked to from the Town Hall, else at the Hall.

Stranded (`Stranded`): every 300 ticks, each on its own tick (spread by id), a body is asked whether it can walk back to the Town Hall
(a real path); three noes in a row and the owner is told, and after `strandedGraceTicks` (half a
day) it's put back at the Hall. A body still within 3 blocks of where it last could walk back from
isn't asked again for 3000 ticks (a path is the dear part: asking all of them every time was the
biggest share of the mod's tick with ten settlements); one that moved is asked every time.
The search is a millisecond a tick (`SlicedSearch`), one body's at a time, its answer a few ticks
after it was asked for where the body stood then: one that can't get back is the dearest search there is.

Path searches share a tick's allowance (`Access.spare`: the bodies stop starting them once 2 ms has
gone on searching in a tick, the settlement's pass at 4 ms). Every goal that plans a walk, the idle
wander (`StrollGoal`: vanilla's, planned no further than the ten blocks it goes, one villager a tick),
vanilla's re-plan and the day's walking plan ask first and wait a tick when it's spent: a crowd
setting off starts over a few ticks, not one. Something new that plans a path asks too.

- **Fence gates are doors to them** (found at a pen, 2026-12-16): vanilla calls a shut gate a fence and its door goal
  only knows doors, so no path went through one. `ConcordVillager.Headroom` plans through a shut gate as a wooden
  door (bodies and the stand-in alike); a body opens the one ahead and shuts the one it opened once past it or
  stopped (`ConcordVillager.gates`), so a pen's animals don't follow; a gate a player left open is left. A gate
  swinging doesn't re-plan them (`Navigation.shouldRecomputePath`). Animals are kept in by their own paths, not by
  the villager (`mixin/AnimalGateMixin`, livestock.md): holding them back from an open gate and stepping off one
  were tried and taken out again.
- **A villager can't be killed by hand** (the owner's rule, 2026-12-16): nothing a player does hurts one
  (`ConcordVillager.isInvulnerableTo`: any damage whose source is a player), nor do berry bushes or cactus
  (they work among them). Mobs, falls, fire and drowning still do. The debug tool takes one away:
  sneak and hit (operators; it dies as from anything else, and the owner's told).

## Professions and jobs

- `sim/Professions` (farmer, workshop, scholar, miner, shopkeeper and the rest) is the one place each job's names and
  settings live. `Jobs.professionAt` is the one place a structure maps to its profession. Never
  add a second list of jobs.
- `JobAllocation` works out who works where afresh every pass, no stickiness of its own. A priority
  level at a time, highest first: each workplace takes its specialists (most experienced first),
  then what's open takes whoever's left. Between equals the one already there keeps it. Pinned
  villagers never move. Priority is a signed number, −9 to 9.
- Openings round up on purpose; the Jobs page shows worker-days ("7.9 / 7") for that reason.

## Time

- Timetables are weeks (`Timetables.Week`: a name and seven days, each with blocks and its own
  meal hour). Days start at 06:00, day 0 is Monday. Blocks can't overlap; a day with no blocks is
  a free day. The standard week is 09 to 18 with the meal inside, and the chief can change it
  (`Colony.standard`, with Timekeeping). `Shifts.of` is today's day, `Shifts.week` the lot.
- Whose hours: the timetable a villager's put on, else their job's week, else the standard one ("Everyone").
  `Shifts.jobWeek` is the chief's own for that job (`Colony.jobWeek`, named `Week.JOBS` + the profession), or by
  default the standard week, four hours later for a shopkeeper. A job's week must have a job block (`Colony.putTimetable`
  refuses one without): its worker would lose the job for following it, and get it back for not.
- Job openings come from each workplace's least-covered day of the week.
- Calendar (`sim/Calendar`): four weeks a month, twelve months a year. Shown on the claim map and
  the Overview; nothing else goes by it yet.
  With Serene Seasons in the game the date is its year (`compat/Seasons`, farming.md): twelve
  months that are its sub-seasons, Early Spring first, as long as it makes them (8 days by its
  default). Weekdays, and so timetables, go on as they did.

## Fatigue and sleep

- Fatigue builds as villagers work: `gainPerHour` × the profession's tiring × 1.1 at night
  (22 to 06), and past `baselineHours` since they last slept each hour is harder
  (`Fatigue.effort`). Walking doesn't tire. A standard 8 h day adds 8 and a night's sleep takes 8
  off. Output drops past the threshold (8); a day whose peak went past threshold + 1 strains.
- Night work halves loyalty's work factor by the share of hours worked at night, and sleep out of
  bed hours takes 0.75 as much off.
- Sleep (`settlement/Sleep`): off shift and in bed hours (22 to 6; sleep is never a timetable
  block, work comes first), or by day for night workers and those past the threshold. Housed
  villagers sleep in their bed; unhoused lie down where they are, and it rests them the same.

## Homes and beds (`Homes`)

- Reach is judged from the Town Hall alone: one path from the Hall to each building with beds. A
  building it can't get to has every bed out of reach and everyone in it is unhoused.
- A bed is its villager's own (`VillagerRecord.bed`), kept while it's still a usable bed the Hall
  can reach. Only villagers without one are given a bed (longest-serving first).
- A House's **quality** (`sim/Housing.quality`) is the housing factor of those living there, 0.65 to 1.2: 1, and its
  light (lamplight over the floor, never daylight: −0.10 to +0.05), warmth (the room's air, `Heat.roomTemperature`: −0.15 at
  2 °C to +0.05 from 18; outdoors goes by biome alone, not the season;
  8 charcoal in a firebox took a 3 × 3 room from 15 to 19.7 °C over a day, 8 planks a 6 × 6 one to 16.8, the walls holding it after) and space (−0.10 at the least floor the rule allows
  those living there, +0.10 at twice it). Beds past what the floor allows still don't count, and makeshift is a flat 0.5: so
  a bed is in a House by `Bed.house`, never by its quality being 1.
- **Those living in a House keep its fire in** (`Hearths`, an errand; the owner's call): while its air's under 18 °C and a
  firebox in its working space (or its walls) holds under 4 pieces, one of them who's free, picked at random, fetches up to
  12 from the stockpiles and rakes it. Only the House's allowed fuel (`Groups.FUEL`: the coals and charcoal), never wood.
- Placing or breaking a bed on a settlement's ground re-runs housing next tick.

## Lives

- Names are first + surname. Births pick a second parent; traits come from the expecting parent.
  Each villager gets a birthday and lifespan once; `Villagers.oldAge` ends them.
- Colony events (`Colony.Event`, the last 40): `ConcordData.log` notes born, died, joined,
  researched; the Overview lists them. Log anything the chief would want to have seen.

## In the admin menu

- Clicking a villager in the world opens their chief the admin menu on their profile.
- Right-clicking a row in People makes their body glow through walls for 30 s (`LocatePayload`).
- Villagers are renamed in People → Summary; Farms, Workshops, Mines, Houses and Stockpiles in
  their own screens (click the title).

## Rules of the world

- Everything is path-based: a `Destination` is blocks plus stand spots, and only complete paths
  count. Unloaded villagers are judged from the Town Hall's working space.
- Villagers idle round the Town Hall, or round their farm by day while farming. They don't push or
  get pushed, and aren't hurt by crowding (vanilla's cramming: with the body cap over 24, a full
  Hall stacked them on one spot and killed them).

## Headroom

A villager's pathfinder (`ConcordVillager.Headroom`, set in its `Navigation`, so the stand-ins plan
with it too) adds one rule to vanilla's: a cell with something low to step onto (up to 0.6: a carpet,
a slab, a cutting board) is blocked when the ceiling leaves less than the villager's height above it.
Vanilla asks only whether two cells are free. Found in play: a cutting board on a counter under a
ceiling two blocks up; three villagers planned over it, pushed at it for good, never slept, and the
farmer's patch halved with his fatigue. Game test: `WalkTests`.
