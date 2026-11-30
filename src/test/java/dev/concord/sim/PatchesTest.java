package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PatchesTest {
    private static final String WHEAT = "minecraft:wheat_seeds", CARROT = "minecraft:carrot";

    private static List<Patches.Plot> field(int field, int n, String crop, long start) {
        List<Patches.Plot> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Patches.Plot(start + i, field, crop, Patches.load(crop)));
        return out;
    }

    @Test
    void rootCropsTakeTwice() {
        assertEquals(2.0, Patches.load(CARROT));
        assertEquals(1.0, Patches.load(WHEAT));
        assertEquals(1.5, Patches.expected(Map.of(WHEAT, 50, CARROT, 50)));
    }

    @Test
    void bestFarmerGetsTheMainCropsField() {
        List<Patches.Plot> plots = new ArrayList<>(field(0, 20, WHEAT, 0));
        plots.addAll(field(1, 20, CARROT, 100));
        var r = Patches.assign(plots, Map.of(CARROT, 70, WHEAT, 30),
                List.of(new Patches.Farmer("novice", 32), new Patches.Farmer("apprentice", 40)));
        assertEquals(20, r.patches().get("apprentice").size()); // all 20 carrots = 40
        assertEquals(1, r.patches().get("apprentice").get(0).field());
        assertEquals(20, r.patches().get("novice").size());
        assertEquals(0, r.untended().size());
    }

    @Test
    void splitsAFieldAndLeavesTheRest() {
        var r = Patches.assign(field(0, 50, WHEAT, 0), Map.of(WHEAT, 100), List.of(new Patches.Farmer("a", 32)));
        assertEquals(32, r.patches().get("a").size());
        assertEquals(18, r.untended().size());
    }

    @Test
    void noFarmersMeansAllUntended() {
        var r = Patches.assign(field(0, 5, WHEAT, 0), Map.of(), List.of());
        assertEquals(5, r.untended().size());
    }
}
