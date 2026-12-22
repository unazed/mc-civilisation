# The claim map

`client/ClaimMapScreen`: the terrain as the client has seen it, claims tinted in their
settlement's colour, Town Halls, the player. A plain `Screen` that uses the kit's `Tabs`.

## Side column

- **Map**: Claims and Structures toggles, the settlements, a picked structure's details.
- **Survey** (ops and creative only for now): a list of views, one on at a time
  (`ClientState.surveyView`; clicking the one that's on turns it off), and under it that view's own
  panel. A view left on is asked for again when the map opens.

## Growing

`settlement/Claims` (a part of the settlement's pass) and `sim/ClaimGrowth` (which chunk, pure).

- A claim grows a chunk at a time while its owner's online, up to its starting chunks and one for every 2 people
  (`claimPeoplePerChunk`). At its most it stands still; it never shrinks. Operators' `/concord claim` goes past that.
- A chunk by the starting claim takes half a day, each further from the Town Hall 1.5 times longer, up to 5 out (or a far one would never come).
- Which: the pull of chunks the chief wants (up to 24 chunks off), then of ore, less for distance, more for claimed chunks
  within two: so an arm thickens as it goes. And at least 3 of the 8 about a chunk must be claimed (the owner's rule:
  never a line to what it's after), fewer only when it's hemmed in.
- Ore counts only where the colony's surveyed (a pick or a mine): growing toward the rest would give it away.
- On the map: right-click a free chunk to want it (gold outline), the next one dashed, "13 of 15 chunks" in the side column.
- Hovering a wanted chunk (or clicking it, to keep it up) shows the chunks taken on the way, in order: `ClaimGrowth.path`,
  the same choice run ahead as things are now, run until the whole group of
  wanted chunks touching it (corners too) is claimed. Fainter past what its people allow.

## Moving the map

Drag it; `Centre` goes back to the player. Every map request carries its centre (`ClientState.mapCentre`), survey views too,
as each is drawn only over a map of the same centre and radius. Ground the client hasn't loaded is dark.

## Survey views (`client/Survey`)

A view is one class, listed in `Survey.ALL`: its request, its layer over the map (`SurveyShade`,
a stretched texture), its panel's buttons, drawing and clicks, and its lines for the chunk under
the mouse. The screen knows nothing of any one of them. Appeal and Pollution will be views when
they exist.

- `DepositSurvey`: one family at a time, more solid the richer.
- `WindSurvey`: white calmest to black windiest, streaks downwind.
- `WaterSurvey`: two measures that can each be ticked, depth (pale to dark) and refill (amber to
  blue); both ticked shows both at once with a square key. A later view with several measures
  should do the same. Ranges are relative to what's on screen.
- `HumiditySurvey`: amber arid to blue humid.

Far out, water and humidity are sampled every 2, 4 or 8 chunks, always the chunks at whole
multiples of the step. Water is worked out on a thread of its own (`Wells.survey`): each sample
asks the generator for its ground, about a millisecond in real terrain.
