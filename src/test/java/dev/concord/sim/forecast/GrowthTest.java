package dev.concord.sim.forecast;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrowthTest {
    @Test
    void theSameCropAlongBothAxesOrDiagonallyHalvesSpeed() {
        assertEquals(10f, Growth.speed(10f, true, false, false), 0); // a plain row: no penalty
        assertEquals(5f, Growth.speed(10f, true, false, true), 0);
        assertEquals(5f, Growth.speed(10f, true, true, false), 0);
        assertEquals(5f, Growth.speed(10f, true, true, true), 0); // halved once, not twice
        assertEquals(5f, Growth.speed(10f, false, false, true), 0);
        assertEquals(10f, Growth.speed(10f, false, false, false), 0);
    }

    @Test
    void chanceFollowsVanillasRule() {
        assertEquals(1.0 / 3, Growth.chance(10f, 1), 0); // 25 / 10 = 2.5, floored 2, + 1
        assertEquals(1.0 / 6, Growth.chance(5f, 1), 0);
        assertEquals(2.0 / 3 / 3, Growth.chance(10f, 2.0 / 3), 1e-15);
    }

    @Test
    void expectedStagesScaleWithTicksSpeedAndBoost() {
        assertEquals(100 * 3 / 4096.0 / 3 * 1.5, Growth.expected(100, 3, 1.0 / 3, 1.5), 1e-15);
        assertEquals(0, Growth.expected(100, 0, 1.0 / 3, 1), 0);
    }

    @Test
    void poissonDrawsHaveTheirMean() {
        Random r = new Random(7);
        for (double lambda : new double[]{0.02, 1.5, 40}) {
            long sum = 0;
            int n = 200_000;
            for (int i = 0; i < n; i++) sum += Growth.poisson(lambda, r);
            assertEquals(lambda, sum / (double) n, lambda * 0.05 + 0.002);
        }
        assertEquals(0, Growth.poisson(0, r));
    }

    @Test
    void neighboursHaveTheirOwnKeys() {
        java.util.Set<Long> keys = new java.util.HashSet<>();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 1; dy++) keys.add(Growth.key(-3 + dx, 64 + dy, 5 + dz));
        assertEquals(27, keys.size());
        assertTrue(Growth.key(-1, 64, 0) != Growth.key(1, 64, 0));
    }
}
