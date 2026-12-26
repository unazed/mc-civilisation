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
    void grazersEatGrassFirstThenTheTroughAndTheRestOnlyTheTrough() {
        // Two cows for half a day want 4 feeds: 3 of grass, the last from the trough.
        Husbandry.Meal cows = Husbandry.eat(Husbandry.COW, 2, 0, 0.5, 1, 3, 10);
        assertEquals(3, cows.grass(), 1e-9);
        assertEquals(1, cows.fodder(), 1e-9);
        assertEquals(1, cows.fed(), 1e-9);
        // Pigs don't graze: grass is nothing to them.
        Husbandry.Meal pigs = Husbandry.eat(Husbandry.PIG, 2, 0, 0.5, 1, 100, 1);
        assertEquals(0, pigs.grass(), 1e-9);
        assertEquals(1, pigs.fodder(), 1e-9);
        assertTrue(pigs.fed() < 1);
    }

    @Test
    void goingShortShowsWithinADayAndComesBackWithFeed() {
        double fed = 1;
        for (int i = 0; i < 10; i++) fed = Husbandry.eat(Husbandry.CHICKEN, 4, 0, 0.05, fed, 0, 0).fed(); // half a day of nothing
        assertEquals("hungry", Husbandry.fedness(fed));
        for (int i = 0; i < 10; i++) fed = Husbandry.eat(Husbandry.CHICKEN, 4, 0, 0.05, fed, 0, 100).fed();
        assertEquals("well", Husbandry.fedness(fed));
    }

    @Test
    void theYoungEatHalfAndNoAnimalsEatNothing() {
        assertEquals(6, Husbandry.daily(Husbandry.COW, 1, 1), 1e-9);
        Husbandry.Meal none = Husbandry.eat(Husbandry.COW, 0, 0, 1, 0.3, 10, 10);
        assertEquals(0, none.grass() + none.fodder(), 1e-9);
        assertEquals(0.3, none.fed(), 1e-9);
    }

    @Test
    void cowsAndSheepShareATroughKeptAtTwoDaysAndFilledUnderOne() {
        java.util.Map<Husbandry.Kind, int[]> herd = new java.util.HashMap<>();
        herd.put(Husbandry.COW, new int[]{2, 0});
        herd.put(Husbandry.SHEEP, new int[]{1, 2});
        herd.put(Husbandry.PIG, new int[]{1, 0});
        java.util.List<Husbandry.Trough> ts = Husbandry.troughs(herd, java.util.Map.of("minecraft:wheat", 10.0, "minecraft:potato", 3.0));
        assertEquals(2, ts.size());
        // Two cows (8) and a sheep with two lambs (4): 12 a day of wheat, 10 held: low, with room for 14 more.
        assertEquals(12, ts.get(0).daily(), 1e-9);
        assertTrue(ts.get(0).low());
        assertEquals(14, ts.get(0).room(), 1e-9);
        // A pig's 2 a day, 3 potatoes held: not low yet, room for one.
        assertFalse(ts.get(1).low());
        assertEquals(1, ts.get(1).room(), 1e-9);
    }

    @Test
    void aCowGivesABucketADayASheepAShearingEveryOtherAndTheYoungAndPigsNothing() {
        assertEquals(3, Husbandry.gives(Husbandry.COW, 3).daily(), 1e-9);
        assertEquals("milk", Husbandry.gives(Husbandry.COW, 3).what());
        assertEquals(2, Husbandry.gives(Husbandry.SHEEP, 2).daily(), 1e-9); // two wool a shearing, every other day, two sheep
        assertEquals("eggs", Husbandry.gives(Husbandry.CHICKEN, 1).what());
        assertNull(Husbandry.gives(Husbandry.PIG, 4));
        assertNull(Husbandry.gives(Husbandry.COW, 0));
    }

    @Test
    void anAnimalNeverMilkedIsDueAndOneJustMilkedIsntTillADaysGone() {
        assertTrue(Husbandry.again(null, 5, Husbandry.MILK_EVERY));
        assertFalse(Husbandry.again(1000L, 1000 + Husbandry.MILK_EVERY - 1, Husbandry.MILK_EVERY));
        assertTrue(Husbandry.again(1000L, 1000 + Husbandry.MILK_EVERY, Husbandry.MILK_EVERY));
        assertTrue(Husbandry.again(1000L, 10, Husbandry.MILK_EVERY)); // time gone backwards
    }

    @Test
    void aKindIsBredUpToTheNumberKeptAndCulledOverItButNeverItsYoungOrItsLastPair() {
        assertFalse(Husbandry.breeds(4, 0, Husbandry.AS_IS));
        assertEquals(0, Husbandry.culled(40, 0, Husbandry.AS_IS));
        assertTrue(Husbandry.breeds(2, 1, 4));
        assertFalse(Husbandry.breeds(2, 2, 4)); // the young count
        assertFalse(Husbandry.breeds(1, 0, 4)); // no pair
        assertEquals(3, Husbandry.culled(6, 1, 4));
        assertEquals(0, Husbandry.culled(2, 3, 2)); // only its young are over: they're left
        assertEquals(0, Husbandry.culled(2, 0, 2));
        assertEquals(2, Husbandry.culled(4, 4, 2)); // down to the pair
        assertEquals(3, Husbandry.culled(3, 0, 0)); // told to keep none
    }

    @Test
    void appetiteGoesByBulk() {
        assertEquals(4, Husbandry.appetite(0.9, 1.4), 1e-9); // a cow's own
        assertEquals(1, Husbandry.appetite(0.4, 0.5), 1e-9); // a rabbit: never under one
        assertTrue(Husbandry.appetite(2, 3) > 20);
    }

    @Test
    void whatOneShareOfTheTroughKeepsIsntCountedForAnotherThatEatsTheSame() {
        Husbandry.Kind rabbit = new Husbandry.Kind("minecraft:rabbit", "minecraft:rabbit", 1, false, java.util.List.of("minecraft:carrot"));
        java.util.Map<Husbandry.Kind, int[]> herd = new java.util.HashMap<>();
        herd.put(rabbit, new int[]{2, 0});
        herd.put(Husbandry.PIG, new int[]{1, 0});
        // Five carrots: the pig's two days are four of them, and one's left for the rabbits, who eat two a day.
        java.util.List<Husbandry.Trough> ts = Husbandry.troughs(herd, java.util.Map.of("minecraft:carrot", 5.0));
        assertEquals(Husbandry.PIG.fodder(), ts.get(0).fodder());
        assertEquals(0, ts.get(0).room(), 1e-9);
        assertEquals(1, ts.get(1).held(), 1e-9);
        assertTrue(ts.get(1).low());
        assertEquals(3, ts.get(1).room(), 1e-9);
    }

    @Test
    void anAnimalIsKnownByItsEntity() {
        assertEquals(Husbandry.SHEEP, Husbandry.byEntity("minecraft:sheep"));
        assertNull(Husbandry.byEntity("minecraft:wolf"));
    }
}
