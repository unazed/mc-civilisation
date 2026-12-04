# Research

`settlement/Research`, pure `sim/Techs`. Colony-wide: a base rate plus Study Desks × skill (desks
belong to a Library, rooms.md). Points split by share; samples are optional per tech.

## The web

Workbench → Agriculture → Granary, Logistics, Baking. Workbench → Mining. Workbench → Plumbing.
Timekeeping exists but has no place in the web yet (granted by command). Plumbing's place after the
Workbench, and the Workshop being unlocked at the Workbench itself, are unconfirmed. Costs and samples are
mostly placeholders. A tech's `unlocks` can be any item the Workbench makes.

- Baking: the Quern, the Oven; also the firebox, flues, the flue port, the thermometer and the
  pressure gauge (the last few unconfirmed).
- Mining: the Mine, the prospector's pick, the Stamp Battery.
- Plumbing: pipes, the pipe port, tank, intake, pump, well head, irrigation channel.

## The page

A web (the owner's call): the kit's `Graph` laid out by `Techs.web`, solid for researched, a dashed
line to a locked tech, and a `Split` panel for the picked tech (bar, share stepper, samples, what
it unlocks). Techs more than one step past what's open are in signs. Once Mining is researched it
has tabs: Web and Minerals (every mineral, in signs until read; mining.md).

`/concord research add <tech>` grants one.
