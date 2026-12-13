# Forestry

`sim/Forestry` (pure: stands, species, yields, timings), `settlement/Forests` (the lodge in the world),
`settlement/ForesterWork` (the forester's plan), `block/ForesterLodgeBlock`, `block/CoppiceStoolBlock`,
`client/ForestScreen`. The owner's design, 2026-12-06: a wood farm first, since the charcoal clamps to
come will eat logs.

## The lodge

- A Forester's Lodge (`concord:forester_lodge`, Forestry tech, Hand & Hearth after the Workbench) is
  open-air like a farm: a farm's range, clipped to its claim. Its ground is marked with the marking
  tool (any `#minecraft:dirt` with a clear top, or a sapling, stool or trunk on it).
- **Stands** are marked ground on the lodge's grid, every third block each way from the lodge
  (`Forestry.isStand`), so crowns have room. Nothing to place stand by stand.
- Reach: as plots, from the top of the lodge (`Farms.findUnreachable` with `Forests::destination`:
  the stand itself if nothing's grown there, else anywhere round the trunk up to three blocks out,
  a step up or down, nearest first, since low boughs fill the nearer rings; a body works from 4 m). Unlike a farm, a draft with
  unreachable stands is saved, and they're outlined.
- Settings (`ConcordData.Kept`): the species mix in `mix` (sapling id to percent, as a farm's crop
  mix; no mix means 100% of what grows most, or oak) and the coppiced species in `coppice` (its own
  save list).

## The work

- Forester is its own job and skill (`Professions.FORESTER`, `Works.FORESTRY`, wage basket
  `wants/forester`), 6 to 18 by default. One per 12 reachable stands (`Forestry.wanted`).
- Order of work, as a farmer's: fell grown trees and cut ready stools (not with full hands), plant
  empty stands there's a sapling for (their own first where structures supply themselves, else the
  stockpiles'), haul if full or saplings are stockpiled, tend, haul.
- Felling takes 40 ticks plus 20 a log, cutting a stool as three logs, divided by skill. A felled tree
  is its trunk (logs joined to the one on its stand, never up another stand's column) and its own
  leaves (grown leaves joined to it that are nearer its stand than any other stand with a tree: crowns
  meet), dropped as they would by hand: saplings, sticks, apples. The haul keeps the saplings the
  empty stands want, as a farm keeps seed (`Logistics.plants`).
- **Coppicing**: a coppiced species (not spruce: conifers don't grow back from a stump) is left as a
  coppice stool on felling. A stool grows back through four ages, a stage at 3/7 on a random tick in
  sapling light, twice as fast as a sapling becomes a tree; a ready one gives 3 logs and 2 sticks and
  goes back to age 0. Turned off, a ready stool is grubbed out and planted. Broken by hand it gives its
  sapling.
- Tending: a forester's share of the stands (dealt out in turn) gets extra random ticks while they're
  there on shift, the farm's tending boost. Bodies tend every 20 ticks (`ConcordVillager`), no bodies
  five times a pass.

## The screen

Trees (each species' share, and Coppice or Fell; spruce Fell only), Foresters, Sharing (with
Logistics), Stands by species (saplings, stools growing, ready; an Empty row). Refreshes every second.

## Discussed, not built

- Dark oak and giant jungle trees (2 × 2 saplings), and mangroves.

- A tree with more logs than a forester's load (`Carrier.limit`, 64 by default) isn't felled (`Forests.tooBig`; the
  owner's rule, 2026-12-13: hands never overflow, and it keeps trees from being grown huge). The lodge's screen
  doesn't say so yet.
