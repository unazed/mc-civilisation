package dev.concord.sim.mining;

import dev.concord.sim.mining.Geology.Lode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrewTest {
    private static final List<Lode> CORE = List.of(new Lode("concord:bituminous_coal", 1, 0), new Lode("concord:lignite", 0.4, 0));

    @Test
    void aDayIsEachMineralAtItsRate() {
        Map<String, Double> shares = Map.of("concord:bituminous_coal", 0.5, "concord:lignite", 0.5);
        Map<String, Double> day = Digging.day(CORE, shares, 8);
        assertEquals(8 * 8 * 0.5 * 2.0, day.get("concord:bituminous_coal"), 1e-9);
        assertEquals(8 * 8 * 0.5 * (0.2 + 1.8 * 0.4), day.get("concord:lignite"), 1e-9);
        assertEquals(64 + 29.44, Digging.total(CORE, shares, 8), 1e-9);
    }

    @Test
    void theCrewIsTheTargetOverOneDayRoundedUp() {
        Map<String, Double> shares = Map.of("concord:bituminous_coal", 1.0);
        assertEquals(1, Digging.crew(128, CORE, shares, 8));
        assertEquals(2, Digging.crew(129, CORE, shares, 8));
        assertEquals(1, Digging.crew(1, CORE, shares, 8));
        assertEquals(3, Digging.crew(300, CORE, shares, 8));
    }

    @Test
    void noTargetOrNothingToDigWantsNobody() {
        assertEquals(0, Digging.crew(0, CORE, Map.of("concord:bituminous_coal", 1.0), 8));
        assertEquals(0, Digging.crew(100, CORE, Map.of(), 8));
        assertEquals(0, Digging.crew(100, List.of(), Map.of("concord:bituminous_coal", 1.0), 8));
    }

    @Test
    void aDepletingChunkWantsMoreForTheSameTarget() {
        Map<String, Double> shares = Map.of("concord:hematite", 1.0);
        Lode fresh = new Lode("concord:hematite", 1, 0);
        Lode worked = fresh.less(fresh.start() / 2);
        assertEquals(1, Digging.crew(100, List.of(fresh), shares, 8));
        assertTrue(Digging.crew(100, List.of(worked), shares, 8) > 1);
    }

    @Test
    void aMixStartsFromTheNaturalSharesInSteps() {
        Map<String, Integer> mix = Digging.asMix(Map.of("a", 0.62, "b", 0.31, "c", 0.07), 10);
        assertEquals(70, (int) mix.get("a"));
        assertEquals(30, (int) mix.get("b"));
        assertTrue(!mix.containsKey("c"));
        assertEquals(100, mix.values().stream().mapToInt(Integer::intValue).sum());
        assertTrue(Digging.asMix(Map.of(), 10).isEmpty());
        assertEquals(Map.of("a", 100), Digging.asMix(Map.of("a", 1.0), 10));
    }
}
