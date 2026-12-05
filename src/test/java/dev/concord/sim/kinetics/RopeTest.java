package dev.concord.sim.kinetics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RopeTest {
    private static final double R = 0.4375;

    @Test
    void aStrandHangsFromOnePulleyToTheOther() {
        for (double rise : new double[]{0, 3, -5}) {
            assertEquals(0, Rope.height(0, 20, rise, 800, Rope.WEIGHT), 1e-9);
            assertEquals(rise, Rope.height(20, 20, rise, 800, Rope.WEIGHT), 1e-9);
        }
        // Below the straight line in between.
        assertTrue(Rope.height(10, 20, 3, 800, Rope.WEIGHT) < 1.5);
    }

    @Test
    void aTautStrandSagsAsTheParabolaSays() {
        double sag = Rope.sag(16, 800, Rope.WEIGHT);
        assertEquals(Rope.WEIGHT * 16 * 16 / (8 * 800), sag, 0.002);
        assertEquals(sag, -Rope.height(8, 16, 0, 800, Rope.WEIGHT), 1e-9);
        // Twice the span, four times the sag; half the tension, twice.
        assertEquals(4, Rope.sag(32, 800, Rope.WEIGHT) / sag, 0.05);
        assertEquals(2, Rope.sag(16, 400, Rope.WEIGHT) / sag, 0.02);
    }

    @Test
    void itCarriesUntilTheTightSideOutpullsTheSlackByItsGrip() {
        double cap = Rope.capacity(R, Rope.STRUNG);
        double[] t = Rope.tensions(Rope.STRUNG, cap, R);
        assertEquals(Rope.grip(), t[0] / t[1], 1e-6);
        assertEquals(2 * Rope.STRUNG, t[0] + t[1], 1e-9);
        assertEquals(cap, (t[0] - t[1]) * R, 1e-6);
        // Past it, the tensions stay where slipping leaves them.
        double[] past = Rope.tensions(Rope.STRUNG, 3 * cap, R);
        assertEquals(t[0], past[0], 1e-9);
        // The other way round, the other strand pulls.
        double[] back = Rope.tensions(Rope.STRUNG, -cap / 2, R);
        assertTrue(back[1] > back[0]);
        // At rest both are as strung.
        assertEquals(Rope.STRUNG, Rope.tensions(Rope.STRUNG, 0, R)[0], 1e-9);
    }

    @Test
    void strungTighterItGripsMoreButWearsUnderLoadAndDragsItsBearings() {
        assertEquals(2, Rope.capacity(R, 1600) / Rope.capacity(R, 800), 1e-9);
        // Within its working limit it doesn't wear; past it, the further past the faster.
        assertEquals(0, Rope.wear(Rope.SAFE, 60), 0);
        assertEquals(1, Rope.wear(Rope.SAFE * 1.1, 300), 1e-9);
        assertEquals(1, Rope.wear(Rope.SAFE * 2, 30), 1e-9);
        assertTrue(Rope.bearing(3200) > Rope.bearing(800));
        // Strung at 2400 N it still carries a shaft's worth (1200 N·m) without wearing.
        double[] t = Rope.tensions(2400, 1200, R);
        assertTrue(t[0] < Rope.SAFE, "" + t[0]);
    }

    @Test
    void aSpanTakesRopeForBothStrands() {
        assertTrue(Rope.length(20, 0, 800, Rope.WEIGHT) > 20);
        assertEquals(Math.hypot(20, 5), Rope.length(20, 5, 1e9, Rope.WEIGHT), 1e-3);
        assertEquals(6, Rope.items(20, 0, R)); // 2 × 20 m and a turn on each pulley: 42.8 m, 8 m an item
        assertEquals(1, Rope.items(1, 0, R));
    }
}
