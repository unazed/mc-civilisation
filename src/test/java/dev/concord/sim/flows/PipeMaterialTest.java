package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PipeMaterialTest {
    @Test
    void theThreePipesThereWereKeepTheirNamesAndRatings() {
        assertEquals("pipe_small", PipeMaterial.WROUGHT_IRON.id(25));
        assertEquals("pipe_medium", PipeMaterial.WROUGHT_IRON.id(50));
        assertEquals("pipe_large", PipeMaterial.CAST_IRON.id(100));
        assertEquals(1.6e6, PipeMaterial.WROUGHT_IRON.rating(0.025), 0.03e6);
        assertEquals(1.0e6, PipeMaterial.WROUGHT_IRON.rating(0.05), 0.02e6);
        assertEquals(0.6e6, PipeMaterial.CAST_IRON.rating(0.1), 0.01e6);
    }

    @Test
    void aWiderPipeOfAMaterialBurstsSoonerAndHoldsMoreMetal() {
        for (PipeMaterial m : PipeMaterial.values()) {
            int[] bores = m.bores();
            for (int i = 1; i < bores.length; i++) {
                double a = bores[i - 1] / 1000.0, b = bores[i] / 1000.0;
                assertTrue(m.rating(b) < m.rating(a), m + " " + bores[i] + " mm bursts sooner than " + bores[i - 1]);
                assertTrue(m.kilograms(b) > m.kilograms(a), m + " " + bores[i] + " mm holds more metal");
            }
        }
    }

    @Test
    void aPipeCostsTheMetalInIt() {
        // Wrought-iron tube: 2.2 kg a metre at 25 mm (four to the 8 kg ingot), 5.2 kg at 50 mm (two).
        assertEquals(2.2, PipeMaterial.WROUGHT_IRON.kilograms(0.025), 0.1);
        assertArrayEquals(new int[]{1, 4}, PipeMaterial.WROUGHT_IRON.made(0.025));
        assertArrayEquals(new int[]{1, 2}, PipeMaterial.WROUGHT_IRON.made(0.05));
        // A cast-iron main: 25 kg a metre at 100 mm (three ingots), 130 kg at 300 mm (sixteen).
        assertArrayEquals(new int[]{3, 1}, PipeMaterial.CAST_IRON.made(0.1));
        assertArrayEquals(new int[]{16, 1}, PipeMaterial.CAST_IRON.made(0.3));
        // Thin copper tube comes eight to the ingot at most; a log bores one pipe.
        assertArrayEquals(new int[]{1, 8}, PipeMaterial.COPPER.made(0.015));
        assertArrayEquals(new int[]{1, 1}, PipeMaterial.WOOD.made(0.15));
    }

    @Test
    void everyPipeHasANameOfItsOwn() {
        Set<String> seen = new HashSet<>();
        for (PipeMaterial.Size s : PipeMaterial.sizes()) assertTrue(seen.add(s.id()), s.id());
        assertEquals(23, seen.size());
    }

    @Test
    void aRunIsAsWeakAndAsRoughAsItsWeakestCell() {
        // Three cells in a row, capped: two of wrought iron and one of lead between them.
        java.util.Map<Long, PipeGraph.Cell> pipes = new java.util.HashMap<>();
        int ends = 1 << 4 | 1 << 5; // west and east
        pipes.put(Cells.pack(0, 0, 0), new PipeGraph.Cell(0.05, 1, 1 << 5, PipeMaterial.WROUGHT_IRON));
        pipes.put(Cells.pack(1, 0, 0), new PipeGraph.Cell(0.05, 1, ends, PipeMaterial.LEAD));
        pipes.put(Cells.pack(2, 0, 0), new PipeGraph.Cell(0.05, 1, 1 << 4, PipeMaterial.WROUGHT_IRON));
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), c -> false, 288);
        assertEquals(1, b.rating.size());
        int p = b.rating.keySet().iterator().next();
        assertEquals(PipeMaterial.LEAD.rating(0.05), b.rating(p), 1);
        assertEquals(PipeMaterial.LEAD.limit(), b.limit(p), 1e-9);
        assertEquals(Cells.pack(1, 0, 0), b.weak.get(p));
    }
}
