# Concord

A NeoForge mod for Minecraft 1.21.1. The design lives in `docs/concord.html`; this is the code.

## What works so far: founding a settlement

- **Town Hall** block. Crafted from logs, a bell, paper and a crafting table:

  ```
  L B L      L = any log      B = bell
  P C P      P = paper        C = crafting table
  L L L
  ```

- Place it in **any enclosed room with a door** and right-click it. The room check flood-fills from the Town Hall's open sides: the room must have no gaps a mob could get through, and at least one door touching it. The Town Hall can sit in a wall with only one face inside.
- If the site is valid, a screen asks for your **colony name** (first settlement only) and the **settlement name**.
- The settlement claims a **3 × 3 chunk** area. Claims may border another settlement's but never overlap.
- Your first settlement is your **capital**. Later ones join the same colony, and **need settlers**. Every settlement keeps at least 2 villagers (`minVillagersKept`), so the founding screen lists only settlements with more than that, each with how many it can spare and a [-] n [+] picker (shift jumps to 0 or the most). You need at least 2 settlers in total (`settlersRequired`); each settlement sends its newest arrivals. They keep their meal history, restart their tenure, and appear beside the new Town Hall. If your colony can't spare enough, the Town Hall says so instead of opening the screen. With only the capital's 2 starting villagers you can't found a second settlement yet: that waits for births.
- Other players can't break or place blocks inside your claims (ops can).
- **Claimed chunks stay loaded** (and fully ticking) as long as the server runs, so settlements keep eating and running while nobody is near: 9 chunks per settlement. Both are config options under `chunkloading` (`loadClaimedChunks`, `tickClaimedChunks`). Saved tickets are rebuilt from the settlements every time the world loads, so a disbanded settlement or a config change never leaves chunks stuck loaded.
- Press **G** (rebindable under Controls → Concord), or right-click a founded Town Hall, to open the **administration menu** (see below).
- The Town Hall's room is **re-checked** on the tick after any block changes inside the claims, and every 100 ticks as a sweep. If it stops being enclosed (a wall knocked out, the door removed), you're told why and the settlement is flagged "room broken" in the admin menu until it's fixed. For now the flag is all it does; later it'll stop the settlement working.
- A founded Town Hall **can't be broken** (by hand, in creative, or by explosions). To end a settlement, use **Disband settlement…** in the admin menu (G → Settlement). It opens a screen asking where its villagers go: a number for each of your other settlements (longest-serving move first, and appear there when it's loaded); anyone not sent is forgotten. Its claims are freed and the Town Hall becomes an ordinary block you can break. **Disbanding the capital ends the whole colony**: the screen says so, every settlement goes, every villager is forgotten, and the capital is never handed on. (If a Town Hall vanishes some other way, like `/setblock`, its villagers are forgotten and the same capital rule applies.)
### Villagers, meals and loyalty

- A colony's **capital** starts with **2 villagers** beside its Town Hall and **no food**; later settlements are founded by villagers moving there (below): stock some in a Stockpile before the first meal. They're Concord's own villager entity (vanilla villager looks for now), wander within 24 blocks of the Town Hall and open doors. Right-click one for a status line. If one dies, it's gone and you're told.
- Each villager is a record in the settlement's data; the entity is just its body. Up to 16 per settlement get a body (config); the rest would be simulated, eating the same way.
- **Meals** happen every 12,000 ticks (twice a Minecraft day; game time, so they still happen with the daylight cycle off). The settlement needs villagers × 5 hunger points, using vanilla nutrition: bread 5, steak 8. Uncooked food (anything that smelts into another food) gives half; harmful food (rotten flesh, spider eyes) isn't eaten. Leftover points carry over to the next meal. If food is short you get a chat message.
- Each villager remembers their last 6 meals; the average is their **food** factor. **Housing** is 1 with a bed in a House, 0.5 with a makeshift bed, 0 without (see Housing). **Work** is 1 with a job (see Farms), 0 without. **Loyalty** = 30 × food + 25 × housing + 10 × work + 35 for pay and amenities, which aren't in yet and count as met. Bands: over 100 thriving, 80–100 content, 60–79 unsettled, under 60 restless. Loyalty doesn't do anything yet.
- The **administration menu** (G) fills the screen: a sidebar tree on the left (click a settlement's name to fold it), the page on the right. It reopens on the page you left.
  - **Colony → Overview:** research, then every settlement with population, loyalty and days of food, plus alerts (no stockpile, food under a day, villagers without beds, room broken, short of workers). Click an alert or a name to go to the page that deals with it.
  - **Colony → Research**, and **Map** (opens the claim map).
  - **Settlement → Summary:** its numbers, and Disband.
  - **Settlement → People:** a table of villagers (click a header to sort). Select one for loyalty factor by factor, recent meals, tenure and job (click it to open that workplace), plus **Pin** (never moved by allocation) and **Assign…** (move them somewhere and pin them).
  - **Settlement → Jobs:** each workplace with workers / allowed, **Priority** (click for high / normal / low) and **Cap** (click the left or right of the number; – is none). Under it, unemployed and how many are missing (hover for who and where). Select a workplace to list its workers.
  - **Settlement → Buildings:** every structure with its position and status. Clicking one outlines it in the world for 5 s.
  - **Settlement → Policies:** click a policy's button to cycle it. **Portioning** (fair share / longest-serving first / hungriest first) decides who goes short; **food order** (plainest first / most filling first) decides what's eaten. "Apply to all settlements" needs a second click within 4 s.

### Housing

- **House** block, made at the Workbench once the Workbench is researched (7 planks, a wooden door, a bed, from the stockpiles). Place it in an enclosed room with a door inside your settlement; like the Stockpile, its working boundary starts as the free part of the room.
- Each **bed** lining its working space is a home, as many as its **walkable floor** allows (standing spots with headroom, 1 block = 1 m²). The rule comes from the UK statutory space standard: 6.5 m² for the first resident and about 3.7 m² for each more (two people at 10.2 m²); a 5 × 5 floor sleeps 6. Beds beyond that don't count and the admin menu says how many. All configurable under `housing`.
- Beds lining **any other structure** (e.g. the Town Hall's room) are **makeshift**: housing 0.5 instead of 1.
- A bed only counts if there's free floor beside it **inside the working space**, and villagers can walk to it. A villager with a loaded body is checked from where it stands; one without is checked from the Town Hall's working space (a stand-in villager plans the path). Checks are redone every 5 s when over 30 s old, and by the sleep goal. A bed nobody can reach houses nobody, so housing, and with it loyalty, drops. With `-PdebugChat`, reach changes show in chat.
- Villagers get beds **longest-serving first**, House beds before makeshift ones. At **night** they walk to their own bed and sleep in it, and get up in the morning (`/time set night` to see it; the dev world's clock doesn't run on its own).
- **Stranded villagers.** Every 15 s each awake body checks it has a full path back to the Town Hall's working space. Three fails in a row (about 45 s) and it's stranded: the colony owner gets a chat message, it shows in the villager's status line and in G → Settlement (plus an Overview alert), and it stops trying to walk home. If it's freed it says so; if not, after `strandedGraceTicks` (default 12000, half a day) it makes its own way back (teleports to the Town Hall). No loyalty cost: while stranded, its bed is judged from the Town Hall like a simulated villager's.
- Right-click a House for its screen: floor area, capacity and the space rule, then every bed with its resident or what's wrong with it (over capacity, no floor beside it, can't be reached from the Town Hall). Click a bed to outline it in the world through walls (red if it has a problem), or **Show problem beds** for all of them at once. The map's structure panel has a summary. G → Settlement → Summary shows beds in Houses vs makeshift; Villagers lists everyone with their loyalty breakdown (a makeshift bed just shows as 50% housing).

### Research and the Workbench

- Open screens (admin menu, Workbench, Farm, House) refresh every second. Hover a number for where it comes from: the research rate (base and each scholar), a tech's bar (points, share, per day), a House's "room for" (the space rule), a crop line (yield), Beds / villagers (who's makeshift or without a bed).
- G → Overview shows the research rate and a bar with time left for each tech getting points.

- Made at a crafting table: Town Hall, **Study Desk** (3 books over 2 logs: `BBB / L L`), **Workbench** (2 crafting tables over 2 logs: `CC / LL`) and Stockpile. Everything else comes from the Workbench.
- Study Desk and Workbench are **Town Hall accessories**: they only work inside a Town Hall's working boundary. They're tables, so they count as furniture (part of the space).
- Research belongs to the colony. It makes 20 points a day on its own (`research.basePerDay`), plus 100 a day per worked Study Desk (`research.deskPerDay`), counted in daylight, times the scholar's skill. Each desk is a job (filled before farms); right-click a desk to see who works it. A scholar becomes an apprentice (×1.25) after 3 days at the desk.
- **G → Research:** points a day, then every tech you can research now with its progress, a share (-/+, 0–10; points split by share), and a samples toggle. With samples on, they're taken from the stockpiles once (all at once, when they're all there) and that tech researches 1.5× as fast from then on (`research.sampleBoost`). Points with nowhere to go wait in a pool. Researched and locked techs are listed below.
- Techs: **Workbench** (100 points; samples: a crafting table and 8 sticks) unlocks the Workbench's menu and Houses in it. **Agriculture** (200; 8 wheat seeds, 4 wheat) needs it and unlocks the Farm. The owner gets a chat message when one finishes.
- **Workbench:** right-click for the blocks you can make, what each needs against what the stockpiles hold, and a Make button. The materials come out of the stockpiles; the block goes into your inventory. No extra labour cost: you're the builder.

### Farms

- **Farm** block, made at the Workbench once Agriculture is researched (7 planks, a hoe, a composter, from the stockpiles). Place it anywhere in your settlement: farms are open-air, so there's no room. Instead it has a **range boundary**: 32 blocks sideways and 16 up or down from the block (config `farms.range`, `farms.rangeVertical`), drawn as a thin green box when the marking tool is bound.
- It does nothing until you mark its **plots**: bind the marking tool to it, draw boxes over tilled farmland, shift + left-click to save. Only farmland counts (outlined in green when bound); farmland tilled inside a saved box later counts too. Saving is refused, with the offending plots outlined in red, unless every plot can be walked to from the **top of the farm block** (keep it clear).
- **Labour:** each reachable plot has a load (wheat and beetroot 1, carrots and potatoes 2, empty plots the average of the mix). A novice farmer carries 32 (`farms.plotsPerWorker`), more with skill. Each farmer gets a **patch**: fields that grow most of the mix's largest crop go to the most capable farmer first, split where they run out; leftover load is untended. Farmers harvest and sow their own patch first, then help elsewhere; with nothing to do they walk their patch, and while they're at the farm by day its crops grow 1.5× as fast (`farms.tendingBoost`). Idle farmers stay around the farm by day.
- **Farm screen workers:** each farmer's skill, patch ("Fields 1, 2 (part)"), load / capacity and what they're doing (harvesting, sowing, hauling, tending, waiting, off duty, away). Hover for the patch's crops; click to outline it. Field headings list who tends them.
- **Staffing:** a farm wants its load over 32 workers, a Study Desk one. Every few seconds jobs are reallocated: workplaces fill by priority (farms before desks on a tie), each opening taking the free villager with the most experience in that job, then the longest-serving. If nobody is free, a higher-priority workplace takes the newest worker from a lower one. Otherwise nobody moves. Pinned villagers never move. Manage it in G → Jobs and People. Unemployed villagers lose the 10 work points of loyalty.
- **Work:** by day, workers walk to ripe crops and harvest them, and sow empty plots. The harvest goes **straight into the stockpiles**; if they wouldn't take all of it (no free or matching container), that crop isn't harvested. After a round the worker walks to a container the harvest went into (or the nearest stockpile block), as if carrying it. Beds, containers and controllers can be used from beside them level, one block up or down (bunks, stacked chests, a block set into the floor), or from on top. Workers without a body (or stranded) harvest 2 ripe crops every 5 s without walking (`farms.simulatedHarvests`).
- **Crop mix:** the farm screen's Crops section sets each crop's share in 10% steps (at most 100% in total); a new farm starts at 100% of whatever grows on it most, or wheat. Every empty plot, including one just harvested (its drops all go to the stockpiles first), is sown from the stockpiles with the crop furthest below its share, with a little randomness so crops scatter. Missing seeds are covered by the other crops in the mix; 0% crops are never planted; with no seeds at all a field shows "no seeds". "now" is each crop's actual share, yellow when it's more than 10 points off.
- **Right-click the farm** for its screen: workers, then each field (connected plots, terraces included) with its crops: ripe count, roughly how long until the rest are ripe (from vanilla's growth rule and the `randomTickSpeed` game rule; "too dark" below light 9), what one harvest gives after replanting, and whether the stockpiles would take it. Click a field to outline it; **Show unreachable plots** outlines the bad ones in red. The map's structure panel shows plots, ripe and workers.

### Stockpile

- **Stockpile** block (barrel + chest + planks, shaped: planks on top and bottom, barrel–chest–barrel in the middle). Place it inside your settlement in an enclosed room. Its working boundary starts as whatever part of the room no other structure uses; if the Town Hall already uses the whole room, shrink the Town Hall's with the Marking Tool, then bind the Marking Tool to the Stockpile to give it the space.
- Every container that shares a face with the working space (chests, barrels, shulker boxes, modded containers) is part of the stockpile. Each container holds one item type, its filter:
  - Dropping an item onto a free slot in the screen, dragging one from JEI onto a free slot, or putting items straight into an empty chest assigns that container.
  - The filter stays when the container empties; the item shows with a count of 0. Shift + right-click a 0 entry to remove its filter(s).
  - A container holding something other than its filter, or several types with no filter, is "mixed": it shows in the grid in red, its tooltip lists what it holds, and nothing can be taken from it until it's sorted.
- Right-click the Stockpile for the screen: one entry per item type (containers holding the same item are merged), counts shortened (1.5k, 2.3M), then one empty cell per free container. Search box on top, scroll with the wheel.
  - Empty hand: left-click takes a stack, right-click half. Shift + left-click moves a stack to your inventory.
  - Holding items: left-click on the grid stores them all, right-click stores one. Shift-click items in your inventory to store them.
  - The tooltip shows the exact count, the capacity, and what the shift clicks will do.
  - Ctrl + right-click any cell to close the screen and outline its container(s) in the world for 5 seconds, through walls (red for a mixed one).
  - Items are taken from containers in a fixed order (by position) and stored into containers already holding that item first, then free ones.
- Capacity per container is its slots × the item's stack size (a chest holds 1,728 cobblestone or 432 ender pearls). A chest half counts on its own, so a double chest is two containers.

### Resource deposits (debug view)

- Each mineral family (data files in `data/concord/concord/family/`) has deposits placed from the world seed: per 64 × 64-chunk region, a number within the family's density, centred at random, kept or dropped by biome rules, shaped per family as sheets (coal, iron...), belts (granite...), veins (gold, redstone) or blobs (copper, kimberlite), each with a rich core, a fade and thin streaks. Placer gravels hug rivers and bog iron swamps (`follow` in the data file). Nothing is saved; nothing in the world changes yet.
- **Map → Deposits** (operators, creative, or with the debug log): tints the map with one family's abundance, darker = richer; ◂ ▸ steps through families. With it on, the map zooms out to 257 × 257 chunks (about 4,000 blocks), deposits shown even where you haven't been. Hover a chunk for the abundance and the heights the family covers there (or its depth below ground if the chunk isn't loaded).
- The flat dev world is all plains, so biome rules don't show; use a normal world (`runClient -PdevWorld=false`) to see swamp-only bog iron, river placers, mountain-heavy copper and so on.

### Debug tool

- **Concord Debug Tool** (creative menu only, operators only). For development.
  - Right-click any controller: chat gets what the server knows (claim, settlement, room result with how long the flood fill took, working boxes, stockpile contents and scan time), and for 10 seconds the room (green), working space (blue), controller (orange), containers (yellow) and mixed containers (red) are outlined, through walls too.
  - Right-click any mob (villagers included; it won't open trading): its path is drawn live until you right-click it again or it dies/unloads. Grey nodes are behind it, cyan ahead, yellow from the mob to its next node, red the target. Chat gets its navigation type and speed, and then a line whenever what it's doing changes (its running goals, e.g. "farm work: tending at 12, 64, -40", "wandering", "going to bed at …").

### Debug event log

Dev runs (`runClient`, `runServer`) print Concord's events to operators' chat and to the log, tagged by kind: `[colony]`, `[settlement]` (founded, disbanded), `[controller]` (placed, removed, working boundary saved), `[villager]` (joined, died), `[meal]` (points needed, what was eaten, each villager's share, what carried over), `[policy]` and `[travel]`. It's controlled by the `concord.debugChat` system property, so a normal game never shows it; turn it off in dev with `-PdebugChat=false`.

### Utility tools

- **Marking Tool** (stick + string + white dye, shapeless). It edits a structure's **working space**: the part of its room it actually uses.
  - The **structural room** is the enclosed space the flood fill finds (the same check as founding), plus the furniture in it: beds, chests, anything with a block entity or that isn't a full block, and the controller itself. It's the hard limit, drawn as a thin green outline, and only changes when you change the walls.
  - The **working space** is the room cells covered by the controller's saved boxes, drawn thick. When a Town Hall is founded it's the whole room, split into as few boxes as fit. Boxes can poke into walls; only room cells count.
  - All marking outlines draw through walls, so you can see what you're selecting.
  - Right-click a working controller (founded, room enclosed) to bind. This loads its saved boxes into the tool's draft; right-click it again any time to throw away unsaved edits.
  - Right-click two blocks to add a box to the draft. Clicking part of the structure's space picks that block itself: furniture (beds, chests, workstations) or a controller for a room, farmland (or the crop on it) for a farm; the bound controller works as a corner while a box is half drawn. Anything else, like a wall or the floor, picks the space in front of the face you click. A white outline shows which cell a click would pick. Sneak + right-click removes the box you're looking at (outlined in orange while you sneak, within 32 blocks); with a half-drawn box it cancels that instead.
  - Edits only change the draft, so it can be invalid for a while. **Shift + left-click** checks and saves it. On save, the covered space is re-split into as few boxes as fit, so adjacent boxes join and parts poking into walls are trimmed. It's refused if the draft is empty, a box lies wholly outside the room, a box shares room cells with another controller's space, or a box is over 32 blocks on a side. Saving also refuses if the room has stopped being enclosed.
  - Colours: yellow controller, green room, blue saved working space, cyan when the draft differs from what's saved, orange the box you'd remove, white the box being drawn.
- **Claim map** (press **J**, or the Map tab in the admin menu): a top-down map of the chunks around you. The terrain is drawn like a vanilla map from what your client has loaded (chunks it hasn't are dark). Claims are tinted and outlined in their settlement's colour: each colony has its own hue, and its settlements are slightly different shades. **Layers** (toggle buttons, remembered): **Claims** and **Structures**; Appeal and Pollution are placeholders for later. Structures show as their block icon, and zoomed in, their working space is drawn block for block. **Click a structure** for a details panel in place of the legend (settlement, room, working space, and villagers for a Town Hall or contents for a Stockpile); your own Town Halls get a **Travel here** button there. The legend always lists all your settlements in this dimension, even ones far out of view, and clicking any legend row opens its Town Hall's panel the same way. Ctrl + click a structure to outline it in the world. You show as an arrow. The legend lists settlements by colony (★ = capital). Scroll or − / + to zoom from 5 × 5 to 33 × 33 chunks (the server caps it with `maxViewRadius`). Hover a chunk for its owner and coordinates.
- **Claim borders** (press **K**, or the button in the admin menu): draws a coloured fence along the edges of every claim within 6 chunks, the full height of the world like F3 + G chunk borders, with posts every 2 blocks and rails every 4 fixed to the world grid. Updates as you move.

All keys are rebindable under Controls → Concord.

- Settings are in `config/concord-server.toml` in the game folder (`run/config/` in dev), shared by every world: claim radius, room checks, name length, use range, marking limits, claim views, Town Hall travel and villagers/meals. A world can override them with its own copy in `<world>/serverconfig/`. NeoForge reloads the file while the game runs.

## Building

You need **JDK 21** (for example Eclipse Temurin 21). The Gradle wrapper fetches everything else.

```
gradlew.bat runClient    # start a dev client straight into the dev world (a creative flat world kept between runs)
gradlew.bat runClient -PfreshWorld       # replace the dev world with a new one
gradlew.bat runClient -PdevWorld=false   # start at the title screen instead
gradlew.bat runClient -PdebugChat=false  # without the debug event log in chat
gradlew.bat test         # run unit tests (room scanner, outline, box rules)
gradlew.bat build        # build the jar into build/libs
```

The first run downloads Minecraft and NeoForge, so it takes a few minutes.

> The pure-Java parts (room scanner, box rules) are unit tested. Everything else is compiled against the NeoForge 21.1.268 jar before each change, but rendering and screens can only really be checked in game.

## Quick test in game

1. `gradlew.bat runClient`. It skips the menus and opens a new creative flat world called `concord-dev` (peaceful, no daylight cycle, no weather, no mob spawns, permanent night vision). Each launch deletes the previous `concord-dev` and starts clean, so build anything you want to keep in another world.
2. Build a small room: walls, floor, roof, one door. Put a Town Hall inside on the floor.
3. Right-click it, enter names, press Found. Chat confirms the capital and its claimed chunks.
4. Press G: the menu shows the colony and settlement.
5. Knock a hole in a wall of a second room and try again: it should refuse with a "not enclosed" message. A Town Hall in a big cave says the space is too big instead.
6. Break a wall of the first room: chat says the room is broken; the admin menu shows it. Put the wall back: chat says it's enclosed again.
7. Craft a Marking Tool and right-click the Town Hall: the working space (blue) covers the whole room. Sneak + right-click to remove it (only the thin green room is left), draw a smaller box inside, then shift + left-click to save. Try saving with no boxes, or with a box outside the room: both should be refused.
8. Press J for the claim map and K for borders. Found a second settlement at least 3 chunks away, stand next to one Town Hall, open the map, click the other Town Hall and press Travel here: you should arrive beside it.
9. Shrink the Town Hall's working boundary to part of the room, place a Stockpile in the room, then a few chests along the walls. Put cobblestone in one chest by hand, open the Stockpile: cobblestone shows with its count. Drop dirt onto a free slot, take it all back out (dirt stays at 0), then shift + right-click it to free the chest. Mix two items in one chest by hand: it shows in red. Ctrl + right-click it to see which chest it is. With JEI open, drag an item onto a free slot.
10. Found a settlement: two villagers appear by the Town Hall. Put bread in a Stockpile's chest and wait 10 minutes: the bread count drops by 2. To test faster, set `mealIntervalTicks` to 200 in `run/config/concord-server.toml` (`/time add` doesn't help: it moves the clock, not game time). Open G → Settlement and click a villager to see the meal. Remove all food and wait for the next meal: chat says the settlement went short and loyalty drops. Put a bed against the Town Hall's working space: housing goes to 100%.
11. Try to break the Town Hall: it refuses. G → Settlement → Disband, twice: the settlement is gone, its villagers vanish, and the Town Hall can now be broken. On a capital, the button says it disbands the colony and takes every settlement with it.

## Layout

| Package | What's in it |
| --- | --- |
| `dev.concord` | Mod entry point, registries, server config |
| `dev.concord.block` | Town Hall block, the controller marker interface |
| `dev.concord.item` | Marking Tool |
| `dev.concord.data` | Colonies, settlements and their saved data (`data/concord.dat` in the overworld) |
| `dev.concord.room` | Room scanner and box rules, plain Java with no Minecraft types, unit tested |
| `dev.concord.sim` | Policies, portioning and loyalty maths, plain Java, unit tested |
| `dev.concord.entity` | The villager entity |
| `dev.concord.menu` | Stockpile menu |
| `dev.concord.debug` | Debug tool |
| `dev.concord.settlement` | Founding rules, room re-checks, marking rules, claim protection |
| `dev.concord.network` | Packets between client and server |
| `dev.concord.client` | Screens, keybinds, claim map, world overlay, client setup |

## Not done yet

- Skill only reaches apprentice, and only scholars use it so far.
- Births and immigration, and what loyalty actually does
- Claim growth, border push-back and access levels (visitor, market only)
- Structures beyond the Town Hall and Stockpile; settlement construction drawing from the stockpile
- A proper Town Hall texture (it borrows vanilla bookshelf and plank textures)
