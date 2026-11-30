# Concord: notes for Claude

NeoForge 1.21.1 mod (NeoForge 21.1.268, Java 21): settlements, villagers, trade, a research web.
`docs/concord.html` is the design source of truth; `README.md` describes what's actually built.
Owner: Mindaugas ("mindy", he/him). These notes are for picking the project up in a new chat.

## Ground rules (from the owner)

- **GUIs: describe or mock up the layout first** and get a yes before building or changing one.
- **Keep GUIs lean.** No obvious or explanatory filler (formulas, "materials come from the stockpiles").
  Tooltips for breakdowns are welcome.
- **Job-specific information lives in its controller's screen** (e.g. farm labour in the Farm screen),
  not in the admin menu.
- Don't turn discussion-only topics into code or docs unless asked.
- Say when a change needs a fresh world (`-PfreshWorld`) or a new marking tool.
- Terminology: a **plot** is one farmland block; a **field** is a connected group of plots.
- British spelling. Units written properly.
- Batch small fixes; update README/concord.html at milestones or when asked, not every commit.

## Workflow

- **GitHub is the shared copy:** `unazed/mc-civilisation` (private). Clone it in the cloud session,
  work there, and push a branch (`claude/<topic>`); the owner pulls or merges it on his PC
  (`D:\Projects\mc-civilisation`) and builds and runs (`runClient`) himself. Don't push to `main`
  unless asked. Pull first if the owner says he's committed something.
- **Checks:** `tools/check/check.sh <neoforge jar>` compiles `src/main` (minus `compat/jei`) against
  the NeoForge jar with small stubs for the libraries it lacks, then runs the unit tests with a tiny
  JUnit stand-in. The jar isn't in git: stage `build/moddev/artifacts/neoforge-21.1.268.jar` from the
  owner's PC (device folder `D:\Projects\mc-civilisation`) when the session has it, or ask him to
  attach it. If a stub is missing for a new API, add it under `tools/check/stubs`.
- The device shell (if connected) has `java` but no `javac`; the Gradle cache folder was denied:
  don't ask again. Prefer git over copying files to and from the device.
- **Commits:** `git -c user.name="Mindaugas Taujanskas" -c user.email="mindaugas@users.noreply.local" commit`,
  with the session's attribution lines at the end of the message.

## Code map (`src/main/java/dev/concord/`)

| Package | What's there |
| --- | --- |
| `settlement` | Server logic: `Access` (path-based reach), `Homes`, `Stranded`, `Farms`, `FarmView`, `Planting` (crop mix), `Labour` (patches, load, tending, farmer status), `Jobs` (allocation, harvest, hauling), `Research`, `Construction`, `Accessories`, `Buildings`, `Meals` (periodic pass), `Deposits`, `Marking`, `StructureInfo` |
| `sim` | Pure, unit-tested logic: `JobAllocation`, `Patches`, `CropMix`, `Techs`, `Loyalty`, `Policies` |
| `world` | Ore deposits: `DepositField`, `Family`, `Noise`, `BiomeProbe` (data in `data/<ns>/concord/family/*.json`) |
| `entity` | `ConcordVillager` and goals (`SleepAtHome`, `FarmWork`, `Study`); `Described` gives a goal a debug description |
| `data` | `ConcordData` (saved data: colonies, settlements, villagers, marks, crop mixes, workplace priority/cap), `VillagerRecord` |
| `network` | Payloads; `ConcordNetwork` registers them. `AdminSnapshotPayload` feeds the admin menu |
| `client` | Screens (`FarmScreen`, `HouseScreen`, `WorkbenchScreen`, `ClaimMapScreen`, `AdminScreen`), `ClientState` |
| `client/ui` | Reusable UI kit: `ShellScreen` (sidebar tree + page area), `Sidebar`, `Table<T>` (sortable, selectable, clickable cells), `Popup`, `Page`, `Rect`, `UiContext`. Meant for later structure screens with heavier logistics too |
| `client/admin` | Admin pages: Overview, Research, and per settlement Summary, People, Jobs, Buildings, Policies |
| `debug` | Debug tool: controller inspect; mob path tracking plus a chat log of goal changes (`PathTracker`) |

## How the main systems work (short)

- **Everything is path-based.** A `Destination` is blocks plus stand spots; only complete paths count.
  Unloaded villagers are judged from the Town Hall's working space (`Access.hallKey`).
- **Villagers** idle around the Town Hall, or around their farm by day while farming.
  Loyalty = 30·food + 25·housing + 10·work + 35 (pending pay and amenities).
- **Jobs:** `JobAllocation` fills workplaces by priority (farms before desks on a tie). Each opening
  goes to the most experienced free villager, then the longest-serving; a higher priority bumps the
  newest worker from a lower one. Nobody moves without a reason; pinned villagers never move.
- **Farms:** range boundary of 32 blocks; plots are tilled farmland. Load per plot: wheat and
  beetroot 1, carrots and potatoes 2. A novice carries 32 (more with skill). Staffing comes from the
  mix's load, so it's stable across harvests. Patches go best-fit (best farmer to the fields growing
  most of the mix's main crop). Tending makes a patch grow 1.5× while its farmer is there by day.
- **Research:** colony-wide, a base rate plus Study Desks × skill. Points split by share; samples
  are optional per tech. Workbench → Agriculture.

## Gotchas learnt the hard way

- `StreamCodec.composite` takes at most 6 fields: nest records.
- Running goals are only re-checked every other tick (parity by entity id), so never gate a goal
  check on `tickCount % N`. Use a "ticks since last check" counter.
- Non-full blocks are pathfindable by default: furniture-like blocks need
  `isPathfindable(...) = false`.
- Screens refresh every second via `RefreshPayload`. Decide whether to rebuild widgets from the
  *new* data, not from state that only updates when drawn.
- Lambdas need effectively final locals (a Gradle build once failed on this; `check.sh` catches it).
- `build/` isn't committed, so anything generated there (the NeoForge jar) has to come from the owner.

## Discussed but not built (don't start without being asked)

- Ore part 2: yields, depletion, mineral names, prospector's pick, research visibility.
- Timekeeping tech (work hours and overwork costs) off the Workbench branch.
- Births.
- Freezing or versioning the deposit layout so updates don't change existing worlds (declined for now).
