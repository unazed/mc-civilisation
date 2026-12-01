package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Walking costs: legs to ticks, the day's multiplier, what comes out of work, hauling, learning from real walks. */
class TravelModuleTest {
    // 0.1 blocks a tick (2 a second), a 1000-tick meal hour, 100 ticks eating, 64 items a trip.
    static final TravelModule.Rules RULES = new TravelModule.Rules(0.1, 1000, 100, 64);

    static BirthModule.Dice dice(double... d) {
        int[] i = {0};
        return () -> d[Math.min(i[0]++, d.length - 1)];
    }

    @Test
    void multiplierIsANormalAroundTheMeanWithAFloor() {
        TravelModule.Walking w = new TravelModule.Walking(1.2, 0.1);
        // u1 = 1 - e^-0.5 gives |z| = 1; u2 = 0 gives cos = 1.
        assertEquals(1.3, TravelModule.multiplier(w, 1 - Math.exp(-0.5), 0), 1e-12);
        assertEquals(1.1, TravelModule.multiplier(w, 1 - Math.exp(-0.5), 0.5), 1e-12);
        assertEquals(TravelModule.FLOOR, TravelModule.multiplier(new TravelModule.Walking(0.5, 0), 0.3, 0.3), 0);
    }

    @Test
    void ticksFromLegs() {
        assertEquals(200, TravelModule.ticks(20, RULES, 1), 1e-9);
        assertEquals(240, TravelModule.ticks(20, RULES, 1.2), 1e-9);
        assertEquals(0, TravelModule.ticks(Double.NaN, RULES, 1), 0);
        assertEquals(0, TravelModule.ticks(-3, RULES, 1), 0);
    }

    @Test
    void aWorkersDay() {
        // Multiplier 1 (mean 1, no spread). Home 10 blocks from the Hall, work 30 from it, stockpile 16 from work.
        TravelModule.Walking w = new TravelModule.Walking(1, 0);
        TravelModule.Legs legs = new TravelModule.Legs(10, 30, 30, 10, 16);
        Trace.TravelDay d = TravelModule.day(legs, RULES, w, dice(0.5, 0.25), 0, "s", "v", Probe.NONE);
        assertEquals(1, d.multiplier(), 1e-12);
        // In work: 100 to the Hall + 100 eating + 300 on to work; the meal walk 600 + 100 eating fits the hour.
        assertEquals(500, d.inWork(), 1e-9);
        // Outside work: the meal walk (600, inside the hour) + back to the Hall 300 + home 100.
        assertEquals(1000, d.outside(), 1e-9);
        // Hauling: 2 × 160 ticks a trip over 64 items.
        assertEquals(5, d.haulPerItem(), 1e-9);
        // A far farm: the meal walk runs past the hour.
        Trace.TravelDay far = TravelModule.day(new TravelModule.Legs(10, 60, 60, 10, Double.NaN), RULES, w, dice(0.5, 0.25), 0, "s", "v",
                Probe.NONE);
        assertEquals(100 + 100 + 600 + (1200 + 100 - 1000), far.inWork(), 1e-9);
        assertEquals(0, far.haulPerItem(), 0);
        assertEquals(1000 + 600 + 100, far.outside(), 1e-9); // the meal walk counts up to the hour, the rest is work time
    }

    @Test
    void shareOfAShiftLeft() {
        assertEquals(0.75, TravelModule.share(8000, 2000), 1e-12);
        assertEquals(0, TravelModule.share(8000, 9000), 0);
        assertEquals(0, TravelModule.share(0, 10), 0);
    }

    @Test
    void learnsFromRealWalks() {
        TravelModule.Walking w = new TravelModule.Walking(1, 0);
        for (int i = 0; i < 200; i++) w = TravelModule.learn(w, 1.5, 0.05);
        assertEquals(1.5, w.mean(), 1e-3);
        TravelModule.Walking n = TravelModule.learn(new TravelModule.Walking(1, 0), 2, 0.5);
        assertEquals(1.5, n.mean(), 1e-12);
        assertEquals(Math.sqrt(0.5 * 0.5), n.sd(), 1e-12); // (1 - a) × a × d² = 0.25
        assertEquals(w, TravelModule.learn(w, Double.NaN, 0.5));
        assertEquals(w, TravelModule.learn(w, 0, 0.5));
    }

    @Test
    void daysReplay() {
        Trace.TravelDay d = TravelModule.day(new TravelModule.Legs(12.5, 31, 31, 12.5, 9), RULES, TravelModule.Walking.DEFAULT,
                dice(0.31, 0.77), 24000, "s", "v", Probe.NONE);
        Replay r = new Replay(Samples.SETTINGS);
        r.check(TraceCodec.read(TraceCodec.line(d)));
        assertEquals(List.of(), r.problems);
        Trace.TravelDay wrong = new Trace.TravelDay(d.time(), d.settlement(), d.villager(), d.legs(), d.rules(), d.walking(), d.draws(),
                d.multiplier(), d.inWork() + 1, d.outside(), d.haulPerItem());
        Replay x = new Replay(Samples.SETTINGS);
        x.check(wrong);
        assertTrue(!x.problems.isEmpty());
    }
}
