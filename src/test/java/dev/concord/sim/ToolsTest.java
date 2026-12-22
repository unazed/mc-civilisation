package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolsTest {
    private static Tools.Held pick(double digs, double uses, double used) {
        return Tools.taken("a:pick", Works.MINING, digs, uses, used);
    }

    @Test
    void noToolIsTheRateItAlwaysWas() {
        assertEquals(1.0, Tools.speed(null, Works.MINING));
    }

    @Test
    void aToolOnlyHelpsTheWorkItIsFor() {
        Tools.Held pick = pick(5, 190, 0);
        assertEquals(1.25, Tools.speed(pick, Works.MINING), 1e-9);
        assertEquals(1.0, Tools.speed(pick, Works.FARMING));
    }

    @Test
    void aBetterMaterialIsQuickerAndAnyToolBeatsNone() {
        assertTrue(pick(2, 59, 0).speed() > 1);
        assertTrue(pick(6, 250, 0).speed() > pick(4, 131, 0).speed());
    }

    @Test
    void aToolWearsOutOverItsLifeAndNotBefore() {
        Tools.Held pick = pick(5, 190, 0);
        assertEquals(1.0, pick.share());
        Tools.Held half = pick.worn(pick.life() / 2);
        assertNotNull(half);
        assertEquals(0.5, half.share(), 1e-9);
        assertNull(half.worn(pick.life() / 2));
    }

    @Test
    void aUsedToolIsTakenUpWithWhatIsLeftInIt() {
        assertEquals(0.5, pick(5, 190, 95).share(), 1e-9);
    }
}
