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
- Nothing is stored inside a worked structure: what it holds is what its workers have in their
  hands, and what its machines hold. Value and scarcity stay settlement-wide.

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

## Stock

A settlement's stockpiles are found one way: `Stockpile.places` (the working ones' controllers, in
position order: placed on its claim, asked of the structure kind through `Structures.of`, and
`Stockpile.problem` empty), `Stockpile.of` (the same opened) and `Stockpile.working` (is this one of
them). Links, defaults, nearest-by-path, the Hall's pantry and the counts all start there; a
lookup that scans the room itself (a Granary's stockpile, by reach) takes `Structures.of` alone.
Before, about ten places each walked every controller: some in hash order, some without the room
check (a stockpile in the Hall's room counted as the nearest), one not asking the settlement.

`Economy.stock` is the stockpiles alone (meals, wages, the granary). `Economy.carried` is what
villagers hold. `Economy.held` is both, plus what machines hold: the market's samples use that.

## Screens

- The Logistics page (admin, per settlement): the kit's `Graph`, laid out by `Layout` and `Routes`
  from `Logistics.view` and `Logistics.nodes` (in the snapshot as `Structures`, cached 5 s). Pull a
  line from one node onto another to link: a worked structure onto a stockpile carries (a panel asks
  which goods), a stockpile onto a structure draws (a panel asks which imports). × in the side
  panel unlinks (`LinkPayload`, `Logistics.act`). A selected node's panel lists its Imports (amber
  where nothing linked has any) and Exports (sent today). Tooltips: a carried link's rules and
  today's count, a drawn link's imports held there. Dashed means a drawn link.
- A room with two or more controllers is drawn as a dashed box round them (rooms.md); a link inside
  one is labelled "in room".
- A worked structure's screen has a Distribution section, the shared `client/DistributionList`
  (an amount is typed over with `TitleEdit.open`).
- Clicking a link's length draws the walk in the world for 30 s.

## Open

Samples still come through the Town Hall's links; a settlement walk graph for when hauling grows.
