package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TarStillTest {
    @Test
    void theDefaultCutsSplitATarAsTheWorksDid() {
        double[] s = TarStill.shares(TarStill.DEFAULT_CUTS);
        assertEquals(0.03, s[0], 1e-9);
        assertEquals(0.10, s[1], 1e-9);
        assertEquals(0.10, s[2], 1e-9);
        assertEquals(0.19, s[3], 1e-9);
        assertEquals(0.58, s[4], 1e-9);
        // Cut creosote later and it takes some of the anthracene oil's.
        double[] later = TarStill.shares(new double[]{170, 230, 300, 350});
        assertTrue(later[2] > s[2] && later[3] < s[3] && Math.abs(later[4] - s[4]) < 1e-9);
    }

    @Test
    void cutsAreKeptInOrderAndInBounds() {
        double[] c = TarStill.tidy(new double[]{250, 200, 500, Double.NaN});
        for (int i = 1; i < c.length; i++) assertTrue(c[i] > c[i - 1], java.util.Arrays.toString(c));
        assertTrue(c[c.length - 1] <= TarStill.HIGHEST);
        assertEquals(TarStill.cut(150, TarStill.DEFAULT_CUTS), 0);
        assertEquals(TarStill.cut(250, TarStill.DEFAULT_CUTS), 2);
        assertEquals(TarStill.cut(360, TarStill.DEFAULT_CUTS), 4);
    }

    /** A pot of tar fired at so many watts to its last cut: {seconds, what came over in each cut (kg), the pitch (kg)}. */
    private static double[] run(double kg, double watts) {
        TarStill.Batch b = new TarStill.Batch();
        b.charge(kg, 288.15);
        double[] cuts = new double[TarStill.CUTS.size()];
        int sec = 0;
        while (sec < 100_000) {
            double head = b.head();
            int cut = TarStill.cut(Double.isNaN(head) ? 0 : head, TarStill.DEFAULT_CUTS);
            if (cut >= cuts.length) break;
            double came = TarStill.step(b, watts, 1, TarStill.DEFAULT_CUTS[3]);
            cuts[cut] += came;
            sec++;
            if (b.over / b.charge >= TarStill.over(TarStill.DEFAULT_CUTS[3]) - 1e-9) break;
        }
        double[] out = new double[cuts.length + 2];
        out[0] = sec;
        System.arraycopy(cuts, 0, out, 1, cuts.length);
        out[cuts.length + 1] = b.left();
        return out;
    }

    @Test
    void aChargeIsHeatedThroughItsCutsToPitch() {
        double[] r = run(118, 80e3); // 100 L of tar on a good fire
        double[] want = TarStill.shares(TarStill.DEFAULT_CUTS);
        for (int i = 0; i < 4; i++) assertEquals(want[i] * 118, r[1 + i], 0.6, "cut " + i);
        assertEquals(want[4] * 118, r[5], 0.6);
        // Some twenty minutes: most of it warming the pot and tar, the rest boiling its oils off.
        assertTrue(r[0] > 600 && r[0] < 2400, r[0] + " s");
        // Half the fire, twice as long.
        double[] slow = run(118, 40e3);
        assertEquals(2 * r[0], slow[0], 0.05 * r[0]);
    }

    @Test
    void aPotCoolsWithoutDistilling() {
        TarStill.Batch b = new TarStill.Batch();
        b.charge(100, 500);
        double over = b.over;
        assertEquals(0, TarStill.step(b, -5e3, 10, 350), 1e-12);
        assertTrue(b.kelvin < 500 && b.over == over);
    }

    @Test
    void aWormShortOfWaterLetsVapourPast() {
        TarStill.Worm enough = TarStill.worm(0.05, 250, 1.0, 288.15);
        assertEquals(0.05, enough.condensed(), 1e-12);
        assertTrue(enough.waterOut() > 288.15 && enough.waterOut() < TarStill.WORM_HOTTEST);
        TarStill.Worm short_ = TarStill.worm(0.05, 250, 0.05, 288.15);
        assertTrue(short_.lost() > 0.01, "lost " + short_.lost());
        assertEquals(TarStill.WORM_HOTTEST, short_.waterOut(), 1e-6);
        assertEquals(0.05, TarStill.worm(0.05, 250, 0, 288.15).lost(), 1e-12);
    }

    @Test
    void heatIsNeverLostAtTheEndOfARunOrOverItsBoilingPoint() {
        double end = TarStill.DEFAULT_CUTS[TarStill.DEFAULT_CUTS.length - 1];
        // Run to its last cut, then fired on: what's left only warms, every second.
        TarStill.Batch b = new TarStill.Batch();
        b.charge(118, 288.15);
        for (int i = 0; i < 20_000 && b.over / b.charge < TarStill.over(end) - 1e-9; i++) TarStill.step(b, 80e3, 1, end);
        for (int i = 0; i < 100; i++) {
            double before = b.kelvin;
            assertEquals(0, TarStill.step(b, 80e3, 1, end), 1e-9);
            assertEquals(80e3 / b.capacity(), b.kelvin - before, 1e-6, "second " + i);
        }
        // A pot hotter than its tar boils (cold tar onto a hot pot): the heat over it boils some off.
        TarStill.Batch hot = new TarStill.Batch();
        hot.charge(118, 288.15);
        hot.kelvin = TarStill.boils(0) + 273.15 + 10;
        double capacity = hot.capacity();
        double came = TarStill.step(hot, 1, 1, end);
        assertTrue(came > 0.1, came + " kg");
        // All of it in what boiled off and the pot's climb with what's left.
        assertEquals(10 * capacity, came * TarStill.LATENT + (hot.kelvin - TarStill.boils(0) - 273.15) * capacity, 0.05 * 10 * capacity);
    }
}
