package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The replayer itself, on hand-worked steps: it passes the right answers and catches wrong ones. */
class ReplayCheckTest {
    private static Replay replay(Trace t) {
        Replay r = new Replay(Samples.SETTINGS);
        r.check(t);
        return r;
    }

    @Test
    void hungerByHand() {
        // 100 ticks, all farm work, novice: 0.1 h / 8 h a meal = 0.0125.
        assertEquals(List.of(), replay(new Trace.HungerStep(1100, "s", "v", 1000, 100, 0, 0, 0, 0.5, 0.25, 0.5125, 0.2625)).problems);
        assertTrue(!replay(new Trace.HungerStep(1100, "s", "v", 1000, 100, 0, 0, 0, 0.5, 0.25, 0.6, 0.3)).problems.isEmpty());
        // Frozen (gap over 2000 ticks): nothing changes.
        assertEquals(List.of(), replay(new Trace.HungerStep(9000, "s", "v", 1000, 100, 0, 0, 0, 0.5, 0.25, 0.5, 0.25)).problems);
    }

    @Test
    void sittingByHand() {
        // Two diners want 1 serving each; 1 bread in store, so fair share gives half each. (Values exact in binary:
        // the replay compares to the bit.)
        Trace.Sitting ok = new Trace.Sitting(6000, "s", "fair", "cheapest", 0, 0, 0,
                List.of(new Trace.Diner("a", 1.125, 1, 0.125, 10, 1, 1, 0.5, 0.5, 0.5, 0.5),
                        new Trace.Diner("b", 0.875, 1, -0.125, 20, 1, 1, 0.5, 0.5, 0.5, 0.5)),
                List.of(new Trace.Food(0, "minecraft:bread", 1, 5, 1, 1.2)),
                List.of(new Trace.Draw(0, "minecraft:bread", 1, 1, 0.5)), 1, 5, 0, 0);
        assertEquals(List.of(), replay(ok).problems);
        Trace.Sitting wrongDraw = new Trace.Sitting(6000, "s", "fair", "cheapest", 0, 0, 0, ok.diners(), ok.foods(),
                List.of(new Trace.Draw(0, "minecraft:bread", 2, 1, 0.5)), 1, 5, 0, 0);
        assertTrue(!replay(wrongDraw).problems.isEmpty());
        Trace.Sitting tenure = new Trace.Sitting(6000, "s", "tenure", "cheapest", 0, 0, 0, ok.diners(), ok.foods(), ok.draws(),
                1, 5, 0, 0);
        assertTrue(!replay(tenure).problems.isEmpty()); // tenure feeds b first: the recorded halves are wrong
    }

    @Test
    void dueByHand() {
        // The clock moved from hour index 5 (11:00) to 8 (14:00): a 06–14 worker's 14:00 sitting is due.
        int mask = dev.concord.sim.Timetables.mask(6, 14);
        Trace.Due due = new Trace.Due(8000, "s", 5, 8, true, 8000,
                List.of(new Trace.Candidate("a", mask, List.of(6, 14), 0, true, -1)));
        assertEquals(List.of(), replay(due).problems);
        Trace.Due notDue = new Trace.Due(8000, "s", 5, 7, true, 8000,
                List.of(new Trace.Candidate("a", mask, List.of(6, 14), 0, true, -1)));
        assertEquals(1, replay(notDue).problems.size());
    }

    @Test
    void paydayByHand() {
        // 2 meals a day at 0.5 h each = 1 h fed; 0.3 × 8 h made = 2.4 h going; fed fully + nothing else = 1/2.4.
        double ratio = 1 / 2.4;
        Trace.Pay pay = new Trace.Pay("a", 0, "farmer", 8, 0, 0, 0, 8, new double[]{1, 1}, 2, 1, 2.4, 1, List.of(), 0, ratio,
                new double[0], new double[]{ratio});
        assertEquals(List.of(), replay(new Trace.Payday(24100, "s", new Trace.MealValue(1, 2, false, 0.5), List.of(pay))).problems);
    }
}
