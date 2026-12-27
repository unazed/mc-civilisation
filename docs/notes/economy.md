# Economy, forecasts and the chains page

`settlement/Economy`, `Meals`, `Wages`, `Granary`, `MarketHistory`, `Births`, `Walking`; pure
`sim/econ`, `sim/forecast`, `sim/chains`; saved in `data/EconomyData`.

## How it works

- Hunger builds by activity (farm 1/8, study 1/10, free 1/16 meals an hour). Sittings at wake, the
  meal hour and after work by timetable; every timetable has a fixed, movable 1 h meal, never
  worked.
- Value = colony labour per unit (recipes for the rest, base values otherwise) × scarcity (days of
  cover, on stock averaged over about 24 h).
- A crop's labour is averaged over about ten days (`LabourModule.CROP_WEIGHT`; everything else goes by `dailyWeight`):
  hours go in daily, harvests come days apart, and at 0.3 a tomato came to five hours' work between two. What a seed is
  grown for is `EconomyData.mainCrops`, saved; hours booked to a seed before that was known move over (`settleSeeds`).
- **What went into a thing is part of its value** (the owner's ask, 2026-12-26), through however many
  structures: the books keep what was used on each item beside its units (`ColonyEcon.inputs`, rolled on by
  `LabourModule`), and `LabourValue` adds that at its own value to the hours a unit. It's what was really used,
  never read off a recipe that could make it (a saddle can be cut into leather; that says nothing of a cow's).
  A machine books its recipe's inputs with what it made (`Workshops.made` with the recipe, `Economy.inputs`: heat is
  counted as fuel by the loaf's), a structure what it used for everything it makes (`Economy.used`, shared out as its
  hours are: a pen's feed, a furnace's charge, a clamp's or kiln's logs, an oven's coal). Fuel or logs of a kind no longer known are
  `Economy.FUEL` and `LOG`. Flour, dough, bread, barrels and the tar goods keep their own `Process`, which comes first.
  Makers are still credited with their own work alone (`LabourValue.added`). Never made here: a recipe or base value, as before.
- **Containers never count** (the owner's rule, 2026-12-26: "same way u dont price food off the quality of the
  butchering knife"): not milk's bucket, a meal's bowl or a liquid's barrel. They come back.
- A pen's days with nothing given (`FarmLog.keeps`) wait in `ColonyEcon.waiting`, saved, and go on what it gives next.
- A forecast has no workshops in it, so what they make is exported at its whole value (`ForecastExport`).
- Joint products share their structure's hours by mass (the owner's rule, 2026-12-10): a coke oven's
  collier's hours over its coke and what its offtakes piped off (tar, liquor, coal gas, counted as it
  goes and logged when the oven's drawn: `BeehiveOvenBlockEntity.takePiped`); a still's stillmen's
  over the cuts caught and the pitch drawn (`Economy.madeAt`, by the claim's owner). Liquids are goods
  in the labour books as "fluid:" and their id, by the kg (`Economy.fluid`); one no one's work is
  behind costs nothing (base 0). A cut or pitch is a process of its own kg of tar and no standard
  hours, so a still running itself adds nothing but the tar: automation makes things cheap, on
  purpose.
- Barrels (`settlement/Barrels`): 150 L; an empty barrel (`concord:barrel`, two from the Workbench,
  no one's hours) and one item a liquid that goes in barrels (`concord:creosote_barrel`, generated
  from `Barrels.LIQUIDS` at registration, so a data-pack liquid gets none). A full barrel's value is
  its liquid by the kg. Filled and emptied at a barrel stand (liquids.md),
  which counts as running itself.
- Daily payday: going wage = max(fed, 0.3 × value made); pay = (food × fed + basket) ÷ going.
- **Finances** (`sim/Finances`, the owner's call, 2026-12-27: not pay alone): recent pay (`Economy.payFactor`), and savings, the
  days of food their purse would buy at the cheapest meal sold here (`Economy.savings`; 0 where no market sells food), 10 days
  counting as full. Savings make up missed pay (a dry treasury with full purses doesn't sour anyone till they're spent) and add up to
  0.15, to 1.25 at most. Nothing put by: exactly their pay. It's loyalty's factor, and past 0.9 how freely they spend
  (`Finances.ease`, a straight line to 1.25). The Wages page still shows pay alone; forecasts know no coin, so use pay.
- **Eating well** (`sim/Fare`): a food's quality is its nutrition and saturation (6 together is plain, 20 the best; raw meat is
  plain), and four kinds over the sittings remembered is as varied as counts. Remembered in `VillagerEcon.fare` and `dishes`, at home or
  at the Hall (its food's one pot). Up to 0.1 on loyalty's food factor, less for the underfed. It isn't in the food part of pay.
- **What food they buy** (`Basket.food`): by price for what it feeds, leaning by their ease toward quality and what they haven't had
  lately (`Fare.pull`). Never so dear that what's left won't fill them. Ease also adds up to a quarter to what they spend on the rest.
- Loyalty = 30·food + 25·housing + 25·finances + 10·work + 4·water + 6 (pending amenities). A score is
  only made from `Loyalty.Factors` (pure, `LoyaltyTest`), and the game gathers a villager's factors
  in one place, `Productivity.loyalty` (the pass, births, the status line, the debug screen and the
  admin snapshot all ask it; the client scores the snapshot's own factors the same way). Forecasts
  and old traces count amenities as met (`Factors.amenitiesMet`). A new amenity: a field and weight
  in `Factors`, a line in `Productivity.loyalty`.
- Drinking water (`sim/Thirst`, `settlement/Water`), loyalty's first amenity: at every sitting each
  villager due wants 20 L a day's worth since they last drank (a day's at most), drawn from fresh
  water (salt 0.5% at most) in the tanks standing in the Town Hall's working space or against it
  (`LiquidStores.drawFresh`; found by a room scan, trusted 10 s). Short water is shared evenly; how well
  each was watered is remembered a sitting at a time on their record (`water`, `drank`), as meals
  are, and its average is the water factor. No water at all costs 4 points: a nudge, never a
  band on its own. It rides on `Economy.sitting`, outside `Sittings` and its traces; forecasts and
  goldens count water as met (`Loyalty.Factors.amenitiesMet`). Shown in People (a factor row) and
  Summary (litres and days at the Hall).
- The settlement loop is `TickSchedule.settlements` (it was in `Meals`): every tick for each loaded
  settlement, its pass when due (`TickSchedule.passOf`, every 100 ticks at an offset from its id, so
  settlements don't all pass on one tick: births, sleep,
  bodies, homes and the Hall's bed reach, stranded, jobs and work, walking, productivity), else its
  homes again if a bed changed, then `Economy.tick`. The economy's prune is its own step (`TickSchedule.PRUNE`, every 2400 at 60).
- Day closes are staggered by id (colonies in the first 100 ticks, settlements the next 200).
- Economy reads stock through a 10 s cache (`Economy.stock`): never scan stockpiles on a hot path.
- The admin snapshot is built for the page that's open (`sim/AdminPages`). Every settlement comes
  in brief (all the sidebar, Overview, Summary, Jobs, Policies and Timetables read); only
  the open page's own settlement gets its costly section: People each villager's work (farm,
  workshop or mine, walks, what they're doing), Economy the wages, Buildings and Logistics the
  structures. Structure names ride in the colony part, as every page names workplaces. The client
  says the page in its once-a-second `RequestAdminPayload` and on moving; the server remembers it
  per player for the snapshots it sends after a button press. Moving to a page the data doesn't
  cover waits for the answer, so a page never draws without its data. A new page or a page reading
  another section: add it to `AdminPages` (and `ColonyTests` checks the brief agrees on every page).
- Market history is fetched on demand (`MarketRequestPayload`), never pushed in the snapshot.
  Every sitting adds its servings to its clock hour (`SettlementEcon.meals`, a saved two-week
  ring); the Economy page's Prices tab's Meals toggle draws them as `Chart.Marker`s.

## Births (`BirthModule`, `Births`)

At each day close after payday, cover = servings ÷ servings eaten a day. A streak counts closes
with cover ≥ 3 d; from 2, floor(n/2) of the villagers not expecting project cover forward and, if
that's ≥ 3 d, roll 25% × a loyalty band factor. A hit is due in 3 days. Newborns rest 5 d before
they can check, parents 3 d. Traces `BirthCheck` and `Born` carry every draw. Config `[births]`.

## Walking (`TravelModule`, `Walking`; not the teleport `Travel`)

Path lengths home ↔ Hall ↔ work and farm → nearest stockpile, kept a day; a day's walks × a
multiplier drawn round the learnt real/planned ratio. Inside work hours it cuts the shift
(`Walking.workShare`); outside it counts as work for hunger. Traces `TravelDay`. Clicking a walking
figure draws the paths in the world for 30 s (`WalkRequestPayload`, `WorldOverlay.drawTrace`).
The Hall's stand spot is cached as a `BlockPos`: it was once kept as a packed position in a double,
which holds it exactly only while x is within about ±32,768 (past that the low bits, the height,
are lost and the cached spot is wrong). Work walks without a body are `Walking.walk`, to a place's
own stand spots (villagers.md).

## The pure modules and the goldens

- The economy's logic lives in pure `sim/econ` modules over state interfaces the game implements
  once in `Economy`: `HungerModule`, `Sittings`, `MarketModule`, `LabourModule`, `LabourValue`,
  `PayModule`, `BirthModule`, `TravelModule`. Modules emit their own traces.
- `/concord trace` records every step's inputs and outputs (`sim/econ/Trace`); `Replay` (test side)
  drives the modules and compares each emitted line to the recorded one byte for byte. Golden
  traces are in `src/test/resources/traces`.
- **Goldens only guard the paths play went through.** Before moving logic, mutation-check it (break
  a line, see if a test fails) and give each uncaught edge a unit test. Golden traces must be
  recorded on the build before the move, never after. The JUnit stub's double `assertEquals` must
  fail on NaN against a number, or NaN mutants slip through.
- The goldens predate the meal hour, `TravelDay` and births: they replay through compatibility
  shims (`Settings.mealHours` false, Replay's `withoutMeals`). Record fresh goldens on the current
  build before the next stage moves logic.
- Rows the game makes in hash order are emitted sorted by item.

## Forecasts and balance sweeps (`sim/forecast`)

- `Scenario` JSON; `Run` steps one run tick by tick in the game's order through the same modules;
  `Forecast` for seeded runs, CSV and the summary; `Main` for `gradlew forecast`. Game side
  `ForecastExport` and `Forecasts` (`/concord forecast export|run`). A forecast's own trace must
  replay cleanly (`ForecastReplayTest`).
- Not modelled: job reallocation, bodiless harvest budgets, growth-speed changes, births, walking,
  the meal hour, ageing, weeks (it knows one day), soil water.
- Sweeps: `Blueprint` (made-up colonies on an export's tables), `Sweep` (axes set blueprint paths
  by `Expr` through `Paths`; metrics, stats across seeds, targets), `Report` (one offline HTML
  page), `SweepMain` for `gradlew sweep`. Files in `balance/`; reports are gitignored. Review a
  report by rendering it headless before showing it.
- Next: a fidelity check against a real trace.

## The processing chains page

`docs/chains.json` lists the steps (structure, work, hours a batch, inputs, outputs, `status`
built or planned) and raw goods' sources; `gradlew chains` (`sim/chains`) writes
`docs/chains.html`. Rough chains for every mineral are in as planned steps; their structures,
amounts and hours are placeholders. Nutrition and base hours come from
`balance/vanilla.tables.json`. `ChainsTest` fails when the committed page is out of date:
regenerate after changing the JSON or the generator.

## Coin (an experiment, not in the game)

`sim/coin/Coinage`: one settlement with a copper coin, a day at a time (`CoinageTest`; `CoinageRun.main` prints every
case). Meals in kind, the rest of the wage from the treasury in coin, spent on goods at `Market.scarcity`'s prices,
back to the treasury; the mint keeps two days' wages. What it showed:

- Left alone, prices settle at the labour in things, whichever rule.
- The market's own scarcity isn't enough for a coin: with too few coins nothing gets cheaper (people go without), and
  with too many prices stop at `scarcityMax` with the shelves empty. The coin's worth has to move with trade
  (`Worth.TRADE`: its steps are guesses, to be tuned).
- The market's demand counts what's taken, not what's wanted, so an empty shelf looks less scarce than it is.
- Wages reckoned by the coin's cost recover from a month's overspending; wages that follow prices spiral.

## Currency (agreed 2026-12-22): the mint, the market and coin wages built, the rest the plan

Built (`settlement/Mint`): the **Coinage** tech (after Smelting) unlocks the coining bench (workshops.md), which strikes a
copper billet into 20 copper coins. A coin carries (`item/Coin`, a data component) its settlement, and its name and face and
the settlement's and colony's names (its tooltip) as they were when it was struck. The design is the settlement's (`SettlementEcon.coinName`, `coinFace`), made in
`client/CoinDesignScreen` from the Currency tab: a level a pixel (raised, flat, cut: `sim/coin/CoinFace`), drawn by
`client/CoinModel` from the metal's own textures. A new design is for coins struck from then on, and doesn't stack with the
old; never designed, it's a plain Copper Coin. On no claim a bench strikes coins that are nobody's. The treasury is a
settlement's own coins in its stockpiles (`Economy.treasury`, counted with the stock). The Currency tab shows once Coinage
is researched: the hours in a coin, treasury, struck today. A wage basket can't hold any coin.

Built too, the market (people paid in coin buy their food there; the Town Hall is the backup):

- **The market** (`settlement/Markets`, unlocked with Coinage): a controller in a room; every container in its working
  space or lining it is a shelf (`WorkshopStores.counts`), and a **counter** faces its customers. Settings and trade are
  `ConcordData.Shop` (the list, how many to **keep** out of each, what's come off the list and is still on the shelves,
  today's trade, 30 days of takings). What can be listed (`sells`): food, anything a profession wants, household things.
- **The shopkeeper** (`ShopkeeperWork`): stocks, clears what's off the list, fetches what's short (once a shelf's down to
  three quarters), serves. Food is left in the stockpiles while the Hall serves meals and has under two days of them. With nobody on shift
  the market's shut. Their job's own hours start four after the rest's by default (`Shifts.jobWeek`,
  villagers.md), or nobody who works could ever shop.
- **Prices** (`sim/coin/Prices`): labour × that market's own scarcity (two days on the shelf is comfortable; what people went
  without counts as wanted; 1 until it's traded) ÷ what a coin counts for, in whole coins, or a bundle for one. A coin starts
  at the work in it; `Markets.closeDay` moves it only on days with trade (`Prices.worth`, the experiment's rule).
- **Meals** (part 2, `Economy.home`): at a sitting whoever has food enough of their own (`VillagerEcon.larder`, what they've
  bought) eats that (`sim/econ/Larder`); the rest are fed by the Town Hall for nothing, or with the Hall's meals off
  (`SettlementEcon.hallShut`) or its food gone, make do with what they've got. They still walk to the Hall (their water's
  there). The Granary runs the Hall's meals and nothing else: the switch (Free meals), and portions. Only what the Hall *gave* counts as
  pay (`VillagerEcon.given`). `Economy.servingsHeld` is all the food there is (stockpiles, shelves, larders): births, the
  Summary and the Granary's days go by it; `servingsInStore` is the Hall's alone. Forecasts know none of this.
- **What's wanted**: food when there's under 1.5 days of it at home, up to 3, from the whole purse; then, with a part of the
  rest, what their profession wants, and household things (`Household`, `concord:market_goods`: clothes),
  one of a kind until it wears out. Never what stands in a room (beds, lights): the owner's call, the chief places those. Goods no longer sold to anyone come off the list.
- **A fixed number of coins**: a workshop's keep on coins counts every one about (`Purses.about`: purses, hands and the
  till as well as stock), so a mint stops at that many in circulation. By stock alone each payday had it strike more.
- **A shopkeeper buys at their own counter** (`Shopping.own`): the market's shut whenever they're off.
- **Baselines** (`gametest/BaselineTests`, `-Pbaseline`, dev.md): what a healthy settlement's economy does over weeks, and
  one too small that's put right. Run them after changing wages, prices, meals or yields. Known from them and not settled:
  people save what food doesn't cost, so in about a month all the coin's in purses and wages fall short.
- **Plots a person** (34-day runs of 8 people, carrots all year): on 28 to 32 plots it's close (28 held in one run and ran
  short in another), 36 and up always built a store. So about 4.5 a person, more with seasons or poorer crops.
- **A shopkeeper's pay**: they make nothing that's counted, so their going wage takes the average value the others with work
  make (`Professions.serves`, `PayModule.made`). Before, they were paid what their food takes to grow, under what it's sold at.
- **The lowest wage** (`Wages.lowest`, a line on the Wages page): the fewest coins the last payday gave anyone with work
  (`VillagerEcon.paid`) against a day's food at its cheapest on the shelves (`Markets.mealCoins`).
- **Purses** (`Purses`): the coins themselves, in `VillagerEcon`. Payday pays a settlement's *own* coins, shared by what
  each is owed when there aren't enough (`PayModule.share`; goods are still longest-serving first);
  as pay a coin counts for its cost, less by what's lately been gone without (`Economy.coinValue`). Spent, or their owner
  dead, they go back to the stockpiles by way of the till, which holds them while there's no room.
- **Shopping** (`Shopping`, an errand: villagers.md): once a day, if there's time there and back before
  the next shift or bed, each setting off at their own time; at the market where it all costs least with the walk in coin
  (`sim/coin/Basket`). What's bought that isn't food or a household thing is used up. It's demand when sold, not when shelved (`Economy.sold`, `moved`);
  what's on the shelves counts in `Economy.held`.
- **Wages page**: only the professions with workers (the rest keep their settings). "Paid in" (basket or coin) shows once a
  market can sell something (`WagesView.coin`); the basket's kept for going back. A coin wage is a number, or **Auto**
  (`Wages.AUTO`, what it starts on): each payday, per worker, what the meals they were given leave of the going wage, and enough
  that their purse holds a day's wage (fed free with none, nobody would ever start buying), eight hours' worth at most, since scarce food puts the going wage past 20 h in a famine. Auto reckons a coin at the work in it, not at
  `coinValue`: paying more when the market's bare would only empty it faster. Game tests: `MarketTests`.

The plan from here:

In order: wage baskets as now → a mint → a market, which the mint unlocks → trade between settlements. Coin is
optional: a village with neither keeps its baskets.

- **A coin** is worth the labour in it (its metal and the striking) at rest; trade moves it from there: down when
  people can't get what they've coin for, up when wages go short. Its metal is the floor (melted below that). Copper
  first, struck by hand; bronze, cast in moulds, many at once; silver and gold for trade. No fixed rate between metals.
  Coins wear away slowly, so the mint has steady work. Each settlement's coin is its own.
- **The mint** strikes and keeps the count (struck, melted, worn). **The Town Hall** says which coins are taken: its
  own always; a neighbour's at the market's rate, for its metal, or not; an old one till a date. An old coin is called
  in by swapping it at the Hall, fairly, and paid out no more; what comes back is melted.
- **Nobody sets prices.** The market works them out as now (labour × scarcity), written in coin. The chief moves them
  by what's made, stocked and struck.
- **Wages** go to coin a profession at a time, only once a market's open. Reckoned by what a coin costs, not by prices
  (the experiment: the other way spirals). They rise by what meals were worth, once villagers buy their own food.
- **Between a settlement's own structures no coin changes hands**: goods are hauled and their hours counted, as now.
  Debt is for other owners (another settlement), later.
- **The market**: a controller in a room; containers as its shelves (what's in them is for sale, nothing else in the
  settlement is); a counter to buy at; a shopkeeper who hauls in and serves, and with none on shift it's shut. Stocked
  by the Distribution rules. Its screen: what's for sale, the price, what sold today.
- **More than one market**: labour is the colony's average at both, scarcity each one's own shelves'. A villager goes
  where the whole of what they want costs least, the walk counted in coin at what their time earns; only if the trip
  fits before their next shift or bed; each decides when they set off, so they don't all swap at once (to be tried in
  the experiment first). They know every market's prices.
- **The admin menu's Economy page** gets a Currency tab, first, once a mint runs: each coin's cost and what it buys,
  the treasury (and days of wages), what's in purses, struck today, worn away, a chart of the price level. Wages: paid
  in basket or coin, by profession. Prices in coin: the coin itself isn't among the goods there (`Mint.coin`; the
  owner's call), it's what they're pinned against once it circulates.
