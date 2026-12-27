# Livestock

`sim/Husbandry` (pure: the kinds kept, the pen's ground and its gaps, what they eat, the trough),
`settlement/Livestock` (which animals are kept), `settlement/Pens` (a pen in the world), `settlement/HerderWork`, `block/PenBlock`, `client/PenScreen`,
`network/PenViewPayload`; `gametest/PenTests`, `HerderTests`. The owner's design,
2026-12-16: real animals, any mix in one pen, lured in by hand; the pen adopts what's inside.

## Which animals (the owner's rule, 2026-12-26)

- **Any animal whose own loot has something to eat in it, and any that's milked or shorn**, any mod's
  (`Livestock.of`, asked of each entity type once until the data packs load again). The loot is read from
  its table, whatever the odds. Tigers, lions and bears (Naturalist) drop no food, so they aren't kept.
- Not kept: what isn't an `Animal` (it can't be bred or be young: zombies, spiders, fish), monsters
  (hoglins), the undead (zombie horses) and what the game breeds with nothing (polar bears: nothing to feed them).
- Cows, sheep, pigs and chickens keep their own numbers (`Husbandry.KINDS`). Any other: **fodder** is what
  it's bred with, the four's fodder first, six at most, no golden carrots or apples; it **grazes** if it's bred with wheat or
  is in `concord:grazers`; **appetite** goes by its bulk from a cow's 4 (`Husbandry.appetite`, to the
  three quarters: a goat 4, a deer 8, an elephant 37). Its id, in saves too, is its entity's.
- **Milk** from what's in `concord:milked` (entity types: cows, mooshrooms, goats), as nothing in the game says it.
  **Shearing** of anything that can be shorn (`IShearable`) but a mooshroom, which shears turn into a cow.
  Both as often as a cow and a sheep. **Eggs** of any kind lying (`c:eggs`) are gathered, but only a hen's are held back when she's short.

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
- **Nothing can walk out of a sound pen** (the owner's rule, 2026-12-16): once the ground is found
  enclosed, the game's own pathfinder is asked (`Pens.wayOut`), as a chicken standing in front of the
  pen's block (the smallest kept; it swims, so water is no fence), for a walk to any of a ring of
  places three blocks past its ground. One found and the pen is "way_out": it holds nothing, and Show
  gaps outlines where the walk leaves its ground. The first thing it found was the pen's own block: a
  block one high in the fence line is a step up and out, so it collides a fence's height (1.5) and no walk is
  planned through it (`PenBlock.getCollisionShape`, `isPathfindable`).
- An animal is the pen's while it stands on its ground (`Pens.herd`): nothing is tagged or saved.
  A small one pressed to the fence has its middle in the fence's block, and goes by the side it's on (`Pens.under`).
  A pen that's open, or can be walked out of, holds none.
- **An animal never plans a walk through a fence gate**, open or shut (`mixin/AnimalGateMixin`, the
  owner's call 2026-12-16: a pen's animals walked out whenever its gate stood open). One on a lead or
  following food in a player's hand still does, so they can be brought in. Villagers open gates and
  shut them behind them (villagers.md).
- Buildings: "N animals", "Its fence is open", "An animal can walk out of it", "No ground in front of it".

## Feeding (agreed with the owner, 2026-12-16)

- A grown animal eats so many **feeds** a day (`Husbandry.Kind.appetite`): cow 4, sheep 2, pig 2,
  chicken 1; a young one half. A feed is a block of grass grazed or one item of its fodder, which is
  what it's bred with in vanilla: wheat (cows, sheep), carrots, potatoes or beetroot (pigs), seeds
  (chickens).
- Each settlement pass (`TickSchedule` "pens" → `Pens.feed`) the animals eat for the time since they
  last did (`Husbandry.eat`, 600 ticks at most, so a pen out of sight isn't starved): **cows and
  sheep graze first**, of the pen's grass blocks, then every kind takes the rest from the **trough**;
  pigs and chickens only the trough. Each feed grazed turns a random grass block of its ground to
  dirt (`ConcordData.Pen.grazed` carries the fraction); it grows back as grass does in vanilla, from
  the grass beside it. With Serene Seasons nothing is grazed in winter (`Pens.winter`).
- How well fed a kind is (`ConcordData.Pen.fed`, 0 to 1, new animals 1) follows what they're getting
  over a quarter-day (`FED_OVER`): well at 0.8 and over, short, hungry under 0.4. Under well they
  give nothing and aren't paired off (below); nothing dies of it. (A player can still breed them by hand.)
- The trough is in the pen's block (`ConcordData.Kept.pen`: fodder by item, saved in "pens"; it drops
  when the block's broken). Animals with the same fodder share one share of it (`Husbandry.Trough`:
  cows and sheep, the wheat); a share is kept at two days of what they eat, grazers too (it's what
  they fall back on), and is low under one. Fodder two shares have in common counts for the first only, up to its two days.

## The herder

- `Professions.HERDER` (work `Works.HERDING`; timetable block "pen", by day), one a pen while it has
  animals (`Crew.PEN`; an empty pen isn't a workplace).
- `HerderWork`'s duties: haul; **filling** when a share is low (blocked "no_fodder" if the stockpiles
  it draws from hold none), an armful of 8 at a time, 40 ticks each less for skill, till nothing more
  fits; else **tending** by the pen. As a collier's logs and a stillman's fuel, the fodder is drawn
  from the stockpiles at the pen (`Pens.fill`): nothing is carried by hand.
- Its imports (`Pens.FREIGHT`) are the fodder of the kinds it holds now, so a draw link's goods can
  only be chosen once animals are in.
- Without a herder grazers still graze; nobody fills the trough, and nothing is milked, shorn or gathered.

## What they give (agreed with the owner, 2026-12-16)

- Only a kind that's **well fed** gives. **Milk**: a grown cow once a day (`Husbandry.MILK_EVERY`), a
  bucket each, into an empty bucket drawn from the stockpiles at the pen (`Pens.milk`; the pen imports
  buckets while it has cows, wanting one a cow that's due). **Wool**: a grown sheep every two days
  (`SHEAR_EVERY`, and its wool grown back), vanilla's 1 to 3 in its colour, no shears (`Pens.shear`).
  **Eggs**: hens lay as they do in vanilla; one that's short has her egg put off (`Pens.feed` holds
  `eggTime` up), and the herder picks up what lies on the pen's ground (`Pens.gather`).
- When an animal was last milked or shorn is kept on the animal itself (its persistent data,
  `concord_milked`, `concord_shorn`: game time), so it goes with it from pen to pen.
- **The herder goes in to them** (the owner's choice over working from the pen's block): the duties
  **milking**, **shearing** and **gathering** (four eggs lying, or any with something in hand) stand
  on the pen's ground by the nearest animal that's due (`Pens.beside`) and do it to the one nearest
  within `HAND` (3.5 blocks: it wanders while they walk). So a pen wants a gate they can walk to; a
  walk in that fails leaves the whole inside alone for `SKIP_TICKS` (the destination's key is the
  pen's front, not the animal) and the screen says its herder can't get in. Filling goes on from outside.
- What's got is in their hands and hauled like any job's (`HAUL`); the pen's goods (`FREIGHT.goods`:
  milk, the wool of the colours it holds, eggs) have a Distribution tab. `Economy.made` counts each.

## The screen

`WorkedScreen`: a problem line (its fence is open: Show gaps, beside Done, outlines them; or its
trough is low and nothing's in stock for it), a Herd tab (Pasture: how much of its ground is grass;
Trough: what it holds and what it's kept at; a row a kind: grown, young, Fed, with what it eats on
hover; Keep: a stepper, grey while no number's set; Gives: "Milk 3 a day", grey with a dash while they're not well fed), Herders and Distribution.
The problem line also says when its herder can't get in, or there's no bucket in stock to milk into.

## How many are kept (the owner left the rules to Claude, 2026-12-17)

- **Keep**, a number a kind (`ConcordData.Pen.keep`, set by the screen's stepper: `PenPayload` →
  `Pens.act`). None set (`Husbandry.AS_IS`) and the kind is left as it is: nothing bred, nothing
  culled, so luring animals in never gets one slaughtered until a number's been chosen. The first
  step starts from how many there are.
- **Under it** (`Husbandry.breeds`: counting the young, with two grown ones ready, well fed, two of
  their fodder in the trough) the herder's **pairing** duty goes in and pairs off the nearest with
  the nearest other of its kind (`Pens.pair`: each fed one from the trough, then vanilla's own
  breeding and its five-minute rest).
- **Over it** (`Husbandry.culled`) the **culling** duty slaughters grown ones, the longest in a pen
  first (`concord_since` on the animal, set when it's first seen there): never the young, and never
  the last pair unless fewer than two are to be kept. What it gives is the animal's own loot table
  (`Pens.cull`), into the herder's hands (room for five wanted) and hauled; the pen's goods list
  the meat of a kind once it has a number.

## What it costs

- What a pen gives is worth its herder's hours and the feed put in the trough (`Pens.fill` → `Economy.used`),
  shared over the day's products by the work of taking each; days with nothing given wait for the next that has
  something (economy.md). The bucket milk goes in is not counted: it is only what carries it. Grazed grass costs nothing.
- Its leather is sewn into clothes at a tailor's bench, which comes with Husbandry too (workshops.md).

## The journal

- "The Pen" (Food, after Irrigation; Husbandry): its task is a sound pen within 8 blocks (`Journals.formed`:
  `Pens.state` is "pen"). Its figures (`pen.range`, `pen.feeds.<kind>`, `pen.shear.days`) come from `Husbandry`.

## Not wanted

- A worked or automatic switch (the owner, 2026-12-22): automatic means a machine's outputs gather in an
  output hatch to be piped on to another machine, not hauled to stock. A pen is early game and feeds
  nothing by pipe, so it has none; its herder hauls.
