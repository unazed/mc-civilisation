package dev.concord.sim.mining;

import dev.concord.sim.mining.Geology.Lode;
import dev.concord.sim.mining.Geology.Seam;
import dev.concord.world.Family;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiggingTest {
    private static final Family COAL = new Family("coal_measures", "concord:bituminous_coal", Map.of("concord:fireclay", 0.15),
            new double[]{4, 6}, new double[]{100, 400}, new int[]{0, 64}, List.of(), Map.of());

    @Test
    void anEmptyChunkIsWorkedByWhatsThere() {
        Map<String, Double> s = Digging.natural(Geology.lodes(List.of(), Map.of()));
        assertEquals(200 / 583.0, s.get("concord:bituminous_coal"), 1e-12);
        assertEquals(160 / 583.0, s.get("concord:hematite"), 1e-12);
        assertEquals(5 / 583.0, s.get("concord:diamond"), 1e-12);
        assertEquals(1, s.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-12);
    }

    @Test
    void aStandardDayAtTraceIsThirteenUnits() {
        List<Lode> lodes = Geology.lodes(List.of(), Map.of());
        Map<String, Double> dug = Digging.dig(lodes, Digging.natural(lodes), 8);
        assertEquals(8 * 8 * 0.2, dug.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
        assertEquals(12.8 * 200 / 583, dug.get("concord:bituminous_coal"), 1e-9);
    }

    @Test
    void aPerfectCoreGivesTwiceTheBase() {
        List<Lode> lodes = List.of(new Lode("concord:bituminous_coal", 1, 0));
        assertEquals(128, Digging.dig(lodes, Map.of("concord:bituminous_coal", 1.0), 8).get("concord:bituminous_coal"), 1e-9);
    }

    @Test
    void aMixSplitsTheWorkAndEachComesOutAtItsOwnRate() {
        List<Lode> lodes = Geology.lodes(List.of(new Seam(COAL, 1)), Map.of());
        Map<String, Double> shares = Digging.shares(Map.of("concord:bituminous_coal", 30, "concord:fireclay", 30), lodes);
        assertEquals(0.5, shares.get("concord:bituminous_coal"), 1e-12);
        assertEquals(0.5, shares.get("concord:fireclay"), 1e-12);
        assertEquals(2, shares.size());
        Map<String, Double> dug = Digging.dig(lodes, shares, 10);
        assertEquals(8 * 10 * 0.5 * 2.0, dug.get("concord:bituminous_coal"), 1e-9);
        assertEquals(8 * 10 * 0.5 * (0.2 + 1.8 * 0.15), dug.get("concord:fireclay"), 1e-9);
        assertTrue(!dug.containsKey("concord:hematite"));
    }

    @Test
    void aMixOfNothingThereFallsBackToWhatsThere() {
        List<Lode> lodes = Geology.lodes(List.of(), Map.of());
        assertEquals(Digging.natural(lodes), Digging.shares(Map.of("concord:fireclay", 100), lodes));
        assertEquals(Digging.natural(lodes), Digging.shares(Map.of(), lodes));
    }

    @Test
    void aMixWithEveryShareAtNothingDigsNothing() {
        List<Lode> lodes = Geology.lodes(List.of(), Map.of());
        assertTrue(Digging.shares(Map.of("concord:bituminous_coal", 0, "concord:hematite", 0), lodes).isEmpty());
        assertTrue(Digging.dig(lodes, Digging.shares(Map.of("concord:hematite", 0), lodes), 8).isEmpty());
        assertEquals(0, Digging.crew(100, lodes, Digging.shares(Map.of("concord:hematite", 0), lodes), 8));
        // Zeros beside a share still dig only that one.
        assertEquals(Map.of("concord:hematite", 1.0), Digging.shares(Map.of("concord:hematite", 10, "concord:bituminous_coal", 0), lodes));
    }

    @Test
    void aMinedOutMineralsShareGoesToTheRest() {
        List<Lode> lodes = List.of(new Lode("concord:bituminous_coal", 1, 0), new Lode("concord:fireclay", 0.15, 1e9).less(0));
        Map<String, Double> shares = Digging.shares(Map.of("concord:bituminous_coal", 50, "concord:fireclay", 50), lodes);
        assertEquals(1.0, shares.get("concord:bituminous_coal"), 1e-12);
        assertEquals(1, shares.size());
        assertTrue(!Digging.natural(lodes).containsKey("concord:fireclay"));
    }

    @Test
    void neverMoreThanIsThere() {
        Lode clay = new Lode("concord:fireclay", 0.15, 0).less(0.15 * 87_500 - 3);
        assertEquals(3, clay.left(), 1e-6);
        Map<String, Double> dug = Digging.dig(List.of(clay), Map.of("concord:fireclay", 1.0), 100);
        assertEquals(3, dug.get("concord:fireclay"), 1e-6);
    }

    @Test
    void noHoursNoOre() {
        List<Lode> lodes = Geology.lodes(List.of(), Map.of());
        assertTrue(Digging.dig(lodes, Digging.natural(lodes), 0).isEmpty());
        assertTrue(Digging.dig(lodes, Digging.natural(lodes), -1).isEmpty());
        assertTrue(Digging.dig(lodes, Map.of(), 8).isEmpty());
    }
}
