# Rooms, controllers and claims

`room/` (pure checks), `settlement/Rooms`, `Accessories`, `Library`, `Marking`,
`SettlementIntegrity`. The owner's calls.

## Rooms

- A room is the structural area and only has to pass the enclosure check. Controllers don't own
  one: several may share a room, each with its own marked working space, which can't overlap
  another's and can't hold an accessory of another kind. A controller is a logical grouping of its
  accessories, with its own imports and exports.
- The largest enclosed room round a controller wins (`RoomCheck.around`). Stairs, slabs, walls,
  fences, gates and bars are building, not furniture.
- Houses are beds. Farms and Mines are land, not rooms. The Town Hall is the settlement's anchor
  and its room is its own: nothing else may share it (`concord.structure.in_hall`,
  `Accessories.isHallRoom`), and its only accessory is the Workbench.
- Accessories (`Accessories.homeOf`, `kindOf`, `belongs`): the Workbench to the hall, a machine to
  a Workshop, the Granary to a Stockpile, Study Desks to a Library. Placing one in another kind's
  working space is refused (`Accessories.refusal`), and so is marking over one. A firebox may also
  stand in a House, to warm it (villagers.md, `Hearths`).
- Controllers sharing a room trade goods in place (`Rooms.inPlace`): a worker's stop at another
  controller in their structure's room is done without walking. Stations are still walked to.
- Power only crosses a room's wall through a `WallBearingBlock`; any other kinetic part in a wall
  is a gap. Pipes and flues cross by their ports.

## The Library

`block/LibraryBlock`, `settlement/Library`: a room controller whose working space holds its Study
Desks. Bookshelves in or lining that space make its scholars quicker, 0.05 each up to 0.5
(`Library.factor`). Right-clicking it says its desks, shelves and bonus; no screen yet. Research
samples still come through the Town Hall's links.

## Claims

Structures stay on their claim: a room whose cells or walls reach a chunk not on its controller's
claim is OUTSIDE_CLAIM (`RoomCheck.claim`; `RoomCheck.anywhere` skips it, for heat rooms). A farm's
range is clipped to its claim and saved farm boxes are cut to it (`Marking.onClaim`).

## Controller looks

Controllers share one signature: a dark oak frame, iron corner brackets and a brass plaque with
the structure's emblem (textures.md).
