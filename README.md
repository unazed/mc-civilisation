# Concord

A Minecraft mod about building a settlement that runs itself, on machinery that behaves like the real thing.

You found a town, villagers move in, and they do the work: they farm, fell, mine, bake, haul and smelt, and they expect meals, beds and pay in return. You decide what gets built, who does what and what to research next.

## What's in it

- **Settlements**: villagers with jobs, timetables, wages, loyalty and families, and an economy that prices what they make
- **Work**: farms with real soil water, forestry, livestock, mines, bakeries, and workshops that you link up into chains
- **Power**: water wheels and windmills, with shafts, gears and ropes that carry real torque and speed
- **Heat and water**: fires, flues, pipes, pumps, wells and steam boilers (which can burst)
- **Metal**: charcoal and coke, then copper and bronze from the furnace to the anvil
- **Research**: a web of techs that opens all of this up a piece at a time

It's early and changing often, so expect rough edges, and worlds that don't always survive an update.

## Getting started

1. Build a closed room with a door and put a **Town Hall** in it (logs, a bell, two paper and a crafting table).
2. Right-click it to name your colony. Your first two villagers turn up.
3. Add a **Stockpile** with some food in its chests, and beds.
4. Press **N** for the journal, which takes you on from there.

**G** opens the administration menu, **J** the claim map, and **K** shows claim borders.

## Running it

It needs Minecraft 1.21.1 with NeoForge. To run it from source you need JDK 21 (on Linux or macOS, use `./gradlew`):

```
gradlew.bat runClient    # play it in a dev world
gradlew.bat test         # run the unit tests
gradlew.bat build        # build the jar into build/libs
```

## Reading more

- [`docs/concord.html`](docs/concord.html): the design
- [`docs/guide.md`](docs/guide.md): the long guide, with every system, command and setting (parts are behind the mod)
- [`docs/notes/`](docs/notes): how each system works inside
