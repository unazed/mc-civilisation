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
- Your first settlement is your **capital**. Later ones join the same colony, and **need settlers**. Every settlement keeps at least 2 villagers (`minVillagersKept`), so the founding screen lists only settlements with more than that, each with how many it can spare and a [-] n [+] picker (shift jumps to 0 or the most). You need at least 2 settlers in total (`settlersRequired`); each settlement sends its newest arrivals. They keep their meal history, restart their tenure, and appear beside the new Town Hall. If your colony can't spare enough, the Town Hall says so instead of opening the screen. With only the capital's 2 starting villagers you can't found a second settlement yet: wait for births (see Villagers).
- Other players can't break or place blocks inside your claims (ops can).
- **Claimed chunks stay loaded** (and fully ticking) as long as the server runs, so settlements keep eating and running while nobody is near: 9 chunks per settlement. Both are config options under `chunkloading` (`loadClaimedChunks`, `tickClaimedChunks`). Saved tickets are rebuilt from the settlements every time the world loads, so a disbanded settlement or a config change never leaves chunks stuck loaded.
- Press **G** (rebindable under Controls → Concord), or right-click a founded Town Hall, to open the **administration menu** (see below).
- The Town Hall's room is **re-checked** on the tick after any block changes inside the claims, and every 100 ticks as a sweep. If it stops being enclosed (a wall knocked out, the door removed), you're told why and the settlement is flagged "room broken" in the admin menu until it's fixed. For now the flag is all it does; later it'll stop the settlement working.
- A founded Town Hall **can't be broken** (by hand, in creative, or by explosions). To end a settlement, use **Disband settlement…** in the admin menu (G → Settlement). It opens a screen asking where its villagers go: a number for each of your other settlements (longest-serving move first, and appear there when it's loaded); anyone not sent is forgotten. Its claims are freed and the Town Hall becomes an ordinary block you can break. **Disbanding the capital ends the whole colony**: the screen says so, every settlement goes, every villager is forgotten, and the capital is never handed on. (If a Town Hall vanishes some other way, like `/setblock`, its villagers are forgotten and the same capital rule applies.)
### Villagers, meals and loyalty

- A colony's **capital** starts with **2 villagers** beside its Town Hall and **no food**; later settlements are founded by villagers moving there (below): stock some in a Stockpile before the first meal. They're Concord's own villager entity (vanilla villager looks for now), wander within 24 blocks of the Town Hall and open doors. Right-click one for a status line. If one dies, it's gone and you're told.
- Each villager is a record in the settlement's data; the entity is just its body. Up to 16 per settlement get a body (config); the rest would be simulated, eating the same way.
- **Births.** At each day close (after payday) a settlement weighs its food: servings in store over servings eaten a day. After **2 closes in a row with at least 3 days of food**, half its villagers (rounded down, picked at random among those not already expecting) each check every day the food holds. A villager projects the cover over a gestation from the trend since the streak began, weighted by their **foresight**, ignoring part of a fall by their **optimism** (both traits 0–100%). If they still see 3 days of food they roll 25%: × 1.25 thriving, × 0.5 unsettled, never when restless. A hit means a child is due in **3 days**, whatever happens meanwhile, unless the parent dies or leaves the colony first. The child is an adult novice who joins the parent's settlement (you're told in chat) with the parent's traits ± 0.15. A newborn can't have children of its own for **5 days**, and a parent rests **3 days** after a birth. Villagers from before births get traits from their id; starting villagers roll them. Beds are up to you. Configurable under `[births]`.
- **Meals** follow hunger and timetables (see Hunger, meals and pay below). Food value uses vanilla nutrition: a standard meal is 5 points (bread). Uncooked food (anything that smelts into another food) gives half; harmful food (rotten flesh, spider eyes) isn't eaten. If a sitting goes short you get a chat message.
- Each villager remembers their last 6 sittings; the average is their **food** factor (up to 1.2 when overindulging). **Housing** is 1 with a bed in a House, 0.5 with a makeshift bed, 0 without (see Housing). **Work** is 1 with a job (see Farms), 0 without, and drops with kept-up overwork (see Work hours). **Pay** is their recent paydays against the going wage (up to 1.25 when overpaid; see below). **Loyalty** = 30 × food + 25 × housing + 25 × pay + 10 × work + 10 for amenities, which aren't in yet and count as met. Bands: over 100 thriving, 80–100 content, 60–79 unsettled, under 60 restless. The band sets part of a villager's productivity (see Work hours).
- The **administration menu** (G) fills the screen: a sidebar tree on the left (click a settlement's name to fold it), the page on the right. It reopens on the page you left. Drag the line between the sidebar and the page (and between a page's table and its details) to resize; double-click it to reset. Widths are kept for the session.
  - Tables size their columns to what's in them. Steppers, dropdowns and anything left of them always show in full; other columns shrink first, and text cut short shows in full in its tooltip. If the columns still don't fit, shift + wheel scrolls the table sideways. Hover a column header for what it means, where it has a tooltip.
  - **Colony → Overview:** research, then every settlement with population, loyalty and days of food, plus alerts (no stockpile, food under a day, villagers without beds, room broken, short of workers). Click an alert or a name to go to the page that deals with it.
  - **Colony → Research**, and **Map** (opens the claim map).
  - **Colony → Timetables** (once Timekeeping is researched): see Work hours.
  - **Settlement → Summary:** its numbers, and Disband. **Expecting** shows how many are due and the next (hover for who and when); **Births** says "allowed", or in amber what's holding them back (days of food, days held, fewer than 2 villagers; hover for both); beds count the expected ("4 / 4 +2 expected", amber when they won't fit).
  - **Settlement → People:** a table of villagers (click a header to sort). Select one for loyalty factor by factor, **productivity** (hover for its parts: loyalty band, fatigue, days overworked, hours worked today), recent meals, tenure, traits (hover for what they do), when they're due if expecting, and job (click it to open that workplace; "+1" when they work more than one place), their **timetable** (with Timekeeping; click to change it), plus **Pin** (never moved by allocation) and **Assign…** (move them somewhere and pin them).
  - **Settlement → Jobs:** each workplace with workers / allowed, **Priority** (click for high / normal / low) and **Cap** (`- n +`: click the left or right half; – is none). Under it, unemployed and how many are missing (hover for who and where). Select a workplace to list its workers.
  - **Settlement → Wages:** per profession (Farmer, Scholar): workers, the **going** wage, what's **offered** (being fed plus the basket) and the average **pay** factor, all in labour-hours a day; then its **basket**: an item (dropdown from what the stockpiles hold) and a count a day per line (`- n +`, shift for 8; × removes it), up to 6 lines, and **+ item**. Hover a line for its value.
  - **Settlement → Market:** one commodity's history (click its name to pick another: anything in demand or made here, most in demand first). Tick statistics to show: value, scarcity, cover, demand, stock, labour. They're drawn in stacked panes by unit (hours, scarcity, days, items), each with its own axis, fixed over all the history so lines don't move when zooming. The wheel zooms the time axis around the cursor, dragging pans, and **all / 7 d / 1 d** jump to a span ending now. Hover for every value at that time. Each settlement samples its moving items every hour (kept for a week) and keeps each day's average of those samples (for `economy.history.days`, 30), up to `economy.history.maxItems` (64) items; an item idle for the whole history drops out. The page asks for the one commodity it shows, about every 10 s.
  - **Settlement → Buildings:** every structure with its position and status. Clicking one outlines it in the world for 5 s.
  - **Settlement → Policies:** click a policy's button to cycle it. **Portioning** (fair share / longest-serving first / hungriest first) decides who goes short; **food order** (plainest first / most filling first) decides what's eaten. "Apply to all settlements" needs a second click within 4 s.

### Hunger, meals and pay

- **Hunger** builds by the hour, in standard meals: 8 hours of farm work make one meal of hunger, 10 hours of study one, 16 hours of free time (sleep included) one, so a standard day costs 2 meals and a 12-hour farm day 2.25. Skill eases work hunger (an apprentice's ÷ 1.1). Hunger owed stops building at 3 meals; eating more than needed leaves them up to half a meal full.
- **Sittings** come from each villager's timetable: on waking (when their work starts), after work, and midday if their work spans 10 hours or more, so at most three a day. Without work: 06:00 and 18:00. At a sitting each villager is served the hunger they've built since the last one, to the nearest half serving (at most 1.5); a deficit from short or small meals doesn't add servings. Food is drawn in the food order policy, servings are split by the portioning policy, and leftovers carry over. Each sitting's **fed** score is meals eaten over servings served (so small portions score under 1, big ones up to 1.2). With the daylight cycle off the clock stands still, so sittings come every 8,000 ticks instead (`economy.hunger.stillClockSittingTicks`).
- **Demand.** Every draw from the stockpiles is logged by use (meals, wages, other: sowing and the Workbench) and kept as a rolling daily average per item (`economy.value.dailyWeight`).
- **Labour value.** Each item's labour per unit is colony-wide worker-hours over units made, as a rolling average: farm hours go to each crop by the farm's mix (load share), harvests count the crop's main item (seeds are a by-product unless that's all it gives); Study Desk hours over research points made. Anything villagers don't make is worth what its cheapest recipe's inputs take (crafting and cooking); food with no villager work behind it is worth `baseMealHours` (0.5 h) a meal of nutrition, any other item `baseItemHours` (0.1 h).
- **Value** = labour × **scarcity**, where scarcity = (3 days ÷ days of cover)^0.5, kept between 0.5 and 3; something nobody uses sits at 0.5. Cover for scarcity is judged on stock averaged over about a day (updated hourly), so meal times and harvests don't swing values within a day.
- **Paydays** close each day (game time). The **going wage** is the larger of being fed (their meals a day × what a meal is worth here) and 30% of the value they made (a rolling average: a farm's harvest at its labour value, shared by its workers' hours × skill × productivity; a scholar's points likewise). They **get** their food factor × being fed, plus their profession's wage basket, taken from the stockpiles (longest-serving first) and valued at today's values; goods their profession wants (data tags `concord:wants/farmer`, `concord:wants/scholar`) count fully, others at half. **Pay** for the day is what they got over the going wage, capped at 1.25; the pay factor is the average of the last 3 paydays (1 before the first).
- **Granary** (made at the Workbench once researched: 6 planks, 2 barrels, a hay bale). A Stockpile accessory: place it in a Stockpile's working space or lining it, like a container. Right-click for its screen: days of food and meals a day (hover for servings in store), then each food with its stock, **portion** (items per serving: a stepper in half items, shift for whole ones; grey until set, starting from the standard), what a serving is in standard **meals** (amber when rationing, green when overindulging), **demand** a day (hover for meals / wages / other), days of **cover** (red under 1, amber under 3) and **value** (hover for labour × scarcity). Scarcest first.
- Everything here is configurable under `[economy.hunger]`, `[economy.value]` and `[economy.wages]`.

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
- Research belongs to the colony. It makes 20 points a day on its own (`research.basePerDay`), plus 100 per standard work day at a Study Desk (`research.deskPerDay`; counted while a scholar is on shift there, so 8 h gives 100 and 12 h gives 150), times the scholar's skill and productivity. A desk seats one at a time. Each desk is a job (filled before farms); right-click a desk to see who works it. A scholar becomes an apprentice (×1.25) after 3 days at the desk.
- **G → Research:** points a day, then every tech you can research now with its progress, a share (-/+, 0–10; points split by share), and a samples toggle. With samples on, they're taken from the stockpiles once (all at once, when they're all there) and that tech researches 1.5× as fast from then on (`research.sampleBoost`). Points with nowhere to go wait in a pool. Researched and locked techs are listed below.
- Techs: **Workbench** (100 points; samples: a crafting table and 8 sticks) unlocks the Workbench's menu and Houses in it. **Agriculture** (200; 8 wheat seeds, 4 wheat) needs it and unlocks the Farm. **Granary** (150; 4 bread, a hay bale) needs Agriculture and unlocks the Granary. **Timekeeping** sits outside the web for now: it's never researched with points, only granted with `/concord research add timekeeping`, and it unlocks timetables. It's hidden on the Research page until granted. The owner gets a chat message when one finishes.
- **Workbench:** right-click for the blocks you can make, what each needs against what the stockpiles hold, and a Make button. The materials come out of the stockpiles; the block goes into your inventory. No extra labour cost: you're the builder.

### Farms

- **Farm** block, made at the Workbench once Agriculture is researched (7 planks, a hoe, a composter, from the stockpiles). Place it anywhere in your settlement: farms are open-air, so there's no room. Instead it has a **range boundary**: 32 blocks sideways and 16 up or down from the block (config `farms.range`, `farms.rangeVertical`), drawn as a thin green box when the marking tool is bound.
- It does nothing until you mark its **plots**: bind the marking tool to it, draw boxes over tilled farmland, shift + left-click to save. Only farmland counts (outlined in green when bound); farmland tilled inside a saved box later counts too. Saving is refused, with the offending plots outlined in red, unless every plot can be walked to from the **top of the farm block** (keep it clear).
- **Labour:** each reachable plot has a load (wheat and beetroot 1, carrots and potatoes 2, empty plots the average of the mix). A novice farmer carries 32 (`farms.plotsPerWorker`), more with skill. Each farmer gets a **patch**: fields that grow most of the mix's largest crop go to the most capable farmer first, split where they run out; leftover load is untended. A farmer's capacity also scales with their hours at that farm (a standard day = 1) and their productivity. Farmers harvest and sow their own patch first, then help elsewhere; with nothing to do they walk their patch, and while they're at the farm on shift its crops grow 1.5× as fast (`farms.tendingBoost`). Idle farmers stay around the farm while on shift.
- **Farm screen workers:** each farmer's skill, patch ("Fields 1, 2 (part)"), load / capacity a day and what they're doing (harvesting, sowing, hauling, tending, waiting, off duty, away). Hover a name or patch for the patch's crops, the load for how their capacity is worked out (`32 × 1.25 skill × 0.75 hours × 1.10 productivity = 33`); click a farmer to outline their patch. Hover the Skill, Load and Doing headers for what they mean.
- **Staffing:** a farm wants its load over 32 workers, a Study Desk one, each for a standard day (worker-hours; see Work hours). Every few seconds jobs are reallocated: workplaces fill by priority (farms before desks on a tie), each opening taking the free villager with the most experience in that job, then the longest-serving. If nobody is free, a higher-priority workplace takes the newest worker from a lower one. Otherwise nobody moves. Pinned villagers never move. Manage it in G → Jobs and People. Unemployed villagers lose the 10 work points of loyalty.
- **Work:** on shift, workers walk to ripe crops and harvest them, and sow empty plots. The harvest goes **straight into the stockpiles**; if they wouldn't take all of it (no free or matching container), that crop isn't harvested. After a round the worker walks to a container the harvest went into (or the nearest stockpile block), as if carrying it. Beds, containers and controllers can be used from beside them level, one block up or down (bunks, stacked chests, a block set into the floor), or from on top. Workers without a body (or stranded) harvest 2 ripe crops every 5 s on shift without walking (`farms.simulatedHarvests`, times productivity).
- **Crop mix:** the farm screen's Crops section sets each crop's share in 10% steps (`- 30% +`) (at most 100% in total); a new farm starts at 100% of whatever grows on it most, or wheat. Every empty plot, including one just harvested (its drops all go to the stockpiles first), is sown from the stockpiles with the crop furthest below its share, with a little randomness so crops scatter. Missing seeds are covered by the other crops in the mix; 0% crops are never planted; with no seeds at all a field shows "no seeds". "now" is each crop's actual share, yellow when it's more than 10 points off.
- **Right-click the farm** for its screen: three sections, Crops, Workers and Fields, each folded to start (click a heading or a field's name to unfold). The screen scrolls as one.
  - A **field** (connected plots, terraces included) shows its plot count (red with a problem; hover for empty plots, unreachable plots, missing seeds and who tends it), how many are ripe and when the next crop will be. Click elsewhere on its row to outline it.
  - Unfolded, a row per **crop**: plots, ripe / plots (hover for how many are at each growth stage) and roughly how long until the rest are ripe (from vanilla's growth rule and the `randomTickSpeed` game rule; "too dark" below light 9). Hover the time for the exact estimate and the clock time it lands on; hover the crop's name for what one harvest gives after replanting. If the stockpiles wouldn't take the harvest, the time turns red and its tooltip says so.
  - **Show unreachable plots** outlines the bad ones in red. The map's structure panel shows plots, ripe and workers.

### Work hours, timetables and fatigue

- **Clock time.** Day time 0 is 06:00 and 1,000 ticks is an hour, so sunrise is 06:00 and sunset about 18:00 to 19:00. The claim map shows the time beside its title. A work day runs from 06:00 to 06:00; with the daylight cycle off (the dev world), days never end, so fatigue stands still.
- **The standard day** is one job block from 06:00 for 8 hours (`timetables.standardStart`, `productivity.fatigue.baselineHours`). Everyone keeps it unless their colony has **Timekeeping** and puts them on a timetable. A workplace can only be worked in its **window**: farms 06–18, Study Desks 06–22 (`timetables.farmHours`, `timetables.studyHours`). Off shift, villagers idle by the Town Hall and sleep at night as before; on a late shift they don't go to bed.
- **Timetables** (G → Colony → Timetables, with Timekeeping) belong to the colony. Each is a list of blocks: **job** (whatever job allocation gives them), **farm** or **study** (placed at a workplace of that kind), each over clock hours, which may run past midnight. Blocks can't overlap, and there's at most one job block. On the page: the standard day (read-only) and your timetables on the left; the selected one on the right as a 24-hour strip (hours outside a block's window dimmed and not counted; a red dot under it marks the time now, green marks over it the sittings; hover one for why it's then), its total hours (amber with how far over the standard day), and its blocks: kind (dropdown; hover for its window and how many of its hours count), start and end (`- 14 +` steppers), and × to remove. **+ Block** adds a two-hour farm block in the first free hours from 06:00; **New** and **Rename** take a name; **Delete** needs a second click within 4 s. Put villagers on one from People, or with `/concord timetable assign`.
- **Staffing in worker-hours.** Each workplace wants a standard day per worker it calls for. Farm and study blocks are placed first, longest-serving first, at the workplace of their kind they help most (higher priority, food before research, most hours still wanted); a block stays where it was while that workplace still wants it, and a desk seats one at a time. Job allocation then fills what's left with villagers whose timetable has a job block (anyone without one gives up their job).
- **Fatigue.** At the end of each day, hours worked over the baseline add 1 fatigue an hour; a day at or under it takes off 4, plus 0.5 per hour under. Fatigue never goes below 0 (working less gives no bonus) and stops at 40. Above 8 fatigue, output falls 4% a point, down to 40%. So a few 12-hour days pay off, and a run of them doesn't.
- **Strain.** A day that ends over the fatigue threshold counts up a strain day (a day under it counts one down). Past 3 strained days, each one takes a quarter off loyalty's work factor.
- **Productivity** multiplies everything a villager's work makes, on top of skill: the loyalty band (content ×1.1, thriving ×1.1 plus 1% a point over 100, unsettled ×1, restless ×0.8) times fatigue's efficiency. It scales desk research, farm capacity and simulated harvests. Shown in People (hover for the parts), on the Research page's scholars and in a farmer's capacity tooltip.
- Everything here is configurable under `[productivity]`, `[productivity.fatigue]` and `[timetables]`.

### Commands

Operators only (permission 2). Without a player named, they act on your own colony.

- `/concord research add|remove <tech> [player]`, `/concord research list [player]`: grant or take back a tech (taking one back leaves techs that need it researched), or list what's researched.
- `/concord timetable list|new <name>|add <name> <kind> <start> <end>|clear <name>|delete <name>`, `/concord timetable assign <villager> <timetable|standard>`: the same as the Timetables page. Villager names that repeat take `#1`, `#2`…
- `/concord villager <name>`: their timetable and where each block goes, hours today, fatigue, strain, productivity and work factor. `/concord villager <name> fatigue <value> [strain]` sets fatigue and strain.
- `/concord time set <hh> [mm]`, `/concord time query`: clock time. `set` moves to that time of the current day, so the day count and work days don't jump (unlike `/time set`).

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
  - Shift + right-click a villager: an editor for its food (every remembered meal), fatigue, strained days, hours worked today, farmer and scholar experience (with the skill they give), tenure, timetable and pin. Each is a `- value +` stepper (shift for bigger steps) or a dropdown or toggle, and applies at once; the header shows loyalty and productivity.
  - Right-click any mob (villagers included; it won't open trading): its path is drawn live until you right-click it again or it dies/unloads. Grey nodes are behind it, cyan ahead, yellow from the mob to its next node, red the target. Chat gets its navigation type and speed, and then a line whenever what it's doing changes (its running goals, e.g. "farm work: tending at 12, 64, -40", "wandering", "going to bed at …").

### Debug event log

Dev runs (`runClient`, `runServer`) print Concord's events to operators' chat and to the log, tagged by kind: `[colony]`, `[settlement]` (founded, disbanded), `[controller]` (placed, removed, working boundary saved), `[villager]` (joined, died), `[meal]` (points needed, what was eaten, each villager's share, what carried over), `[policy]` and `[travel]`. It's controlled by the `concord.debugChat` system property, so a normal game never shows it; turn it off in dev with `-PdebugChat=false`.

### Economy traces

- `/concord trace start [name]` records every economy step to `<world>/concord/traces/<name>.jsonl`, one JSON object a line: hunger updates, who's due to eat, each sitting (diners, foods found, draws, shares), stockpile draws, harvests, demand and labour at each day's close, value made, paydays, and the hourly stock averages and scarcity. Each record holds the step's inputs and outputs, and the trace begins with the config in force. `/concord trace stop` ends it (so does the server stopping); `/concord trace status` shows how far it's got. Off, it costs nothing.
- Rows that would otherwise come out in hash order (demand, labour, stock averages, samples) are sorted by item, so traces from different runs diff cleanly.
- `ReplayTest` replays every trace in `src/test/resources/traces`: each step is run through the economy's modules from its recorded inputs and must give the recorded outputs byte for byte (see that folder's README).

### Forecasts

- `/concord forecast export [name]` writes your colony as it stands to `<world>/concord/forecasts/<name>.json` (default `forecast`): the economy's books, each villager's hours by workplace, every farm plot (crop, age, soil, light, reach), the stockpiles' room, item food values and recipes, and each crop's harvests sampled from its loot table. It's plain, indented JSON, so it can be edited by hand.
- `/concord forecast run <name> [days] [runs] [seed]` (30 days, 20 runs, seed 1 by default) runs it off the server thread and writes CSVs to `<world>/concord/forecasts/<name>/`: `market.csv` (per item per day: stock, demand, cover, labour, scarcity, value, as daily means of hourly samples), `villagers.csv` (hunger, fed, pay, loyalty, productivity, fatigue, value made, wage and what they got), `settlements.csv` (servings wanted and given, servings in store, harvests, untended and waiting ripe plots, a meal's value), `colony.csv` (research) and `summary.csv` (each figure across runs: mean, p10, p50, p90, min, max). Day 0 is the rest of the day you exported on.
- Outside the game: `gradlew forecast --args="<scenario.json> [--days N] [--runs N] [--seed N] [--events file] [--out folder] [--trace]"`. `--trace` also writes the first run's steps as a trace, in the same format as `/concord trace`.
- Events go in `<name>.events.json` beside the scenario, a list of `{"day": 2.5, "kind": ..., ...}` (`day` counts from the start; `settlement` defaults to the first): `stock` (`item`, `amount`, negative takes away), `growth` (farm `target` or `"*"`, `amount` times the growth rate until day `until`), `leave` and `join` (`target` is the villager; a newcomer called `name` works the same hours), `portion` (`item`, `amount`), `wage` (profession `target`, `item`, `amount` a day), `mix` (farm `target`, seed `item`, `amount` percent) and `policy` (`target` `portioning` or `food_order`, value in `name`).
- Each run steps the game's ticks with the same economy modules the game uses. Crops grow by vanilla's random-tick odds (tending ×1.5 in a farmer's patch while they're there), farmers on shift keep their patches harvested and sown, and research, fatigue and loyalty work as in game. What it doesn't do: rerun job allocation (everyone keeps their hours; `join` copies someone's), notice anything done by hand (only events), or update growth speed for moisture changes.

### Balance sweeps

- `balance/` holds made-up colonies and the sweeps over them. A **blueprint** (`*.blueprint.json`) describes a fresh colony: groups of villagers (`farmer`, `scholar` or `idle`, a count, clock hours, experience), fields (width × depth, crop mix, planted in `block`s or `rows`, wet or dry, crops `fresh`, `ripe` or `random`), stock, optional stockpile room (`chests`), portions, wages, policies, and `overrides` that set anything in the built scenario by path (`"rules.tending": 2`). Items, crops and config come from `tables`, a scenario exported from the game (`vanilla.tables.json` is one with its colony removed), so loot and food values are the game's own.
- A **sweep** (`*.sweep.json`) varies a blueprint along axes: each axis has values and the blueprint paths they set, as expressions over the axis values (`"villagers[1].count": "round(farmers * (mouths - 1))"`). Every point runs over the same seeds for `days`, with optional `events`. `gradlew sweep --args="balance/naive.sweep.json"` writes `balance/naive-report/report.html` and `points.csv`.
- Each run is reduced to balance metrics: first shortfall (the first day a sitting gives less than wanted; never if none), warning before it (days since cover fell under 3), back to fed after it (days until two shortfall-free days), servings given of wanted, the trend of food in store over the last third, fed and loyalty at the end, plots untended, harvests a day. Across seeds each gets a median, p10, p90, mean and how often it happened.
- `balance/balance.json` says what balance means: **targets** (a stat of a metric at the points matching `at`, within `min`/`max`) and **lines** (a stat at a threshold, like the food trend at 0); where a line is crossed along an axis is a critical point.
- The report is one HTML page that works offline: targets as pass/fail cards, a heatmap over the first two axes (any metric and stat; other axes picked) with the lines drawn across it, a metric along any axis with its p10–p90 band and crossings, the selected point's days (food in store, fed, loyalty, harvests), and the critical points from the selected point.

### Utility tools

- **Marking Tool** (stick + string + white dye, shapeless). It edits a structure's **working space**: the part of its room it actually uses.
  - The **structural room** is the enclosed space the flood fill finds (the same check as founding), plus the furniture in it: beds, chests, anything with a block entity or that isn't a full block, and the controller itself. It's the hard limit, drawn as a thin green outline, and only changes when you change the walls.
  - The **working space** is the room cells covered by the controller's saved boxes, drawn thick. When a Town Hall is founded it's the whole room, split into as few boxes as fit. Boxes can poke into walls; only room cells count.
  - All marking outlines draw through walls, so you can see what you're selecting.
  - Right-click a working controller (founded, room enclosed) to bind. This loads its saved boxes into the tool's draft; right-click it again any time to throw away unsaved edits.
  - Right-click two blocks to add a box to the draft. Clicking part of the structure's space picks that block itself: furniture (beds, chests, workstations) or a controller for a room, farmland (or the crop on it) for a farm; the bound controller works as a corner while a box is half drawn. Anything else, like a wall or the floor, picks the space in front of the face you click. A white outline shows which cell a click would pick. Sneak + right-click removes the box you're looking at (outlined in orange while you sneak, within 32 blocks); with a half-drawn box it cancels that instead.
  - Edits only change the draft, so it can be invalid for a while. **Shift + left-click** checks and saves it. On save, the covered space is re-split into as few boxes as fit, so adjacent boxes join and parts poking into walls are trimmed. It's refused if the draft is empty, a box lies wholly outside the room, a box shares room cells with another controller's space, or a box is over 32 blocks on a side. Saving also refuses if the room has stopped being enclosed.
  - Colours: yellow controller, green room, blue saved working space, cyan when the draft differs from what's saved, orange the box you'd remove, white the box being drawn.
- **Claim map** (press **J**, or the Map tab in the admin menu): a top-down map of the chunks around you, with the clock time beside its title. The terrain is drawn like a vanilla map from what your client has loaded (chunks it hasn't are dark). Claims are tinted and outlined in their settlement's colour: each colony has its own hue, and its settlements are slightly different shades. **Layers** (toggle buttons, remembered): **Claims** and **Structures**; Appeal and Pollution are placeholders for later. Structures show as their block icon, and zoomed in, their working space is drawn block for block. **Click a structure** for a details panel in place of the legend (settlement, room, working space, and villagers for a Town Hall or contents for a Stockpile); your own Town Halls get a **Travel here** button there. The legend always lists all your settlements in this dimension, even ones far out of view, and clicking any legend row opens its Town Hall's panel the same way. Ctrl + click a structure to outline it in the world. You show as an arrow. The legend lists settlements by colony (★ = capital). Scroll or − / + to zoom from 5 × 5 to 33 × 33 chunks (the server caps it with `maxViewRadius`). Hover a chunk for its owner and coordinates.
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
| `dev.concord.sim` | Policies, portioning, loyalty, fatigue, timetables and shift allocation maths, plain Java, unit tested |
| `dev.concord.entity` | The villager entity |
| `dev.concord.menu` | Stockpile menu |
| `dev.concord.debug` | Debug tool, villager editor |
| `dev.concord.command` | `/concord` commands |
| `dev.concord.settlement` | Founding rules, room re-checks, marking rules, claim protection |
| `dev.concord.network` | Packets between client and server |
| `dev.concord.client` | Screens, keybinds, claim map, world overlay, client setup; `client.ui` is the GUI kit every screen is built from (shell, pages, tables and cells, folds, splits, popups) |

## Not done yet

- Skill only reaches apprentice, and only scholars use it so far.
- Immigration, and the rest of what loyalty does (restless villagers leaving)
- Where Timekeeping sits in the research web
- Claim growth, border push-back and access levels (visitor, market only)
- Structures beyond the Town Hall and Stockpile; settlement construction drawing from the stockpile
- A proper Town Hall texture (it borrows vanilla bookshelf and plank textures)
