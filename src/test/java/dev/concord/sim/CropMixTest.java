package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CropMixTest {
    private static Map<String, Integer> fill(Map<String, Integer> targets, Set<String> seeds, int plots) {
        Map<String, Integer> counts = new HashMap<>();
        Random r = new Random(42);
        for (int i = 0; i < plots; i++) {
            String c = CropMix.choose(targets, counts, plots, seeds, r);
            if (c != null) counts.merge(c, 1, Integer::sum);
        }
        return counts;
    }

    @Test
    void fillsTowardTheMix() {
        Map<String, Integer> c = fill(Map.of("wheat", 30, "carrot", 50, "beetroot", 20), Set.of("wheat", "carrot", "beetroot"), 100);
        assertTrue(Math.abs(c.get("wheat") - 30) <= 2, "wheat " + c);
        assertTrue(Math.abs(c.get("carrot") - 50) <= 2, "carrot " + c);
        assertTrue(Math.abs(c.get("beetroot") - 20) <= 2, "beetroot " + c);
    }

    @Test
    void missingSeedsAreCoveredByTheOthers() {
        Map<String, Integer> c = fill(Map.of("wheat", 30, "carrot", 50, "beetroot", 20), Set.of("wheat", "carrot"), 100);
        assertEquals(100, c.get("wheat") + c.get("carrot"));
        assertTrue(!c.containsKey("beetroot"));
    }

    @Test
    void zeroPercentIsNeverPlanted() {
        Map<String, Integer> c = fill(Map.of("wheat", 100, "potato", 0), Set.of("potato"), 10);
        assertTrue(c.isEmpty());
        assertEquals(null, CropMix.choose(Map.of(), Map.of(), 10, Set.of("wheat"), new Random(1)));
    }

    @Test
    void scattersRatherThanStripes() {
        // Planting one plot at a time, the same crop shouldn't come up 10 times running.
        Map<String, Integer> counts = new HashMap<>();
        Random r = new Random(7);
        int run = 0, longest = 0;
        String last = null;
        for (int i = 0; i < 100; i++) {
            String c = CropMix.choose(Map.of("wheat", 50, "carrot", 50), counts, 100, Set.of("wheat", "carrot"), r);
            counts.merge(c, 1, Integer::sum);
            run = c.equals(last) ? run + 1 : 1;
            longest = Math.max(longest, run);
            last = c;
        }
        assertTrue(longest < 10, "longest run " + longest);
    }
}
