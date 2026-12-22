# Work tools

`sim/Tools` (pure, `ToolsTest`), `settlement/Toolkits`. The owner's design, 2026-12-22: villagers'
tools, not the player's; no controller of their own (a workplace imports them as it imports
anything); with none its people work at the rate they always did, so a tool only ever helps.

## The rule

- A tool is a multiplier on one kind of work (`Works`), beside skill and productivity. `Tools.ALL`
  is the list: an item, its work, its speed and its life. Copper is the first rung (pick for mining,
  felling axe for forestry, hoe for farming: 1.25 times, 48 000 ticks on shift, about six working
  days). A better metal is another line there, best first for its work.
- Each worker has one at their workplace, kept with the workplace's settings
  (`ConcordData.Kept.tools`, by villager: the item and the life left; save list "tools"). Not on the
  villager: someone who changes job leaves it, and the next worker without one takes it over
  (`Toolkits.inherit`).
- **Drawn** in `WorkPlan.worked` (so with a body or without): a worker on shift with none looks
  every 200 ticks, the best kind the stock has (`Economy.stock`, then `Logistics.sources`, so links
  and draw links hold). Taken in place, like a pen's fodder: nobody walks for it.
- **Worn** by time on shift there, not by strokes; spent, it's gone and the next is drawn.
- **Where the speed goes in**: `WorkPlan.Turn.skill` (every duty timed by skill: the forester's
  felling), `Mines.dig` and the mine screen's crew-day, `Labour.Capacity.tool` (a farmer's plots).
  The forecast and the economy's shares don't know of tools.
- **As imports**: `Logistics.imports`, `importOf` and the page's nodes add `Toolkits.imports`,
  `takes` and `wants` to whatever the kind's `Freight` says, so no kind's Freight names a tool. It
  wants one for each worker without.
- The items are plain (no vanilla tool class, stack to 16): made at the Workbench (Tools group)
  once Smelting is researched, from copper ingots and sticks.
- Game test: `MineTests.aMineDrawsItsMinerAPickFromTheStockpile`.

## On the screens (the owner's yes, 2026-12-22)

A Tool column at the end of the Workers tab of a mine and a lodge (`WorkedScreen.staffTable(true)`:
"Copper Pick 62%", amber under a fifth, a dash for none; `StaffView.Tool` on `StaffView.Worker`).
A farm's worker table has no room: the tool is a part of its Load tooltip ("× 1.25 tool") with the
tool and its wear on a second line (`FarmViewPayload.Capacity.tool`).

## To come

- A controller broken or a settlement disbanded loses its tools with its settings (not dropped).
- A toolmaker; bronze, iron and steel; tools for other works; a journal entry.
