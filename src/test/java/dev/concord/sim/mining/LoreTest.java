package dev.concord.sim.mining;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoreTest {
    @Test
    void aMineralIsBegunOnce() {
        Map<String, Double> p = new HashMap<>();
        assertTrue(Lore.begin(p, "a"));
        p.put("a", 10.0);
        assertTrue(!Lore.begin(p, "a"));
        assertEquals(10.0, p.get("a"), 0);
        assertEquals(-1, Lore.fraction(p, "b"), 0);
        assertEquals(0.4, Lore.fraction(p, "a"), 1e-12);
        assertTrue(!Lore.known(p, "a"));
        assertTrue(!Lore.known(p, "b"));
    }

    @Test
    void pointsAreSharedBetweenTheMineralsInHand() {
        Map<String, Double> p = new HashMap<>(Map.of("a", 0.0, "b", 5.0));
        assertTrue(Lore.study(p, 10).isEmpty());
        assertEquals(5, p.get("a"), 1e-9);
        assertEquals(10, p.get("b"), 1e-9);
    }

    @Test
    void whatOneDoesntNeedGoesToTheRest() {
        Map<String, Double> p = new HashMap<>(Map.of("a", 0.0, "b", 20.0));
        assertEquals(List.of("b"), Lore.study(p, 20));
        assertEquals(Lore.COST, p.get("b"), 1e-9);
        assertEquals(15, p.get("a"), 1e-9);
        assertTrue(Lore.known(p, "b"));
        assertEquals(1, Lore.fraction(p, "b"), 1e-12);
    }

    @Test
    void aReadMineralTakesNoMore() {
        Map<String, Double> p = new HashMap<>(Map.of("a", Lore.COST));
        assertTrue(Lore.study(p, 100).isEmpty());
        assertEquals(Lore.COST, p.get("a"), 0);
        assertTrue(Lore.study(new HashMap<>(), 100).isEmpty());
    }

    @Test
    void everythingCanFinishAtOnce() {
        Map<String, Double> p = new HashMap<>(Map.of("b", 0.0, "a", 0.0));
        assertEquals(List.of("a", "b"), Lore.study(p, 1000));
        assertTrue(Lore.study(p, 0).isEmpty());
        assertTrue(Lore.study(p, -5).isEmpty());
    }

    @Test
    void lettersComeFromTheStart() {
        assertEquals(0, Lore.readable("Hematite", -1));
        assertEquals(0, Lore.readable("Hematite", 0));
        assertEquals(0, Lore.readable("Hematite", 0.1));
        assertEquals(1, Lore.readable("Hematite", 0.125));
        assertEquals(4, Lore.readable("Hematite", 0.5));
        assertEquals(7, Lore.readable("Hematite", 0.99));
        assertEquals(8, Lore.readable("Hematite", 1));
    }

    @Test
    void rawComesFreeWithTheFirstLetterOfTheOre() {
        assertEquals(0, Lore.readable("Raw Hematite", 0.1));
        assertEquals(5, Lore.readable("Raw Hematite", 0.125));
        assertEquals(8, Lore.readable("Raw Hematite", 0.5));
        assertEquals(12, Lore.readable("Raw Hematite", 1));
    }

    @Test
    void aSpaceGoesWithTheLetterBeforeIt() {
        // 14 letters; 10 of them is "Bituminous" and the space after it.
        assertEquals(11, Lore.readable("Bituminous Coal", 10 / 14.0));
        assertEquals(12, Lore.readable("Bituminous Coal", 11 / 14.0));
        assertEquals(15, Lore.readable("Bituminous Coal", 1));
        assertEquals(0, Lore.readable("", 0.5));
    }
}
