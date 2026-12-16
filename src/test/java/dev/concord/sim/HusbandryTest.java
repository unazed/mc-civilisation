package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class HusbandryTest {
    /** Flat ground with a fence round x, z from -r to r (the fence on the ring r + 1), less the holes given as "x,z". */
    private static Husbandry.World fenced(int r, String... holes) {
        Set<String> open = new HashSet<>(Set.of(holes));
        return (x, y, z) -> {
            boolean ring = Math.max(Math.abs(x), Math.abs(z)) == r + 1;
            return ring && !open.contains(x + "," + z) ? Husbandry.FENCE : 0;
        };
    }

    @Test
    void aFencedFieldIsAPenOfItsGround() {
        Husbandry.Pen pen = Husbandry.scan(fenced(3));
        assertTrue(pen.enclosed());
        assertEquals(49, pen.ground().size());
        assertTrue(pen.gaps().isEmpty());
    }

    @Test
    void aHoleInTheFenceIsAGapAndThePenIsOpen() {
        Husbandry.Pen pen = Husbandry.scan(fenced(3, "4,1"));
        assertTrue(pen.open());
        assertFalse(pen.enclosed());
        assertEquals(1, pen.gaps().size());
        assertArrayEquals(new int[]{4, 0, 1}, pen.gaps().get(0));
    }

    @Test
    void twoHolesAreTwoGaps() {
        Husbandry.Pen pen = Husbandry.scan(fenced(3, "4,1", "-2,-4"));
        assertTrue(pen.open());
        assertEquals(2, pen.gaps().size());
    }

    @Test
    void aNarrowPenWithAHoleShowsTheHoleNotItself() {
        // A lane one wide along x from -5 to 5, fenced each side and at its ends, the east end open.
        Husbandry.World w = (x, y, z) -> {
            if (x > 6) return 0; // open country past the lane
            if (z == 0 && x >= -5 && x <= 6) return 0; // the lane, and the hole at 6
            return Math.abs(z) <= 1 && x >= -6 && x <= 6 ? Husbandry.FENCE : 0;
        };
        Husbandry.Pen pen = Husbandry.scan(w);
        assertTrue(pen.open());
        assertEquals(1, pen.gaps().size());
        assertEquals(6, pen.gaps().get(0)[0]);
    }

    @Test
    void openCountryIsOpenWithNoGapToShow() {
        Husbandry.Pen pen = Husbandry.scan((x, y, z) -> 0);
        assertTrue(pen.open());
        assertTrue(pen.gaps().isEmpty());
        assertTrue(pen.ground().isEmpty());
    }

    @Test
    void aStepUpIsWalkedAndARiseOfTwoIsNot() {
        // Ground a block higher east of x = 2: the world says where the feet go, or that it's in the way.
        Husbandry.World stepped = (x, y, z) -> Math.max(Math.abs(x), Math.abs(z)) > 4 ? Husbandry.FENCE : x >= 2 ? 1 : 0;
        assertEquals(81, Husbandry.scan(stepped).ground().size());
        Husbandry.World cliff = (x, y, z) -> Math.max(Math.abs(x), Math.abs(z)) > 4 ? Husbandry.FENCE : x >= 2 ? Husbandry.BLOCKED : 0;
        Husbandry.Pen pen = Husbandry.scan(cliff);
        assertTrue(pen.enclosed());
        assertEquals(54, pen.ground().size());
    }

    @Test
    void nowhereToStandInFrontIsNoPen() {
        Husbandry.Pen pen = Husbandry.scan((x, y, z) -> Husbandry.BLOCKED);
        assertFalse(pen.enclosed());
        assertFalse(pen.open());
    }

    @Test
    void anAnimalIsKnownByItsEntity() {
        assertEquals(Husbandry.SHEEP, Husbandry.byEntity("minecraft:sheep"));
        assertNull(Husbandry.byEntity("minecraft:wolf"));
    }
}
