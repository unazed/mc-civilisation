# Livestock

`sim/Husbandry` (pure: the kinds kept, the pen's ground and its gaps), `settlement/Pens` (a pen in
the world), `block/PenBlock`, `client/PenScreen`, `network/PenViewPayload`. The owner's design,
2026-12-16: real animals (vanilla cows, sheep, pigs and chickens, any mix in one pen), lured in by
hand; the pen adopts what's inside.

## The pen

- A Pen (`concord:pen`, Husbandry tech, after Agriculture) is open-air, and **nothing is marked**:
  the pen is whatever its fence encloses (`KindRules.Marks.NONE`; its saved mark is its own block,
  so the settlement knows it).
- Its block faces whoever places it (the wrench turns it). From the ground in front of it the ground
  is followed as an animal walks (`Husbandry.scan`: a step up, a drop of three), stopping at a fence,
  wall or gate (a gate counts shut either way), anything else too tall to hop, a rise of two, water,
  a drop, or the pen's own block. So it can stand in the fence line or inside it.
- Ground that runs past `RANGE` (16 blocks each way) or `MOST` (600 blocks) isn't enclosed: the pen
  is **open**. Where the way out last squeezes between two things in the way no more than `GAP` (3)
  apart, a fence one of them, is a gap; it's shut in the mind and the ground followed again, so
  several holes are each found (eight at most). A way out that doesn't squeeze is open with no gap
  to show ("not fenced in").
- Looked at every five seconds at most (`sim/Timed`), or when a block within its range is placed or
  broken (`SettlementIntegrity` → `Pens.touched`).
- An animal is the pen's while it stands on its ground (`Pens.herd`): nothing is tagged or saved.
  An open pen holds none.
- Buildings: "N animals", "Its fence is open", "No ground in front of it".

## The screen

`WorkedScreen`: a problem line while it's open (Show gaps, beside Done, outlines them), and a Herd
tab: its ground, and a row a kind it holds (grown, young). Nobody works it yet, so no Workers or
Distribution tab.

## To come (agreed with the owner, in this order)

1. The herder: a job at the pen. Cows and sheep graze the pen's grass (eaten to dirt, it grows
   back; not in winter with Serene Seasons) and top up from fodder; pigs and chickens are fed.
   Underfed animals stop breeding and giving, and don't die. The screen gains Pasture, Fodder and Fed.
2. Milk (a bucket that comes back), wool and eggs: Gives.
3. Herd sizes: Keep (a stepper a kind, defaulting to what was lured in), breeding up to it, culling
   over it for meat and leather (the oldest first, never the last breeding pair).
- The worked or automatic switch moves from the tar still's own table into `WorkedScreen` when the
  pen wants it.

The pen's block is a placeholder (hay and planks).
