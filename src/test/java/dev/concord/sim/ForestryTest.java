package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForestryTest {
    @Test
    void standsAreEveryThirdBlockFromTheLodgeEitherSide() {
        assertTrue(Forestry.isStand(10, 10, 10, 10));
        assertTrue(Forestry.isStand(10, 10, 13, 7));
        assertTrue(Forestry.isStand(10, 10, -2, 1));
        assertFalse(Forestry.isStand(10, 10, 11, 10));
        assertFalse(Forestry.isStand(10, 10, 13, 8));
    }

    @Test
    void aForesterLooksAfterTwoDozenStands() {
        assertEquals(0, Forestry.wanted(0));
        assertEquals(1, Forestry.wanted(1));
        assertEquals(1, Forestry.wanted(24));
        assertEquals(2, Forestry.wanted(25));
    }

    @Test
    void conifersDontCoppice() {
        assertFalse(Forestry.byKey("spruce").coppices());
        assertTrue(Forestry.byKey("oak").coppices());
        assertFalse(Forestry.stools().contains("spruce"));
        assertEquals("birch", Forestry.bySapling("minecraft:birch_sapling").key());
        assertEquals("cherry", Forestry.byLog("minecraft:cherry_log").key());
        assertNull(Forestry.bySapling("minecraft:dark_oak_sapling"));
    }

    @Test
    void aStoolComesRoundTwiceAsFastAsASaplingGrows() {
        assertEquals(2, Forestry.saplingTicks() / Forestry.stoolTicks(0), 1e-9);
        assertEquals(0, Forestry.stoolTicks(Forestry.READY), 1e-9);
        // A cut is a little quicker than felling a whole tree.
        assertTrue(Forestry.cutTicks() < Forestry.fellTicks(5));
    }
}
