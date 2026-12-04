# Profiling and test commands

## Profiling (spark)

`run/mods/spark-1.10.124-neoforge.jar`; `/spark` is the integrated server, `/sparkc` the client.

1. Copy the world folder in `run/saves` first and restore it before every run (sprinted days bring
   births, deaths and fuller stockpiles, so runs from different states don't compare).
2. Stand still at the settlement.
3. `/spark profiler start`, `/tick sprint 3d`, `/spark profiler stop --save-to-file --comment <name>`
   (files in `run/config/spark`).
4. A second run with `--only-ticks-over 50` and `1d` for the spikes.

The sprint's "ms per tick" line in the log is the headline number. Read the files with
`tools/profile/profile_report.py` (share, top, drill). On Windows spark falls back to its Java
sampler (4 ms), so small entries are fuzzy. Scale with `/concord villagers add <count>`.

Last measured (2026-12-02, one settlement, one farm, 71 villagers, 16 bodies): 1.07 ms a tick in a
sprint, the mod 0.21 of it, 6 ticks over 50 ms a day (about 110 ms each, the farm reach check).
On top after that, about 3% each: the Hall's bed reach (`Homes.checkFromHall`),
`ConcordData.villagersOf` (scans and sorts every villager, 56 callers), `Economy.tick`.

Found and not done: spreading the farm reach check over ticks; staggering the 100-tick pass by
settlement; a per-settlement villager index; clearing the static caches on server stop
(`Travel.LAST_TRIP`, `Walking.LENGTHS`); `Stranded.tick` path-checks every body on one tick.

## Commands for testing (operators)

- `/concord market clear [item]`: the Market page's history; the live economy is untouched.
- `/concord villager <name> birth` (their child is due now), `villager <name> fatigue`.
- `/concord villagers add <count>`, `villagers reset`.
- `/concord time set`, `/concord timetable add|clear`.
- `/concord research add <tech>`, `research mineral read|forget <mineral|all>`.
- `/concord deposit here|dig <hours>|survey|reset`.
- `/concord trace`, `/concord forecast export|run`.

See the README's list for the rest.
