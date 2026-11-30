package dev.concord.sim.forecast;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The stockpiles' room, as Haul judges it: each item's spare space, then free containers, each claimed by one item. */
class StoreTest {
    private static Run.Store store() {
        Map<String, Long> stock = new LinkedHashMap<>(Map.of("a", 7L));
        return new Run.Store(new Scenario.Store(stock, Map.of("a", 3L), List.of(Map.of("a", 10L, "b", 5L), Map.of("a", 10L))));
    }

    private static List<Scenario.Drop> drops(Object... kv) {
        List<Scenario.Drop> out = new java.util.ArrayList<>();
        for (int i = 0; i < kv.length; i += 2) out.add(new Scenario.Drop((String) kv[i], (Integer) kv[i + 1]));
        return out;
    }

    @Test
    void withoutRoomKnownEverythingFits() {
        Run.Store s = new Run.Store(new Scenario.Store(new LinkedHashMap<>(), null, null));
        assertTrue(s.fits(drops("a", 1_000_000)));
    }

    @Test
    void spareRoomThenFreeContainers() {
        Run.Store s = store();
        assertTrue(s.fits(drops("a", 3)));
        assertTrue(s.fits(drops("a", 23)));
        assertFalse(s.fits(drops("a", 24)));
        assertFalse(s.fits(drops("a", 3, "b", 6))); // b only fits the first container, which holds 5 of it
        assertTrue(s.fits(drops("a", 2, "a", 1, "b", 5)));
    }

    @Test
    void storingClaimsContainersAndTakingFreesRoom() {
        Run.Store s = store();
        s.add("a", 5);
        assertEquals(12, s.count("a"));
        assertEquals(1, s.free.size());
        assertEquals(8L, (long) s.spare.get("a"));
        assertEquals(4, s.take("a", 4));
        assertEquals(12L, (long) s.spare.get("a"));
        assertEquals(8, s.take("a", 100));
        assertEquals(0, s.count("a"));
    }
}
