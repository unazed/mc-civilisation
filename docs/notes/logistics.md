# Logistics

`settlement/Logistics`, pure `sim/logistics` (`Distribution`, `Rules`, `Layout`, `Routes`). Tech:
Logistics (after Agriculture; placeholder cost) unlocks editing. Mock-ups of the page, the
Distribution list and the popup were approved in chat.

## The design

- Every structure imports and exports goods. Worked structures (farms, mines, workshops) carry;
  passive ones (Stockpiles, the Town Hall as the place meals are eaten) never do.
- A link is permission, not a pipe: the worked end's workers walk it, and a passive consumer draws
  from its linked store in place.
- A link isn't its own object. Each exporter keeps, per good, a list of destinations in priority
  order, each with an amount: `MAX` (what the destination asks for), `REST`, a number a day (typed),
  or a share of the batch. "Itself" is a destination, so a structure covers its own imports first.
- An import is a good plus how much the structure wants on hand, worked out by the structure, so
  the logistics layer knows nothing structure-specific.
- A worked structure holds what its workers have in their hands, what its machines hold, and what's
  in its own stores, where it has them (below). Value and scarcity stay settlement-wide.

## Links

- `ConcordData.links`: per structure, the stockpiles it takes from and delivers to, in order.
  `Logistics.sources` and `Logistics.deliveries` answer for them; every taker asks there. The Town
  Hall's list covers meals, wages, the Workbench and samples.
- Default links (a structure with no list of its own): it draws each good from the nearest
  stockpile that has it, by the walk (`Logistics.byDistance`, cached 5 s), and exports to the
  nearest stockpile, and only there (the haul, the Distribution section and the fit check all go by
  `deliveryOrder`, which agrees with the page: the page is the plan; what doesn't fit is thrown away,
  as for a list). Only someone hauling with no workplace tries every stockpile, nearest first.
  Defaults never join two structures. The first edit turns what a structure was
  doing into its list.
- Imports (`Logistics.imports`): a workshop's from its flow (fuel as one, `FUEL`), a farm's seeds
  in its mix, a lodge's saplings in its mix, the Town Hall's `FOOD`. What isn't an import (wages, samples, building materials)
  comes from any link. A draw link can be for some imports only (`ConcordData.draws`).
- Structure to structure: only by hand, after the research, wherever one's goods meet the other's
  imports and the other can hold goods (`Logistics.offer`, `holds`: a workshop's machines; farms,
  mines and the Hall hold nothing). Its default rule is `MAX` (its machines' room) after itself and
  before the stockpiles' `REST`. Hauls stop by one of its machines and fill the emptiest first
  (`Workshops.dropAt`, `putIn`).

## Rules and hauling

- A good's rules are the structure's own list (`ConcordData.rules`, edited through `RulePayload` →
  `Logistics.edit` → `Rules`) or the default: itself `MAX` for a seed, then every stockpile it
  delivers to `REST`, in order. A rule only sends to itself or a linked destination; unlinking
  strips it everywhere.
- A good's list is the whole truth: what no rule takes is thrown away once every stockpile was
  looked at, so a list with no rest or max shows "no rest".
- Amounts a day are counted when goods really go in (`ConcordData.sent`, saved, a new count each
  day). A plan works on a copy (`Tally.copy`).
- `Logistics.round` plans a haul through `Distribution.plan`. The worker walks each stop, plans
  again past stockpiles that turned out full, and throws away what none has room for (kept while a
  stockpile can't be walked to). Without a body the same plan runs.
- With Logistics researched a farm resows out of the harvest itself (`Logistics.selfSupplies`,
  `keeps`, `own`), which draws nothing and so makes no demand.
- A worked structure's goods (`Logistics.goods`): a farm's are what its mix's and plots' crops
  drop; a mine's only the minerals its colony's survey knows; a workshop's its flow's exports.

## What a kind takes and gives (`settlement/Freight`)

Hauling asks a structure the same few questions: what it imports, which import an item counts as,
what goods it gives, how much it's short of, whether goods go into it (a workshop's machines), and
what it plants and keeps for itself (a farm's seed, a lodge's sapling). Each kind answers them in
one `Freight` of its own, in its system's class (`Farms.FREIGHT`, `Kilns.FREIGHT`, ...; the Town
Hall's is `Freight.HALL`), listed in `settlement/KindRules` (below). `Logistics` asks
`Freight.at(level, pos)` and names no kind; a kind with none takes and gives nothing. `Logistics.worked` is every
kind with a profession, in `StructureKinds.ALL`'s order.

## A kind's rules are one line (`settlement/KindRules`)

`KindRules` is the one list of what the settlement's code asks of a kind, a line a kind: its
`Freight` (above), its `Crew` (how many workers it could use; `Jobs.wants` loops the kinds), its
`Standing` (its Buildings row: a status and whether it's sound; `Buildings` has each kind's) and
its `Marks` (a part of its room; ground chosen by hand, a farm's and a lodge's; or nothing to
mark, with the message `concord.mark.<kind id>`). A new kind adds its line, and the class won't
load if a kind in `StructureKinds.ALL` has none. Still asking the kind by name: `Marking`'s saving
of a farm's and a lodge's boxes (they differ), and what a villager does there (its goals).

## A structure's own stores (`settlement/Stores`)

The owner's design (2026-12-13), the first part of it built. A structure is a buffer: an in store,
its work, an out store; below a low mark it fetches, above a high mark it carts, else it works. The
rule is `WorkPlan`'s, once, for every job: no job's picker knows of it.

- A kind that can have stores says so (`KindRules.stores`: a farm, a lodge, a workshop). A monolith (kiln, clamp,
  oven, still) has none: its charge is inside it. Still to come: a mine's, and seed kept on site.
- **A workshop's** are both parts in one container, and need no marking (the owner's ask, 2026-12-22):
  every storage block in its working space or lining it (`WorkshopStores.of`: nine slots or more that
  take any item; not a hopper, dispenser, crafter or furnace, a machine, or a stockpile's container; a
  double chest once, at its lower-numbered half), bar those the marking tool left out (`LEFT_OUT`).
  The tool also makes a store of a container too small to count by itself.
  Unlinked, one takes anything: what the workshop imports stays in it for any machine, the rest is
  goods, carted as below. The flow page can link it (`sim/process/Box`, `BoxTest`; lines in
  `ConcordData.boxLines`, apart from the flow's own, whose rates don't know of containers): a side with
  a line does only what's linked. In: a group's product, or an import kept there. Out: an item to a
  group, which then stays till that group takes it, made here or not. A thing goes to a store linked
  for it first, and is fetched from one linked to the machine first, before any stockpile. A machine's
  direct line still runs beside them: a store gets what the takers inside have no room for.
  **Exports are lines too** (the owner's rule, 2026-12-22; `sim/process/Exports`, `ConcordData.exportLines`:
  only what differs from the default): whatever no machine inside takes is exported by its maker, unless it's
  linked to a container (`WorkshopStores.exports`, `byItself`): there it stays till the container's set to export it
  (`stays`, the owner's call: a full one stops the maker, and the page warns). What a machine does take isn't, over or
  not, unless it's set to be as well: then what the machine has no room for goes. Out of a container by itself it's what
  nobody linked there and no machine has a use for (`wanted`), and one set to be exported goes though one has. Not exported, it builds
  up in the machine till that stops, or in the container, and the page warns ("hanging"; "full" when a linked
  container has no room, which stops the maker too). A line drawn from the maker as well as its container is the
  overflow. What's left from an older recipe always goes.
  What's linked in and taken by a machine here stays for it, though nothing's linked out: an open store is any
  machine's, whatever the chief's own lines are.
  Lines go by item, so two groups making the same thing share the stores linked for it.
  Topped up three ways (`WorkshopWork`): what's linked in, before anything on the board, under a quarter
  of a load (`stockUp(t, true)`); a fetch from a stockpile brings more if there's room in their hands
  (`spare`); a worker with nothing on the board brings what's under half a load. To a load of each
  material, and never over half of what the stockpiles have. What's in it counts for the workshop's
  flow, its Keep and its screen's "in stock" (`Workshops.onHand`), nobody else's. A load is carted only
  if the stockpiles have room for all of it (`Logistics.takesAll`): anything may be in a chest, so
  nothing from one is thrown away.
- **Marking**: the bound marking tool on a container (anything holding items: `Stores.container`) in
  the structure's range and on its claim makes it the out store, or stops it being one, at once
  (`Marking.store`; for a workshop it leaves one out or takes it back; not part of the draft; mid-box the click is a corner as ever). Kept in
  `ConcordData.Kept.stores` (by place, each with its part). Not the wrench: a tank will be a store.
- **Storing** (`Step.STORE`): wherever a job would haul (`WorkPlan.haul`), on shift at a workplace
  with an out store that has room, what's in hand goes there instead. Only what the structure sends
  on (`Logistics.sending`: what a haul planned now would carry off, so not seed it keeps; and where
  farms don't sow from their own harvest, not what it plants, which has to reach a stockpile to be
  sown from: so without the Logistics research a farmer still walks the seed in).
- **Carting** (`Step.CART`): on shift with empty hands and a store holding a load (`Carrier.limit`) or with no slot free,
  they take a load and haul it by the structure's rules before anything else. And on leaving work
  (off shift, hands empty, once) one load of whatever's there goes with them (`WorkPlan.leaving`
  is how a villager with no body and no load is still asked).
- What's in a store isn't the settlement's stock (`Economy.stock` is the stockpiles), and isn't in
  `Economy.held` either. A store that's gone (broken, no longer a container) is passed over; one
  that can't be walked to or takes nothing is left alone a while and the load hauled as before.
- Game tests: `FarmTests.aFarmWithAStoreCartsALoadAndStoresTheHarvest…` (body and none).

## Stock

A settlement's stockpiles are found one way: `Stockpile.places` (the working ones' controllers, in
position order: placed on its claim, asked of the structure kind through `Structures.of`, and
`Stockpile.problem` empty), `Stockpile.of` (the same opened) and `Stockpile.working` (is this one of
them). Links, defaults, nearest-by-path, the Hall's pantry and the counts all start there; a
lookup that scans the room itself (a Granary's stockpile, by reach) takes `Structures.of` alone.
Before, about ten places each walked every controller: some in hash order, some without the room
check (a stockpile in the Hall's room counted as the nearest), one not asking the settlement.

**Containers** (`Stockpile`; the owner's call, 2026-12-16): a container takes anything, mixed, in
all its slots; one *kept* for an item (`ConcordData.filters`, set only on the stockpile screen's
Containers tab: `Stockpile.keep`) takes only that from then on. Nothing sets a filter by itself, and
nothing's ever "mixed and left out": what a kept container held before stays stock and goes as it's
used. Storing fills kept containers first, then free ones (`insert`); taking empties free ones first
(`extract`); `spare` is the room for an item in both; `Haul.fits` tries a whole load against a
stand-in of every container (`Stockpile.Trial`), so two goods after the same free slots aren't both
counted in. Before, a container held one good, claimed by the first thing put in it and kept when
emptied, so a kitchen's fourth good found no container and was thrown away. Filters saved before
this set themselves, and are dropped once on load (`filtersChosen`). The forecast still models a
good to a container (`ForecastExport.store`: kept room, and free containers only while empty), so
its storage reads a little short.

`Economy.stock` is the stockpiles alone (meals, wages, the granary). `Economy.carried` is what
villagers hold. `Economy.held` is both, plus what machines hold: the market's samples use that.

## Screens

- The Logistics page (admin, per settlement): the kit's `Graph`, laid out by `Layout` and `Routes`
  from `Logistics.view` and `Logistics.nodes` (in the snapshot as `Structures`, cached 5 s). Pull a
  line from one node onto another to link: a worked structure onto a stockpile carries (a panel asks
  which goods), a stockpile onto a structure draws (a panel asks which imports). × in the side
  panel unlinks (`LinkPayload`, `Logistics.act`). A selected node's panel lists its Imports (amber
  where nothing linked has any) and Exports (sent today): those it gives as it's set now (`Freight.sending`: a
  furnace by its charge, a workshop by what's set to be exported) or has sent today, the rest folded.
  A selector over the map (`Graph.choices`: one at a time, the owner's ask): Distance or Sent today (how many, where any
  were), nothing to start with. Goods as icons on the lines were tried and dropped (the owner's call): a click on a line lists them.
  A line can be clicked (the nearest within 3 px, or its label): the side panel has each link between the two, with its
  length (the walk), its goods, their rules (only shown: Distribution sets them) and today's counts, and ×. Tooltips: a carried link's rules and
  today's count, a drawn link's imports held there. Dashed means a drawn link.
- A room with two or more controllers is drawn as a dashed box round them (rooms.md); a link inside
  one is labelled "in room".
- A workshop's Distribution lists only what it's set to export now (`Freight.sending`), not all it makes.
- A worked structure's screen has a Distribution section, the shared `client/DistributionList`
  (an amount is typed over with `TitleEdit.open`).
- Clicking a link's length draws the walk in the world for 30 s.

## Open

Samples still come through the Town Hall's links; a settlement walk graph for when hauling grows.
