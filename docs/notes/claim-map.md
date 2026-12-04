# The claim map

`client/ClaimMapScreen`: the terrain as the client has seen it, claims tinted in their
settlement's colour, Town Halls, the player. A plain `Screen` that uses the kit's `Tabs`.

## Side column

- **Map**: Claims and Structures toggles, the settlements, a picked structure's details.
- **Survey** (ops and creative only for now): a list of views, one on at a time
  (`ClientState.surveyView`; clicking the one that's on turns it off), and under it that view's own
  panel. A view left on is asked for again when the map opens.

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
