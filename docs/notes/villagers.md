# Villagers: bodies, jobs, time and homes

`entity/ConcordVillager` and its goals, `data/VillagerRecord`, `settlement/Jobs`, `Unseen`,
`Sleep`, `Homes`, `Naming`; pure `sim/Professions`, `JobAllocation`, `Timetables`, `Calendar`.

## Bodies and no bodies work the same (the owner's rule)

A villager past the body cap (or stranded) does exactly what one in the world does, unseen: same
steps, same machines and stockpiles, walks costed from path lengths. Each job has one plan
(`FarmerWork`, `WorkshopWork`, `MinerWork`): it picks a target, the runner gets there, then
`arrive`. A goal walks a body through it; `Unseen` runs it without one. Hands are a `Carrier`
(`ConcordVillager`, or `Unseen`'s kept in `ConcordData.hands`, saved, handed to a new body in
`Villagers.spawnBody`).

## Professions and jobs

- `sim/Professions` (farmer, workshop, scholar, miner) is the one place each job's names and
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
- Job openings come from each workplace's least-covered day of the week.
- Calendar (`sim/Calendar`): four weeks a month, twelve months a year. Shown on the claim map and
  the Overview; nothing else goes by it yet.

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
  get pushed.
