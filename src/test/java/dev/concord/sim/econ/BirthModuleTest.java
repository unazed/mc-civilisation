package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Births: the streak, who checks, what they project, the chance and the roll, and children's traits. */
class BirthModuleTest {
    static final BirthModule.Rules RULES = new BirthModule.Rules(true, 3, 2, 0.25, 3, 0.15, 5, 3);

    static final class Streak implements BirthModule.Streak {
        int days;
        double first = Double.NaN;

        Streak(int days, double first) {
            this.days = days;
            this.first = first;
        }

        public int days() {
            return days;
        }

        public double first() {
            return first;
        }

        public void set(int d, double f) {
            days = d;
            first = f;
        }
    }

    static final class Adult implements BirthModule.Adult {
        final String id;
        final double foresight, optimism, loyalty;
        long due = -1, rest;

        Adult(String id, double foresight, double optimism, double loyalty) {
            this.id = id;
            this.foresight = foresight;
            this.optimism = optimism;
            this.loyalty = loyalty;
        }

        public String id() {
            return id;
        }

        public double foresight() {
            return foresight;
        }

        public double optimism() {
            return optimism;
        }

        public double loyalty() {
            return loyalty;
        }

        public long restUntil() {
            return rest;
        }

        public void expect(long d) {
            due = d;
        }
    }

    /** Fixed draws in order, then the last one repeated. */
    static BirthModule.Dice dice(double... d) {
        int[] i = {0};
        return () -> d[Math.min(i[0]++, d.length - 1)];
    }

    static List<Adult> adults(int n, double loyalty) {
        List<Adult> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Adult("v" + i, 0.5, 0.5, loyalty));
        return out;
    }

    static Trace.BirthCheck close(Streak st, double servings, double perDay, int population, List<Adult> eligible,
                                  BirthModule.Rules r, BirthModule.Dice dice) {
        return BirthModule.close(st, servings, perDay, population, eligible, r, dice, 48000, "s", 2, Probe.NONE);
    }

    @Test
    void streakCountsClosesAtCover() {
        Streak st = new Streak(0, Double.NaN);
        close(st, 29, 10, 2, adults(2, 90), RULES, dice(0));
        assertEquals(0, st.days);
        close(st, 30, 10, 2, adults(2, 90), RULES, dice(0)); // exactly 3 d counts
        assertEquals(1, st.days);
        assertEquals(3.0, st.first, 0);
        close(st, 50, 10, 2, adults(2, 90), RULES, dice(0));
        assertEquals(2, st.days);
        assertEquals(3.0, st.first, 0); // the first close stays the start
        close(st, 20, 10, 2, adults(2, 90), RULES, dice(0));
        assertEquals(0, st.days);
        assertTrue(Double.isNaN(st.first));
        assertEquals(0.0, BirthModule.cover(-5, 10), 0);
        // Nobody eating: no cover, no streak.
        close(st, 100, 0, 0, List.of(), RULES, dice(0));
        assertEquals(0, st.days);
    }

    @Test
    void checksStartOnceTheStreakIsLongEnough() {
        Streak st = new Streak(0, Double.NaN);
        assertEquals(0, close(st, 40, 10, 4, adults(4, 90), RULES, dice(0)).checks().size());
        Trace.BirthCheck c = close(st, 40, 10, 4, adults(4, 90), RULES, dice(0));
        assertEquals(2, c.checks().size()); // floor(4 / 2)
        assertEquals(4, c.draws().length); // two picks, two rolls
    }

    @Test
    void halfThePopulationRoundedDownAndNoMoreThanAreFree() {
        assertEquals(0, close(new Streak(5, 4), 40, 10, 1, adults(1, 90), RULES, dice(0)).checks().size());
        assertEquals(2, close(new Streak(5, 4), 40, 10, 5, adults(5, 90), RULES, dice(0)).checks().size());
        // Seven villagers, but five already expecting: only the two free ones can check.
        assertEquals(2, close(new Streak(5, 4), 40, 10, 7, adults(2, 90), RULES, dice(0.99)).checks().size());
    }

    @Test
    void picksAreDistinctAndFollowTheDraws() {
        List<Adult> six = adults(6, 90);
        // Draws 0.99 pick the last remaining each time: v5, then v0 moved to 5... all distinct either way.
        Trace.BirthCheck c = close(new Streak(5, 4), 40, 10, 6, six, RULES, dice(0.99, 0.99, 0.99, 1, 1, 1));
        Set<String> who = new HashSet<>();
        for (Trace.Check k : c.checks()) who.add(k.villager());
        assertEquals(3, who.size());
        assertEquals("v5", c.checks().get(0).villager());
        // Draw 0 keeps the sorted order.
        Trace.BirthCheck d = close(new Streak(5, 4), 40, 10, 6, adults(6, 90), RULES, dice(0, 0, 0, 1, 1, 1));
        assertEquals("v0", d.checks().get(0).villager());
        assertEquals("v2", d.checks().get(2).villager());
    }

    @Test
    void projectionWeighsTheTrendByForesightAndOptimism() {
        // Falling 1 d a day over a 3-day gestation from 4 d: full foresight, no optimism sees 1 d.
        assertEquals(1.0, BirthModule.projected(4, -1, 1, 0, 3), 1e-12);
        assertEquals(4.0, BirthModule.projected(4, -1, 1, 1, 3), 1e-12); // fully optimistic: ignores the fall
        assertEquals(4.0, BirthModule.projected(4, -1, 0, 0, 3), 1e-12); // no foresight: today is all they see
        assertEquals(2.5, BirthModule.projected(4, -1, 1, 0.5, 3), 1e-12);
        assertEquals(5.5, BirthModule.projected(4, 1, 0.5, 0.9, 3), 1e-12); // a rise is never shrunk
        assertEquals(1.5, BirthModule.trend(7, 4, 3), 1e-12); // 4 d to 7 d over two days
        assertEquals(0.0, BirthModule.trend(7, 4, 1), 0);
    }

    @Test
    void aFallingTrendStopsTheShortSighted() {
        // Streak began at 6 d, now 4 d after 2 more closes: -1 d a day.
        List<Adult> two = List.of(new Adult("a", 1, 0, 90), new Adult("b", 1, 1, 90));
        Trace.BirthCheck c = close(new Streak(2, 6), 40, 10, 4, two, RULES, dice(0, 0, 0, 0));
        assertEquals(-1.0, c.trend(), 1e-12);
        assertEquals(0.0, c.checks().get(0).chance(), 0); // a sees 1 d: no
        assertEquals(0.25, c.checks().get(1).chance(), 0); // b ignores the fall
        // Seeing exactly the target is enough: 4.5 d falling 0.5 d a day, over 3 days, is 3 d.
        List<Adult> edge = List.of(new Adult("a", 1, 0, 90), new Adult("b", 1, 0, 90));
        Trace.BirthCheck e = close(new Streak(1, 5), 45, 10, 2, edge, RULES, dice(0, 0));
        assertEquals(3.0, e.checks().get(0).projected(), 0);
        assertEquals(0.25, e.checks().get(0).chance(), 0);
    }

    @Test
    void loyaltyScalesTheChance() {
        assertEquals(1.25, BirthModule.loyaltyFactor(105), 0);
        assertEquals(1.0, BirthModule.loyaltyFactor(100), 0);
        assertEquals(1.0, BirthModule.loyaltyFactor(80), 0);
        assertEquals(0.5, BirthModule.loyaltyFactor(79.9), 0);
        assertEquals(0.5, BirthModule.loyaltyFactor(60), 0);
        assertEquals(0.0, BirthModule.loyaltyFactor(59.9), 0);
        List<Adult> restless = List.of(new Adult("a", 0.5, 0.5, 50), new Adult("b", 0.5, 0.5, 50));
        Trace.BirthCheck c = close(new Streak(5, 4), 40, 10, 2, restless, RULES, dice(0, 0));
        assertEquals(0.0, c.checks().get(0).chance(), 0);
        assertEquals(-1, c.checks().get(0).due());
        List<Adult> thriving = List.of(new Adult("a", 0.5, 0.5, 110), new Adult("b", 0.5, 0.5, 110));
        assertEquals(0.3125, close(new Streak(5, 4), 40, 10, 2, thriving, RULES, dice(0, 0)).checks().get(0).chance(), 0);
    }

    @Test
    void aHitStartsTheGestation() {
        List<Adult> two = adults(2, 90);
        Trace.BirthCheck c = close(new Streak(5, 4), 40, 10, 2, two, RULES, dice(0, 0.2499));
        Trace.Check k = c.checks().get(0);
        assertEquals(48000 + 72000, k.due());
        assertEquals(k.due(), two.get(0).due);
        assertEquals(-1, two.get(1).due);
        // The roll must be under the chance: equal misses.
        List<Adult> again = adults(2, 90);
        assertEquals(-1, close(new Streak(5, 4), 40, 10, 2, again, RULES, dice(0, 0.25)).checks().get(0).due());
        assertEquals(-1, again.get(0).due);
    }

    @Test
    void offMeansNoChecksButTheStreakStillRuns() {
        BirthModule.Rules off = new BirthModule.Rules(false, 3, 2, 0.25, 3, 0.15, 5, 3);
        Streak st = new Streak(5, 4);
        Trace.BirthCheck c = close(st, 40, 10, 4, adults(4, 90), off, dice(0));
        assertEquals(0, c.checks().size());
        assertEquals(0, c.draws().length);
        assertEquals(6, st.days);
        assertTrue(!BirthModule.allowed(4, 6, off));
        assertTrue(BirthModule.allowed(4, 2, RULES));
        assertTrue(BirthModule.allowed(3, 2, RULES));
        assertTrue(!BirthModule.allowed(2.9, 6, RULES));
        assertTrue(!BirthModule.allowed(4, 1, RULES));
    }

    @Test
    void childrenTakeAfterTheirParentWithinTheNoise() {
        Trace.Born low = BirthModule.born("p", 0.5, 0.05, dice(0, 0), RULES, 1, "s", "c", Probe.NONE);
        assertEquals(0.35, low.foresight(), 1e-12);
        assertEquals(0.0, low.optimism(), 0); // kept to 0..1
        Trace.Born mid = BirthModule.born("p", 0.5, 0.5, dice(0.5, 0.5), RULES, 1, "s", "c", Probe.NONE);
        assertEquals(0.5, mid.foresight(), 0);
        Trace.Born high = BirthModule.born("p", 0.95, 0.5, dice(1, 1), RULES, 1, "s", "c", Probe.NONE);
        assertEquals(1.0, high.foresight(), 0);
        assertEquals(0.65, high.optimism(), 1e-12);
        Trace.Born split = BirthModule.born("p", 0.5, 0.5, dice(0, 1), RULES, 1, "s", "c", Probe.NONE);
        assertEquals(0.35, split.foresight(), 1e-12);
        assertEquals(0.65, split.optimism(), 1e-12);
    }

    @Test
    void newbornsAndParentsRestFirst() {
        Trace.Born b = BirthModule.born("p", 0.5, 0.5, dice(0.5, 0.5), RULES, 1000, "s", "c", Probe.NONE);
        assertEquals(1000 + 72000, b.parentRest());
        assertEquals(1000 + 120000, b.childRest());
        // Four villagers, two of them resting: floor(4 / 2) = 2 checks, but only the two rested can make them.
        List<Adult> four = adults(4, 90);
        four.get(0).rest = 48001; // still resting at the close (tick 48000)
        four.get(1).rest = 48000; // done resting exactly now: can check
        four.get(2).rest = 90000;
        Trace.BirthCheck c = close(new Streak(5, 4), 40, 10, 4, four, RULES, dice(0, 0, 0, 0));
        assertEquals(4, c.prospects().size());
        assertEquals(2, c.checks().size());
        assertEquals("v1", c.checks().get(0).villager());
        assertEquals("v3", c.checks().get(1).villager());
        // Everyone resting: no checks, no draws.
        for (Adult a : four) a.rest = 50000;
        Trace.BirthCheck none = close(new Streak(5, 4), 40, 10, 4, four, RULES, dice(0));
        assertEquals(0, none.checks().size());
        assertEquals(0, none.draws().length);
    }

    @Test
    void traitsFromAnIdAreStableAndInRange() {
        UUID id = UUID.fromString("3f2b8c1e-0000-4000-8000-00000000abcd");
        double[] a = BirthModule.traitsOf(id), b = BirthModule.traitsOf(id);
        assertEquals(a[0], b[0], 0);
        assertEquals(a[1], b[1], 0);
        double sumF = 0;
        for (int i = 0; i < 2000; i++) {
            double[] t = BirthModule.traitsOf(new UUID(i * 0x9E3779B97F4A7C15L, ~i));
            assertTrue(t[0] >= 0 && t[0] < 1 && t[1] >= 0 && t[1] < 1);
            sumF += t[0];
        }
        assertEquals(0.5, sumF / 2000, 0.03);
    }

    @Test
    void stepsReplayFromTheirRecords() {
        List<Adult> four = List.of(new Adult("d", 0.9, 0.1, 85), new Adult("a", 0.3, 0.7, 105), new Adult("c", 0.6, 0.4, 65),
                new Adult("b", 0.2, 0.9, 50));
        Trace.BirthCheck c = close(new Streak(2, 5.5), 41.5, 10, 5, four, RULES, dice(0.7, 0.1, 0.05, 0.3));
        Replay r = new Replay(Samples.SETTINGS);
        r.check(TraceCodec.read(TraceCodec.line(c)));
        Trace.Born b = BirthModule.born("p", 0.4, 0.6, dice(0.2, 0.9), RULES, 5, "s", "c", Probe.NONE);
        r.check(TraceCodec.read(TraceCodec.line(b)));
        assertEquals(List.of(), r.problems);
        // A wrong outcome is caught.
        Trace.BirthCheck wrong = new Trace.BirthCheck(c.time(), c.settlement(), c.day(), c.servings(), c.perDay(), c.population(),
                c.rules(), c.streakBefore(), c.firstBefore(), c.streakAfter(), c.firstAfter(), c.trend(), c.prospects(), c.draws(),
                List.of(new Trace.Check("a", 4, 0.25, 0.05, 120000), c.checks().get(1)));
        Replay w = new Replay(Samples.SETTINGS);
        w.check(wrong);
        assertEquals(1, w.problems.size());
    }
}
