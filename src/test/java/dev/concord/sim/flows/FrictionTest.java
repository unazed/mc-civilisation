package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrictionTest {
    @Test
    void laminarIsSixtyFourOverRe() {
        assertEquals(64 / 1000.0, Friction.factor(1000, 0), 1e-12);
    }

    @Test
    void turbulentMatchesTheMoodyChart() {
        // A smooth pipe at Re 100 000 is about 0.018; a rough one (1%) about 0.038.
        assertEquals(0.018, Friction.factor(1e5, 0), 0.0005);
        assertEquals(0.038, Friction.factor(1e5, 0.01), 0.001);
    }

    @Test
    void theTransitionBlendsWithoutAJump() {
        double low = Friction.factor(Friction.LAMINAR, 1e-4), high = Friction.factor(Friction.TURBULENT, 1e-4);
        double mid = Friction.factor(3000, 1e-4);
        assertTrue(mid <= Math.max(low, high) + 1e-9 && mid >= Math.min(low, high) - 1e-9);
    }
}
