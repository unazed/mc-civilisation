package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaftTest {
    @Test
    void aPipeIsInTheShaftUnderTheHeadAndDownToItsBottom() {
        assertTrue(Shaft.in(60, 64, 50));
        assertTrue(Shaft.in(50, 64, 50));
        assertFalse(Shaft.in(49, 64, 50));
        assertFalse(Shaft.in(64, 64, 50));
    }

    @Test
    void aWetPipeStaysWetUntilTheWaterIsAtItsFloorAndADryOneJoinsAQuarterOverIt() {
        // The water at 60.1: a pipe at 60 that was wet stays so; one that was dry waits for 60.25.
        assertFalse(Shaft.dry(true, 60, 60.1));
        assertTrue(Shaft.dry(false, 60, 60.1));
        assertFalse(Shaft.dry(false, 60, 60.25));
        assertTrue(Shaft.dry(true, 60, 60.0));
        // Each matches what the game watches for between builds.
        assertTrue(Shaft.leaves(60, 60.0));
        assertFalse(Shaft.leaves(60, 60.1));
        assertTrue(Shaft.reached(60, 60.25));
        assertFalse(Shaft.reached(60, 60.2));
    }

    @Test
    void drawnWaterStandsLowerAndComesBackUpATenthAMetreASecond() {
        // 10 kg over a second against 9806.65 Pa a kg/s (a metre of water a kg/s): 10 m.
        assertEquals(10, Shaft.pulled(10, 9806.65, 1000), 1e-9);
        assertEquals(0, Shaft.pulled(-1, 9806.65, 1000), 0);
        assertEquals(0.4, Shaft.rise(0.5), 1e-12);
        assertEquals(0, Shaft.rise(0.1), 0);
        assertEquals(0, Shaft.rise(0.05), 0);
    }

    @Test
    void wellsOnAChunkShareItsGround() {
        assertEquals(1, Shaft.sharing(null, "a"));
        assertEquals(2, Shaft.sharing(Set.of("a", "b"), "a"));
        assertEquals(3, Shaft.sharing(Set.of("a", "b"), "c"));
    }
}
