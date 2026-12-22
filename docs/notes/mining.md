# Mining and minerals

`settlement/Mines`, `Deposits`, `MinerWork`; pure `sim/mining` (`Geology`, `Digging`, `Reading`,
`Survey`, `Lore`); `world/` for the deposit field. The owner's calls. Numbers are placeholders.

## The design

- Extraction is abstract: a chunk's stock is a number and nothing in the world is dug.
- A mine works the one chunk its controller is in. Its only structural rule is a 3 × 3 shaft from
  under the controller down to bedrock (no room, no working space), which reaches every family's
  depth band. A mine on no deposit works the trace minerals at 0.2×.
- A colony knows a chunk once the prospector's pick has read it or a mine there has been manned.
  Until then the mine doesn't say what it has.

## Geology (`sim/mining`)

- `Geology`: a fundamental mineral's trace is 200 × its rarity and never runs out; a perfect core
  is 437.5× that (70,000 of iron). A family's main mineral is as abundant as the family, a
  companion that × its ratio; the richest family counts. `Lode`: start, left, abundance now, rate
  0.2 + 1.8a.
- `Digging`: 8 units a miner-hour at rate 1; shares by mineral like a crop mix.
- Only what's been taken is saved (`ConcordData.taken`, per chunk and mineral); surveys are the
  colony's (`Survey`: a chunk's abundances as they were when looked at).
- The vanilla ores' trace minerals: bituminous coal, hematite, malachite, cinnabar, lazurite, gold,
  beryl, diamond.

## The mine (`block/MineBlock`, after the Mining tech)

- `Mines.shaft` checks the 3 × 3 is open down to bedrock (cached 5 s). The marking tool refuses it.
- Staffing: the chief types a target in units a day; the mine wants `Digging.crew`, the target ÷
  one novice's day, rounded up. A depleting chunk asks for more people for the same target.
- Shares are a mix like a farm's (`ConcordData.cropMix`, steps of 10%; a mix with every share at
  nothing digs nothing). The target is `ConcordData.mineTarget`.
- Miners (`Professions.MINER`, heavy, tiring 1.2, any hour) follow `settlement/MinerWork` (its
  part of `WorkPlan`, villagers.md): to the mine (stand spots round the controller), dig until 64
  in hand, haul by the rules. A body walks it (`entity/WorkGoal`) and is invisible while down;
  `Unseen` runs it without one. A mine nobody can walk to is "unreachable" either way.
- The first dig in an unsurveyed chunk surveys it. `client/MineScreen`.

## The prospector's pick and deciphering

- `item/ProspectorsPickItem` (made at the Workbench): right-click a block to read its chunk at any
  depth: each mineral above trace on a verbal scale in chat. It writes the colony's survey, and
  says how far down the ground water is.
- Deciphering (`sim/mining/Lore`, the owner's design): a mineral's name is in the enchanting
  table's signs until the colony has read it, a letter at a time. Reading starts when a survey
  first comes across it, costs 25 points a mineral, and takes nothing from the techs: the minerals
  in hand get a quarter of the points made on top, plus the points waiting unspent (at most as many
  a pass as are being made). The pool is capped at 500; past it points are lost.
- On the client every good's name goes through `ClientState.goodName` (from `LorePayload`). Build
  such a name onto `Component.empty()` before appending, or what follows takes the signs' font.
  Minerals are `item/MineralItem`, whose `getName` asks a namer the client sets, so a stack's name
  is the viewer's reading and nothing about the stack changes. The server sees plain names.

## Minerals

- Every raw mineral the deposit families name is a plain item of the mod (46:
  `ConcordRegistry.MINERAL_IDS`; ids match the family files). No vanilla resource comes out of the
  ground: coal is lignite, bituminous coal and anthracite; redstone's mineral is cinnabar; gold,
  diamond, quartz, amethyst, basalt and obsidian are the mod's own items.
- The three coals are furnace fuels (800, 1600, 2400 ticks). Only the coals, the stamp
  battery's seven crushables and malachite (smelted for copper: smelting.md) have a use so far.
- Every item of the mod is in the Concord creative tab (`ConcordRegistry.TAB`): add new ones to
  its list.

## Testing

`/concord deposit here|dig <hours>|survey|reset` works the chunk you stand in.
`/concord research mineral read|forget <mineral|all>`.

## Only discussed

Hand mining depleting deposits, host rock drops, mineral names on vanilla ore blocks, later survey
tools, freezing the deposit layout so updates don't change existing worlds (declined for now).
