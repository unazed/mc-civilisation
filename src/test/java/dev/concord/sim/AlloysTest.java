package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class AlloysTest {
    private static double of(Map<String, Double> cast, String ingot) {
        return cast.getOrDefault(ingot, 0.0);
    }

    private static double sum(Map<String, Double> m) {
        return m.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    @Test
    void copperAloneIsCopper() {
        Map<String, Double> cast = Alloys.cast(Map.of(Alloys.COPPER, 8.0));
        assertEquals(8, of(cast, "minecraft:copper_ingot"), 1e-9);
        assertEquals(1, cast.size());
    }

    @Test
    void theRightMixIsAllBronze() {
        Map<String, Double> cast = Alloys.cast(Map.of(Alloys.COPPER, 7.0, Alloys.TIN, 1.0));
        assertEquals(8, of(cast, "concord:bronze_ingot"), 1e-9);
        assertEquals(1, cast.size());
    }

    @Test
    void tooLittleTinLeavesCopperOver() {
        Map<String, Double> cast = Alloys.cast(Map.of(Alloys.COPPER, 10.0, Alloys.TIN, 0.5));
        assertEquals(4, of(cast, "concord:bronze_ingot"), 1e-9);
        assertEquals(6.5, of(cast, "minecraft:copper_ingot"), 1e-9);
        assertFalse(cast.containsKey("concord:tin_ingot"));
    }

    @Test
    void tooMuchTinLeavesTinOver() {
        Map<String, Double> cast = Alloys.cast(Map.of(Alloys.COPPER, 7.0, Alloys.TIN, 3.0));
        assertEquals(8, of(cast, "concord:bronze_ingot"), 1e-9);
        assertEquals(2, of(cast, "concord:tin_ingot"), 1e-9);
    }

    @Test
    void nothingIsLost() {
        for (double tin : new double[]{0, 0.3, 1, 2.5, 9}) {
            Map<String, Double> in = Map.of(Alloys.COPPER, 6.0, Alloys.TIN, tin);
            assertEquals(sum(in), sum(Alloys.cast(in)), 1e-9);
        }
    }

    @Test
    void aChargeOfTwentyFourTakesThreeOfTinOre() {
        assertEquals(3, Alloys.added(Alloys.BRONZE, 24, 0.5, 0.5));
        // Washed copper against tin ore as mined: more tin ore, since each carries less.
        assertEquals(4, Alloys.added(Alloys.BRONZE, 24, 0.75, 0.5));
    }

    @Test
    void aFurnaceChargedWithBothCastsBronze() {
        Smelting.Burn b = new Smelting.Burn();
        b.light(24 * Smelting.ORE_KG, Map.of(Alloys.COPPER, 21 * 0.5, Alloys.TIN, 3 * 0.5), Map.of("minecraft:charcoal", Smelting.Part.of(Smelting.CHARCOAL, 36)));
        b.reduced = 1;
        b.hearth = b.copper0;
        Map<String, Double> cast = Alloys.cast(b.metals());
        assertEquals(b.copper(), sum(cast), 1e-9);
        assertEquals(b.copper(), of(cast, "concord:bronze_ingot"), 1e-9);
    }
}
