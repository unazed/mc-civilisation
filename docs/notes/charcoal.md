# Charcoal

The charcoal clamp and the collier: `sim/Charring` (the pure rules and the burn's state),
`settlement/Clamps` (the world side), `settlement/CollierWork`, `block/ClampStakeBlock`,
`block/CharredStackBlock`, `client/ClampScreen`. The owner's design, 2026-12-06: built in the
world (a mound), not a machine block.

## The clamp

- The **clamp stake** is the controller. Logs stacked round it make the charge: every log joined to
  the stake face to face, up to `Charring.RADIUS` (4) out sideways and up, one below, at most 256.
- Every log face must touch something solid and full (earth, the ground, another log). A face open
  to air, a fluid or anything not a full block is a leak, and a clamp with a leak can't be lit. The
  flue straight up from the stake is the vent and may stay open: that's where it's lit and smokes.
- It's lit with flint and steel or a torch on the stake, or by its collier. Lighting saves the
  charge's cells as the clamp's marks (with the stake), and the log kinds it's built of, most first
  (`Charring.Clamp.kinds`): those are its imports.
- The marking tool doesn't bind to it (`concord.mark.clamp`).

## The burn

- `ConcordData.Kept.clamp` (save list "clamps") holds the burn: when it was lit (`UNLIT` is
  `Long.MIN_VALUE`, as test worlds start at time 0 and a burn moved on can start before it), the
  ticks watched, the logs, and when it went out.
- It goes on by game time, loaded or not. `Clamps.tick` (a part of the settlement's pass) moves it
  on for loaded clamps: opened while burning, it goes out and keeps what it had burnt (relit, it
  carries on); done, its logs turn to charred stacks.
- Two game days, a day more for every 128 logs, at most three; then a quarter of a day cooling.
- Yield: a charcoal for 2 logs for the share of the burn watched, 1 for 3 for the rest (softened:
  never nothing), rounded, at least one. `Charring.yields` spreads it over the charge, so some
  stacks give nothing (the `yields` property; the loot table follows it, for a player opening it).
- A tick watched covers `COVERS` (2) of the burn (softened: a day-shift collier sees to a clamp that
  keeps through the night, as the real ones did sleeping beside it in turns), never more than has passed.

## The collier

One per clamp, its own job (`Professions.COLLIER`, work "charring", hours 6 to 18). In order:
haul what's in hand; while it burns, watch (600 ticks, then a breather); cooling, wait; charred
stacks in it, open them a stack at a time (`OPEN_TICKS` ÷ skill), hauling when full; cells of the
charge empty, stack logs from the stockpiles (`STACK_TICKS` ÷ skill; "no logs" if there are none);
sealed and stacked, light it. The earth stays: opening leaves a hollow under it that's stacked
again. They work from any standable spot within 6 blocks of the stake, nearest first.

## The screen

The top line is the state (burning with a bar and its day, cooling, open to the air at n places with
the gaps outlined on hover, ready, to open, restacking n / m, gone out); then Charge, and while lit
Tended and Expect; Colliers; Sharing with Logistics.

## Discussed, not built

- Smoke through the Visuals addon: thick white turning thin blue as it nears done.
