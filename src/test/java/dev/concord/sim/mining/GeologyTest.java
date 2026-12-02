package dev.concord.sim.mining;

import dev.concord.sim.mining.Geology.Lode;
import dev.concord.sim.mining.Geology.Seam;
import dev.concord.world.Family;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeologyTest {
    private static Family family(String id, String main, Map<String, Double> companions) {
        return new Family(id, main, companions, new double[]{4, 6}, new double[]{100, 400}, new int[]{0, 64}, List.of(), Map.of());
    }

    private static final Family COAL = family("coal_measures", "concord:bituminous_coal", Map.of("concord:fireclay", 0.15, "concord:siderite", 0.1));
    private static final Family IRON = family("banded_iron", "concord:hematite", Map.of("concord:magnetite", 0.3));
    private static final Family LATERITE = family("laterite", "concord:bauxite", Map.of("concord:hematite", 0.2));

    private static Lode lode(List<Lode> lodes, String mineral) {
        return lodes.stream().filter(l -> l.mineral().equals(mineral)).findFirst().orElse(null);
    }

    @Test
    void anEmptyChunkHasTheVanillaOresAtTrace() {
        List<Lode> lodes = Geology.lodes(List.of(), Map.of());
        assertEquals(8, lodes.size());
        assertEquals("concord:bituminous_coal", lodes.get(0).mineral());
        assertEquals(200, lode(lodes, "concord:bituminous_coal").left(), 1e-9);
        assertEquals(160, lode(lodes, "concord:hematite").left(), 1e-9);
        assertEquals(100, lode(lodes, "concord:malachite").left(), 1e-9);
        assertEquals(5, lode(lodes, "concord:diamond").left(), 1e-9);
        for (Lode l : lodes) {
            assertEquals(0, l.now(), 1e-12);
            assertEquals(0.2, l.rate(), 1e-12);
            assertEquals(Double.POSITIVE_INFINITY, l.available(), 0);
        }
    }

    @Test
    void aPerfectIronCoreHoldsSeventyThousandAtTwiceTheRate() {
        Lode iron = lode(Geology.lodes(List.of(new Seam(IRON, 1)), Map.of()), "concord:hematite");
        assertEquals(70_000, iron.left(), 1e-6);
        assertEquals(1, iron.now(), 1e-12);
        assertEquals(2.0, iron.rate(), 1e-12);
    }

    @Test
    void companionsAreTheFamilyTimesTheirRatio() {
        List<Lode> lodes = Geology.lodes(List.of(new Seam(COAL, 0.8)), Map.of());
        assertEquals(0.8, lode(lodes, "concord:bituminous_coal").abundance(), 1e-12);
        assertEquals(0.12, lode(lodes, "concord:fireclay").abundance(), 1e-12);
        assertEquals(0.08, lode(lodes, "concord:siderite").abundance(), 1e-12);
        // Coal: 200 + 0.8 × (87,500 − 200); fireclay has no trace: 0.12 × 87,500.
        assertEquals(200 + 0.8 * 87_300, lode(lodes, "concord:bituminous_coal").start(), 1e-6);
        assertEquals(0.12 * 87_500, lode(lodes, "concord:fireclay").start(), 1e-6);
        assertEquals(0.2 + 1.8 * 0.12, lode(lodes, "concord:fireclay").rate(), 1e-12);
    }

    @Test
    void theRichestFamilyCountsWhereTheyShareAMineral() {
        List<Lode> lodes = Geology.lodes(List.of(new Seam(LATERITE, 1), new Seam(IRON, 0.5)), Map.of());
        assertEquals(0.5, lode(lodes, "concord:hematite").abundance(), 1e-12);
        lodes = Geology.lodes(List.of(new Seam(LATERITE, 1), new Seam(IRON, 0.1)), Map.of());
        assertEquals(0.2, lode(lodes, "concord:hematite").abundance(), 1e-12);
    }

    @Test
    void aFamilyThatIsntThereAddsNothing() {
        List<Lode> lodes = Geology.lodes(List.of(new Seam(COAL, 0)), Map.of());
        assertEquals(8, lodes.size());
        assertEquals(null, lode(lodes, "concord:fireclay"));
    }

    @Test
    void takingLowersWhatsLeftAndTheRate() {
        Lode iron = new Lode("concord:hematite", 1, 0).less(34_920);
        assertEquals(35_080, iron.left(), 1e-6);
        assertEquals(0.5, iron.now(), 1e-9);
        assertEquals(1.1, iron.rate(), 1e-9);
    }

    @Test
    void aFundamentalMineralStopsAtItsTrace() {
        Lode iron = new Lode("concord:hematite", 0.5, 0).less(1e9);
        assertEquals(160, iron.left(), 1e-9);
        assertEquals(0.2, iron.rate(), 1e-12);
        assertEquals(Double.POSITIVE_INFINITY, iron.available(), 0);
        // What's taken stops counting there, so it can't run away.
        assertEquals(iron.start() - 160, iron.taken(), 1e-6);
        assertEquals(iron.taken(), iron.less(500).taken(), 1e-6);
    }

    @Test
    void anAddedMineralRunsOut() {
        Lode clay = new Lode("concord:fireclay", 0.1, 0);
        assertEquals(8_750, clay.available(), 1e-6);
        Lode gone = clay.less(9_000);
        assertEquals(0, gone.left(), 1e-9);
        assertEquals(0, gone.available(), 1e-9);
        assertEquals(8_750, gone.taken(), 1e-6);
        // Mined out, it's no longer one of the chunk's minerals.
        List<Lode> lodes = Geology.lodes(List.of(new Seam(COAL, 2 / 3.0)), Map.of("concord:fireclay", 9_000.0));
        assertEquals(null, lode(lodes, "concord:fireclay"));
        assertTrue(lode(lodes, "concord:siderite") != null);
    }

    @Test
    void takenIsReadFromTheChunk() {
        List<Lode> lodes = Geology.lodes(List.of(new Seam(IRON, 1)), Map.of("concord:hematite", 20_000.0));
        assertEquals(50_000, lode(lodes, "concord:hematite").left(), 1e-6);
        assertEquals("concord:hematite", lodes.get(0).mineral());
    }

    @Test
    void negativeTakingDoesNothing() {
        Lode iron = new Lode("concord:hematite", 1, 100);
        assertEquals(100, iron.less(-50).taken(), 1e-12);
    }

    @Test
    void readingsFollowTheScale() {
        assertEquals(Reading.TRACE, Reading.of(0));
        assertEquals(Reading.LITTLE, Reading.of(0.01));
        assertEquals(Reading.LITTLE, Reading.of(0.15));
        assertEquals(Reading.SOME, Reading.of(0.16));
        assertEquals(Reading.MODERATE, Reading.of(0.35));
        assertEquals(Reading.PLENTY, Reading.of(0.60));
        assertEquals(Reading.PLENTY, Reading.of(0.84));
        assertEquals(Reading.ABUNDANT, Reading.of(0.85));
        assertEquals(Reading.ABUNDANT, Reading.of(1));
    }

    @Test
    void aSurveyKeepsWhatWasSeen() {
        List<Lode> lodes = Geology.lodes(List.of(new Seam(IRON, 1)), Map.of("concord:hematite", 34_920.0));
        Survey s = Survey.of(1234, lodes);
        assertEquals(1234, s.time());
        assertEquals(Reading.MODERATE, s.reading("concord:hematite"));
        assertEquals(Reading.SOME, s.reading("concord:magnetite"));
        assertEquals(Reading.TRACE, s.reading("concord:bituminous_coal"));
        assertEquals(Reading.TRACE, s.reading("concord:nothing"));
    }
}
