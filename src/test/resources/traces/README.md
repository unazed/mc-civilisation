# Golden economy traces

Every `*.jsonl` here is replayed by `ReplayTest`: each recorded economy step is run through the
economy's modules from its inputs, and any output that differs from the record fails the test. They pin down how the economy behaves, so
refactors (moving its logic into modules) can prove they change nothing.

To add one: in game, `/concord trace start <name>`, let a few in-game days run (`/gamerule
doDaylightCycle true`, then `/tick sprint 1d` a few times), `/concord trace stop`, and copy
`<world>/concord/traces/<name>.jsonl` here. A trace that fails to replay before any refactor means
the recorder or the replayer is wrong, not the game: fix that first.
