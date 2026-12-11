package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SiltTest {
    @Test
    void tailingsLeftToStandComeClear() {
        assertEquals(0.05 / Math.E, Silt.settled(0.05, Silt.SETTLES), 1e-12);
        assertTrue(Silt.settled(0.05, 300) < Silt.CLEAR);
        assertEquals(0.05, Silt.settled(0.05, 0), 0);
    }
}
