package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolsTest {
    @Test
    void noToolIsTheRateItAlwaysWas() {
        assertEquals(1.0, Tools.speed(null, Works.MINING));
    }

    @Test
    void aToolOnlyHelpsTheWorkItIsFor() {
        Tools.Held pick = Tools.fresh(Tools.COPPER_PICK);
        assertTrue(Tools.speed(pick, Works.MINING) > 1);
        assertEquals(1.0, Tools.speed(pick, Works.FARMING));
    }

    @Test
    void aToolWearsOutOverItsLifeAndNotBefore() {
        Tools.Held pick = Tools.fresh(Tools.COPPER_PICK);
        assertEquals(1.0, pick.share());
        Tools.Held half = pick.worn(Tools.COPPER_LIFE / 2);
        assertNotNull(half);
        assertEquals(0.5, half.share(), 1e-9);
        assertNull(half.worn(Tools.COPPER_LIFE / 2));
    }

    @Test
    void everyToolIsForAWorkThereIsAndBetterThanNone() {
        for (Tools.Tool t : Tools.ALL) {
            assertNotNull(Works.of(t.work().id()), t.item());
            assertTrue(t.speed() > 1 && t.life() > 0, t.item());
            assertTrue(Tools.forWork(t.work()).contains(t), t.item());
        }
    }
}
