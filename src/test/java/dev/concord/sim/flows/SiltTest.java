package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SiltTest {
    @Test
    void tailingsLeftToStandComeClear() {
        assertEquals(0.05 / Math.E, Silt.settled(0.05, Silt.SETTLES), 1e-12);
        assertTrue(Silt.settled(0.05, 300) < Silt.CLEAR);
        assertEquals(0.05, Silt.settled(0.05, 0), 0);
    }

    @Test
    void mixingWeighsEachShareByMass() {
        assertArrayEquals(new double[]{0.01, 0, 0.0125}, Silt.mixed(new double[]{0.02, 0, 0}, 50, new double[]{0, 0, 0.025}, 50), 1e-12);
        assertArrayEquals(new double[]{0, 0.05}, Silt.mixed(new double[]{0.3}, 0, new double[]{0, 0.05}, 5), 1e-12);
    }
}
