package dev.concord.world;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DepositFieldTest {
    private static Family iron() {
        return new Family("banded_iron", "concord:hematite", Map.of(), new double[]{4, 6}, new double[]{100, 400},
                new int[]{16, 64}, List.of(), Map.of());
    }

    @Test
    void sameSeedSameDeposits() {
        Family f = iron();
        DepositField a = new DepositField(123, BiomeProbe.NONE), b = new DepositField(123, BiomeProbe.NONE);
        for (int x = -40; x < 40; x += 7) {
            for (int z = -40; z < 40; z += 7) assertEquals(a.abundance(f, x, z), b.abundance(f, x, z), 1e-12);
        }
    }

    @Test
    void countsStayInTheDensityRange() {
        Family f = iron();
        DepositField field = new DepositField(42, BiomeProbe.NONE);
        int total = 0, regions = 0;
        for (int rx = 0; rx < 20; rx++) {
            for (int rz = 0; rz < 20; rz++) {
                int n = field.deposits(f, rx, rz).size();
                assertTrue(n >= 4 && n <= 6, "region had " + n);
                total += n;
                regions++;
            }
        }
        double avg = total / (double) regions;
        assertTrue(avg > 4.5 && avg < 5.5, "average " + avg);
    }

    @Test
    void richCoreFadingToNothing() {
        Family f = iron();
        DepositField field = new DepositField(7, BiomeProbe.NONE);
        DepositField.Deposit d = field.deposits(f, 0, 0).get(0);
        double centre = d.at(d.cx(), d.cz());
        assertTrue(centre >= 0.8 && centre <= 1, "centre " + centre);
        double far = d.at(d.cx() + d.a() * 3, d.cz() + d.a() * 3);
        assertEquals(0, far, 1e-12);
        // Abundance is always a fraction.
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z < 64; z++) {
                double v = field.abundance(f, x, z);
                assertTrue(v >= 0 && v <= 1);
            }
        }
    }

    @Test
    void onlyBiomesAreRespected() {
        Family bog = new Family("bog_iron", "concord:limonite", Map.of(), new double[]{3, 4}, new double[]{10, 40},
                new int[]{0, 8}, List.of("c:is_swamp"), Map.of());
        assertTrue(new DepositField(1, BiomeProbe.NONE).deposits(bog, 0, 0).isEmpty());
        assertTrue(new DepositField(1, (x, z) -> Set.of("c:is_swamp")).deposits(bog, 0, 0).size() >= 3);
    }

    @Test
    void biomeWeights() {
        Family f = new Family("evaporites", "concord:halite", Map.of(), new double[]{1, 1}, new double[]{50, 50},
                new int[]{0, 24}, List.of(), Map.of("c:is_desert", 3.0, "c:is_wet", 0.3));
        assertEquals(3, f.weight(Set.of("c:is_desert")), 1e-9);
        assertEquals(0.3, f.weight(Set.of("c:is_wet")), 1e-9);
        assertEquals(1, f.weight(Set.of()), 1e-9);
    }

    @Test
    void everyShapeStaysWithinReachOfItsRegion() {
        for (Family.Shape shape : Family.Shape.values()) {
            Family f = new Family("t_" + shape, "x", Map.of(), new double[]{6, 6}, new double[]{400, 400},
                    new int[]{0, 64}, List.of(), Map.of(), shape, List.of());
            for (DepositField.Deposit d : new DepositField(9, BiomeProbe.NONE).deposits(f, 0, 0)) {
                assertTrue(d.reach() <= DepositField.REGION, shape + " reach " + d.reach());
                double c = d.at(d.cx(), d.cz());
                // Blobs and sheets are rich at the centre (belts and veins bend away from it).
                if (shape == Family.Shape.BLOB || shape == Family.Shape.SHEET) assertTrue(c >= 0.6, shape + " centre " + c);
            }
        }
    }

    @Test
    void followedBiomesBoundTheDeposit() {
        // Rivers along x = 0..2 (chunks): a placer deposit can only be there or right beside.
        BiomeProbe river = (x, z) -> Math.floorDiv(x, 16) >= 0 && Math.floorDiv(x, 16) <= 2 ? Set.of("minecraft:is_river") : Set.of();
        Family f = new Family("placers", "x", Map.of(), new double[]{5, 5}, new double[]{60, 60},
                new int[]{0, 4}, List.of("minecraft:is_river"), Map.of(), Family.Shape.BLOB, List.of("minecraft:is_river"));
        DepositField field = new DepositField(3, river);
        boolean any = false;
        for (int x = -10; x < 14; x++) {
            for (int z = -20; z < 84; z++) {
                double a = field.abundance(f, x, z);
                if (x < -1 || x > 3) assertTrue(a == 0, "off the river at " + x);
                any |= a > 0;
            }
        }
        assertTrue(any);
    }

    @Test
    void readsDataFiles() {
        Object o = Json.parse("{\"main\": \"concord:limonite\", \"companions\": {\"concord:peat\": 0.5}, "
                + "\"density\": [0, 4], \"size\": [10, 40], \"depth\": [0, 8], \"only\": [\"c:is_swamp\"]}");
        @SuppressWarnings("unchecked")
        Family f = Family.fromJson("bog_iron", (Map<String, Object>) o);
        assertEquals("concord:limonite", f.main());
        assertEquals(0.5, f.companions().get("concord:peat"), 1e-9);
        assertEquals(40, f.size()[1], 1e-9);
        assertEquals(List.of("c:is_swamp"), f.only());
    }
}
