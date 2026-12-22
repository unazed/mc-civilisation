# Work tools

`sim/Tools` (pure, `ToolsTest`), `settlement/Toolkits`. The owner's design, 2026-12-22: villagers'
tools, not the player's; no controller of their own (a workplace imports them as it imports
anything); with none its people work at the rate they always did, so a tool only ever helps.

## The rule

- A tool is a multiplier on one kind of work (`Works`), beside skill and productivity.
- **Any tool of the right sort will do** (the owner's ask, 2026-12-22: any pickaxe, not copper's
  alone). `Toolkits.SORTS` is the game's own item tag for each tooled work: `minecraft:pickaxes`
  for mining, `axes` for forestry, `hoes` for farming; the item has to be one that wears. So
  vanilla's and other mods' tools count with no line of their own. How good one is comes of the two
  numbers every such item has (`sim/Tools`): the rate is 1 + its material's digging speed × 0.05
  (wood 1.1, stone 1.2, copper 1.25, iron 1.3, diamond 1.4; gold 1.6 and gone in a shift), its life
  its uses × 250 ticks on shift (copper's 190 uses: about six working days). An item with no
  material to ask counts as stone. A used one is taken up with what's left in it.
- The copper pick, felling axe and hoe are real tools (`ConcordRegistry.COPPER_TIER`, between stone
  and iron; in those tags by `data/minecraft/tags/item`), so a player can use them too.
- Each worker has one at their workplace, kept with the workplace's settings
  (`ConcordData.Kept.tools`, by villager: the item and the life left; save list "tools"). Not on the
  villager: someone who changes job leaves it, and the next worker without one takes it over
  (`Toolkits.inherit`).
- **Drawn** in `WorkPlan.worked` (so with a body or without): a worker on shift with none looks
  every 200 ticks, the quickest of its sort the stock has (`Economy.stock`, then
  `Logistics.sources`, so links and draw links hold; `Stockpile.extractOne` takes one whatever its wear). Taken in place, like a pen's fodder: nobody walks for it.
- **Worn** by time on shift there, not by strokes; spent, it's gone and the next is drawn.
- **Where the speed goes in**: `WorkPlan.Turn.skill` (every duty timed by skill: the forester's
  felling), `Mines.dig` and the mine screen's crew-day, `Labour.Capacity.tool` (a farmer's plots).
  The forecast and the economy's shares don't know of tools.
- **As an import**: one, `Logistics.TOOLS` (as fuel and food are one each). `Logistics.imports`,
  `importOf`, the page's nodes and a draw link's lines add `Toolkits.imports`, `takes` and `wants`
  to whatever the kind's `Freight` says, so no kind's Freight names a tool. It wants one for each
  worker without.
- Bronze's the same, a step better (smelting.md: alloys).
- Copper's are forged: a forge and a smith's anvil, a workshop's or worked by hand
  (workshops.md: the smithy). The Workbench makes none (the owner's call, 2026-12-22).
- Game test: `MineTests.aMineDrawsItsMinerAPickFromTheStockpile`.

## On the screens (the owner's yes, 2026-12-22)

A Tool column at the end of the Workers tab of a mine and a lodge (`WorkedScreen.staffTable(true)`:
"Copper Pick 62%", amber under a fifth, a dash for none; `StaffView.Tool` on `StaffView.Worker`).
A farm's worker table has no room: the tool is a part of its Load tooltip ("× 1.25 tool") with the
tool and its wear on a second line (`FarmViewPayload.Capacity.tool`).

## Which it may take (the owner's yes, 2026-12-22)

- A workplace may take any tool of its sort unless told not to: the ones it may not are a list
  (`Toolkits.DENIED` in `ConcordData.Kept.allowed`, so nothing new is saved). Unticking stops more
  being drawn; one in a worker's hands is used up.
- **One enchanted or given a name is never taken** (`Toolkits.plain`): that's somebody's own.
- Under the workers on the Workers tab of a mine, lodge and farm (`WorkedScreen.toolTable`): a
  toggle, the tool, its rate, how many the stockpiles it draws from hold; quickest first. Listed are
  those in those stockpiles and any unticked. Sent as a `GroupPayload` for the group "tools"
  (`Groups.act` hands it to `Toolkits.act`).

## To come

- A controller broken or a settlement disbanded loses its tools with its settings (not dropped).
- A toolmaker; tools for other works.

## The journal

- "Tools for the job" (Mining, after the smithy; Smelting): its tasks are a copper axe and a copper hoe held (the
  pickaxe is the smithy's). Nothing checks that a villager has drawn one. Its figures (`tools.<metal>.quicker`,
  `.days`) come from `Tools`, the metals' tiers and the config's working day.
