package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Hunger edges the golden traces never reached. */
class HungerModuleTest {
    private static Replay.State state(double hunger, double accrued, long updated, long farmMark, long studyMark) {
        return new Replay.State(hunger, accrued, updated, farmMark, studyMark, -1);
    }

    @Test
    void farmAndStudyInOneWindowShareIt() {
        // 100 ticks; the log says 80 of farm and 80 of study. Farm takes its 80, study only the 20 left, nothing free.
        Replay.State s = state(0, 0, 1000, 0, 0);
        HungerModule.accrue(s, 1100, 80, 80, Samples.HUNGER, Probe.NONE, "s", "v");
        double expected = 0.08 / 8 + 0.02 / 10;
        assertEquals(expected, s.hunger(), 0);
        assertEquals(expected, s.accrued(), 0);
    }

    @Test
    void accruedStopsAtTheCap() {
        Replay.State s = state(2.99, 2.99, 1000, 0, 0);
        HungerModule.accrue(s, 3000, 2000, 0, Samples.HUNGER, Probe.NONE, "s", "v");
        assertEquals(3, s.hunger(), 0);
        assertEquals(3, s.accrued(), 0);
    }

    @Test
    void aGapOfExactlyTheFrozenLengthStillCounts() {
        Replay.State s = state(0, 0, 1000, 0, 0);
        HungerModule.accrue(s, 1000 + HungerModule.FROZEN, 0, 0, Samples.HUNGER, Probe.NONE, "s", "v");
        assertEquals(2.0 / 16, s.hunger(), 0);
        Replay.State t = state(0, 0, 1000, 0, 0);
        HungerModule.accrue(t, 1001 + HungerModule.FROZEN, 0, 0, Samples.HUNGER, Probe.NONE, "s", "v");
        assertEquals(0, t.hunger(), 0);
        assertEquals(1001 + HungerModule.FROZEN, t.updated()); // only the count restarts
    }
}
