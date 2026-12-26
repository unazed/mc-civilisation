# Farms and irrigation

`settlement/Farms`, `Planting`, `Labour`, `FarmerWork`, `Soils`; pure `sim/soil/Soil`,
`sim/Patches`, `sim/CropMix`. A **plot** is one farmland block; a **field** is a connected group of
plots.

## Farms

- Range 32 blocks from the controller, clipped to its claim. Plots are tilled farmland.
- Load a plot: wheat and beetroot 1, carrots and potatoes 2. A novice carries 32 (more with skill).
  Staffing comes from the crop mix's load, so it's stable across harvests.
- Patches go best-fit: the best farmer to the fields growing most of the mix's main crop. Tending
  makes a patch grow 1.5× while its farmer is there by day.
- Which plots can be walked to (`Farms.findUnreachable`) is looked for 16 at a time and trusted for
  5 minutes; a block placed or broken by a player near the farm, a new marking and opening the Farm
  screen drop it sooner. A check gone stale, and a farm's first (a world loaded), is carried on a
  millisecond a tick (`Reaches.tick`, `SlicedSearch`) with the old answer standing, or everything
  taken as reachable the first time; one dropped on purpose is worked out whole at once.
- A farmer's order of work (`FarmerWork`, its part of `WorkPlan`): field work (harvest and resow,
  sow), tending, hauling last (hands full or the shift over). With a body or without, the same
  steps (villagers.md). A plot is stood at from `Farms.destination`'s spots (over farmland too);
  without a body the walk into the field is measured to those (`Walking.walk`), and hops from plot
  to plot as the crow flies.
- `Labour.plan` looks a farm's workers up at most once a second.

## Flooded plots (`settlement/Paddies`; the owner's calls, 2026-12-15)

For crops sown in water: the item tag `concord:water_seeds` (Farmer's Delight's rice, optional; with
no such item in the game there are no flooded plots at all).

- A flooded plot is **mud under exactly one block of still water** (mud only, so a paddy is built on
  purpose), inside a farm's marks: one of the farm's plots like any other (`Farms.isPlot`), so it's
  marked, shared out, walked to and tended the same. Farmers **wade**: the stand spots are in the
  water. Dry fields and paddies can share a farm.
- The water is there or it isn't: nothing draws on it, and it isn't irrigation (a paddy beside
  farmland wets it as any water does).
- The plant stands in the water on the plot; what's picked is the crop on top of it
  (`Paddies.top`). Picked, the plant stays and grows another, so a flooded plot is sown once
  (`Jobs.harvest` doesn't resow it). What's picked is the crop block's drops by hand: rice gives
  panicles, which the cutting board threshes (not built yet).
- **In the mix like any crop** (the owner's call: not a list of its own). A water seed is a seed
  (`Planting.seedItems`, so it has a row in the Farm screen and a share to set,
  where the farm has a flooded plot); each crop goes
  where it grows (`Planting.fit`: water seeds on flooded plots, the rest on farmland), so a share
  is of all the farm's plots. A farm of flooded plots only starts on the water seed, not wheat.
  `Planting.growing` names a flooded plot's plant by its seed. The Farm screen's fields show the
  crop on the plant (its stages and time to ripe); a plant with none on it yet is neither a crop
  nor an empty plot there.
- Tending hurries the plant, then the crop on it (`Paddies.tend`). Seasons: the seed's block, as
  for any crop (`Planting.inSeason`).
- Game tests: `PaddyTests` (the test server runs with Farmer's Delight: `testMods` in build.gradle).
- Not built: kelp and other water crops; tomatoes (picked, but on rope).

## Plants that stand (`settlement/Standing`; the owner's calls, 2026-12-15)

What's taken leaves the plant growing, so nothing's sown after it. Two kinds, each a block tag (a
mod's plant is a line in one):

- **Column crops** (`concord:column_crops`: sugar cane, bamboo, cactus, kelp): cut above the base once
  three high (`Standing.TALL`), top first, each block's own drops.
- **Picked crops** (`concord:picked_crops`: a sweet berry bush, Farmer's Delight's tomato vine):
  picked when ripe **by the block's own use** (a fake player's hand; what it throws out or hands
  over is gathered: `Standing.pick`), so what's given and what's left is the block's to say; up a
  vine as far as it has climbed (rope is the owner's to string).
- **The ground under one, inside the farm's marks, is a plot** for as long as the plant stands
  (`Standing.is`, part of `Farms.isPlot`). The owner plants cane, bamboo, cactus and bushes; the
  farm keeps them cut and picked. There's no telling bare sand meant for cane from any other, so
  farmers don't plant them, and they aren't in the mix.
- **Tomatoes are sown**: their seed's block isn't a crop block, so it's named in the item tag
  `concord:farmland_seeds`, which makes it a seed like any other (in the mix, sown on farmland,
  `Planting.growing` names the budding bush by it). The vine it becomes is picked, not harvested.
- A berry bush is worked from beside it, never stood in (`Farms.passable`); pathfinding won't walk
  through bushes either, so they want planting in rows with a way between.
- **Kelp** is a column in water more than one deep, where nobody stands on the bottom: it's worked
  from the top of the water over it (`Standing.surface`, `Farms.destination`), and the farmer swims
  out to it. Cut, it leaves water. Three high to be cut, so a pond three deep at least.
- Tending ticks the top of a column, or the unripe blocks of a picked plant.
- Game tests: `StandingTests` (cane, berries, tomatoes); `DelightCropTests` (another mod's
  farmland crops: cabbages, onions).
- Not built: melons and pumpkins (the owner: a pain, left out); cocoa, nether wart.

## Irrigation (the owner's calls throughout)

Only plots in a settlement's farms; farmland anywhere else is vanilla. Water is a need, never a
bonus: a well-watered crop grows at normal speed and nothing grows faster.

### Soil (`sim/soil/Soil`, `SoilTest`)

- Each plot is a bucket whose level is farmland's own moisture, 1 (`DRY`) to 7 (`FULL`). No saved
  data. Plots never go to 0, which vanilla slows crops on by a rule of its own.
- In: rain, water nearby, irrigation. Out: the crop drinking, evaporation (fastest in hot dry
  climates), drainage from sodden soil.
- Growth by level: 0.15 dry, 0.5, 0.8, then full speed from 4 (`MOIST`) to 6, 0.8 waterlogged at 7.
- A `Climate` is a biome's rainfall and temperature. From it: humidity, evaporation, how far water
  reaches through the soil (1 block arid to 2 humid: open water soaks only a metre or so sideways,
  so a pond waters the ring round it and a field wants channels), the level water so many blocks
  away holds a plot at (`held`: moist beside it, a level more where it's humid, a level less a block
  further; never the wet look), and the level the climate holds soil at by itself (`ground`, 1 arid to 4 humid).
- `step` moves a level on a random tick, by chance for the part of a level. `settled` gives the
  levels' shares over time, for planning.
- Soil forgives being a bit off (`TAKES`: wet soil sheds what's put on it; `LOSES`: dry soil gives
  up less). Fed half what it loses a field grows at 0.5, three quarters 0.8, one to two times 1.0,
  five times 0.91.
- On rain alone: desert 0.15, plains about 0.7, forest and swamp about 0.97. A wheat plot loses
  about 8 L a day on the plains, 14 in a desert (4 L a level). Placeholders.

### In the game (`settlement/Soils`)

- `mixin/FarmBlockMixin` (the project's first; `concord.mixins.json`, the `[[mixins]]` block in the
  mods.toml template, annotation stubs in `tools/check/stubs/org/spongepowered`) hands a farmland
  random tick to `Soils.tick`. On a settlement's plot it moves the moisture by `Soil.step` and
  vanilla's rule doesn't run; such a plot never turns back to dirt for being dry.
- `Soils.ours`: every farm's plots as a set, gathered every 5 s. It's asked on every farmland
  random tick in the world, so it must stay a set lookup.
- Crops there grow as often as `Soil.growth` lets them (`Soils.onGrow`, `CropGrowEvent.Pre`;
  tending's extra ticks go through it too). `Farms.ticksToRipe` counts it.
- Farmland has four looks, from our `assets/minecraft/blockstates/farmland.json`: 0 to 1 vanilla's
  dry; 2 to 5 `concord:block/farmland_damp`, vanilla's dry top darkened by a colour handler in
  `ConcordClient` (two shades); 6 to 7 vanilla's wet. No texture of ours. Vanilla's own wet
  farmland is 7, so a waterlogged plot looks only wet.
- The Farm screen: each field's row says its soil ("damp · 62%"), with a tooltip of how its plots
  split, how many have water within reach, and the litres a day it loses (`FarmViewPayload.Soil`
  from `Soils.reading`).

### Channels (`block/ChannelBlock`, in Plumbing)

- A shallow lined ditch, low enough to walk over. Channels side by side are a run where they're open to
  each other (set down one opens toward the channel it was set against, or the one before it; the
  wrench opens and shuts the rest: liquids.md); a pipe against
  any block feeds it, as a free outfall: beside the run it meets it at the pipe's middle (the trough's
  floor is 0.4 up its block), so it pours over shallow water and hangs no column of water off the
  pipe, and a pipe can only draw from a run once its water's over the mouth (`PipeGraph.port`, as a
  tank's wall). Such a pipe ends in a spout over the channel's edge (`PipeBlock.SPOUT`), and the
  channel's side there shuts (and won't open to the wrench) so the spout pours over its wall. A
  channel side opened with no channel beside it and room beyond is an open end: the run's water runs
  out there (`PipeGraph.openEnd`, a spill; a loose run loses 5 kg/s an end). A run no
  network reaches (its pipe cut off or shut) keeps its water (`liquid/LooseChannels`, not saved):
  plots still drink it, the gauge reads it "not fed", and a network that reaches it again takes it in; it holds 50 kg a block and spills past that; its blocks show water (`WET`).
- It waters every settlement plot within 4 blocks. Each plot's tick takes 1/32 of the water in the
  nearest wet run (`LiquidStores.takeFromChannel`), so a run holds about a minute of what it's fed and
  its plots share that, needed or not. The pipe's valve and the pump's speed set how much.
- Placeholder recipe (2 bricks, a clay ball) and vanilla terracotta.

### The soil probe (`SoilView`, in Plumbing)

- Held, every settlement plot within 12 blocks (4 up or down) is tinted by its level: tan dry (1 to
  2), olive damp (3), green moist (4 to 5, full growth), teal wet (6), blue sodden (7). The aimed
  plot's line above the hotbar: level and growth, the nearest wet channel and water, the level water
  or the climate holds it at, what it loses a day. Aimed farmland that's no farm's says so.
- `Soils.view` (`TickSchedule.SOIL_VIEW`, once a second, only for players holding it): one pass over
  the box finds the plots, wet channels and water, then each plot takes its nearest as its tick
  would (`SoilViewPayload`). The tint reads the level from the client's own block state.

### Humidity and flat worlds

- Humidity is a survey view on the claim map (`Soils.map`).
- In a flat world (`Soils.flat`) there's one biome, so climate and ground water are made up from
  the seed, for testing: `Soils.made` gives the climate in patches a couple of hundred blocks
  across, a well's wetness is that humidity, and the water table's spread of depths is fitted into
  the few blocks of ground there are.

### Later

Fertility (the owner's someday pile, not designed): nutrients a crop
uses up, given back by fallow years, rotation or manure; the probe would show it. (Drinking water at the Town Hall
and water in baking are built: economy.md, workshops.md.) Declined: field crates (stockpiles do that).
## Seasons (Serene Seasons, if it's in the game)

Concord has no seasons of its own; `compat/Seasons` asks whether Serene Seasons is loaded
(`ModList`) and, if so, uses it. Everything naming the mod's classes is `compat/SereneSeasons`,
which loads only with it; without the mod nothing changes.

- **The calendar** is its year: `Seasons.date(level)` (`Calendar.seasonal`), month names from
  `concord.season.0..11`. The year number is how many of its years have gone by, so it turns when
  its year does, even after `/season set`. `Seasons.date(level, dayTime)` dates something past, counted back from today.
- **Nothing's sown out of season.** `Planting.inSeason` drops from what can be sown the seeds and
  saplings the mod says aren't fertile now at that place (its biome, its tropical seasons, the sky,
  its greenhouse glass within 16 blocks above); `Planting.canPlant`, `wanted`, `plant` and the
  lodge's three go by it, so seed isn't hauled for a crop that can't go in. A farm's season is
  judged over its first plot, a planting at the plot itself. A plant the mod doesn't list is
  always in season.
- **What's already growing is the mod's**: it cancels the random tick of an out-of-season crop
  (slowly, not at all, or breaking it: its `fertility.toml`), and a farmer's tending is a random
  tick, so it's slowed the same.
- Its fertility check isn't in its API (`init.ModFertility`): found by name, and if a version
  moves it everything counts as fertile and the log says so once.
- By its default tags no field crop is in season in winter: farms wait, and a settlement lives
  on what it stored.
- The pack in the dev client (`build.gradle`, `-Ppack=false` leaves it out): Serene Seasons,
  Biomes O' Plenty, Tectonic, Sound Physics Remastered, AmbientSounds, Xaero's Minimap, Distant Horizons (`-Pdh=false` leaves just that out) and what they need.
- Not done: the farm screen doesn't say a crop is out of season; forecasts know no seasons.

