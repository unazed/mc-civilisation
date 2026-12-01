package dev.concord.sim;

import dev.concord.sim.Baking.Batch;
import dev.concord.sim.Baking.Burnt;
import dev.concord.sim.Baking.Fuel;
import dev.concord.sim.Baking.Supply;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BakingTest {
    private static final Baking.Rules R = Baking.STANDARD;
    private static final long LOTS = 1_000_000;

    @Test
    void aFullBatchMillsWhatIsCarriedAndBakesItsShare() {
        Batch b = Baking.batch(64, new Supply(500, 0, LOTS), true, true, f -> f, R);
        assertEquals(new Batch(64, 0, 21, 1, 64 * 20 + 21 * 50), b);
        assertEquals(21 * 200, b.burn(R));
        Batch half = Baking.batch(64, new Supply(500, 0, LOTS), true, true, f -> f / 2, R);
        assertEquals(new Batch(64, 0, 10, 34, 64 * 20 + 10 * 50), half);
    }

    @Test
    void aMillBakesNothingAndAnOvenAloneTakesFlour() {
        assertEquals(new Batch(64, 0, 0, 64, 64 * 20), Baking.batch(64, new Supply(500, 0, LOTS), true, false, f -> f, R));
        assertEquals(new Batch(0, 63, 21, 0, 21 * 50), Baking.batch(64, new Supply(500, 500, LOTS), false, true, f -> f, R));
        assertEquals(new Batch(0, 6, 2, 0, 100), Baking.batch(64, new Supply(0, 8, LOTS), true, true, f -> f, R));
        assertTrue(Baking.batch(64, new Supply(0, 500, LOTS), true, false, f -> f, R).empty());
        assertTrue(Baking.batch(64, new Supply(0, 2, LOTS), false, true, f -> f, R).empty());
    }

    @Test
    void whatThereIsToTakeAndBurnLimitsABatch() {
        assertEquals(new Batch(7, 0, 2, 1, 7 * 20 + 100), Baking.batch(64, new Supply(7, 0, LOTS), true, true, f -> f, R));
        // Burn for three loaves: the rest of the flour leaves as flour.
        assertEquals(new Batch(64, 0, 3, 55, 64 * 20 + 150), Baking.batch(64, new Supply(500, 0, 799), true, true, f -> f, R));
        assertEquals(new Batch(64, 0, 0, 64, 64 * 20), Baking.batch(64, new Supply(500, 0, 199), true, true, f -> f, R));
        assertTrue(Baking.batch(64, new Supply(0, 500, 199), false, true, f -> f, R).empty());
        // A share that asks for more than there is bakes no more than there is.
        assertEquals(21, Baking.batch(64, new Supply(500, 0, LOTS), true, true, f -> f * 5, R).loaves());
    }

    @Test
    void theLongestBurningFuelGoesFirstAndOnlyAsManyAsCoverTheNeed() {
        List<Fuel> have = List.of(new Fuel("plank", 300, 10), new Fuel("coal", 1600, 2), new Fuel("stick", 100, 50), new Fuel("dirt", 0, 9));
        assertEquals(List.of(new Burnt("coal", 1)), Baking.fuel(200, have));
        assertEquals(List.of(new Burnt("coal", 1)), Baking.fuel(1600, have));
        assertEquals(List.of(new Burnt("coal", 2)), Baking.fuel(1601, have));
        assertEquals(List.of(new Burnt("coal", 2), new Burnt("plank", 1)), Baking.fuel(3201, have));
        assertEquals(List.of(new Burnt("coal", 2), new Burnt("plank", 10), new Burnt("stick", 2)), Baking.fuel(6400, have));
        assertEquals(List.of(new Burnt("coal", 2), new Burnt("plank", 10), new Burnt("stick", 50)), Baking.fuel(LOTS, have));
        assertTrue(Baking.fuel(0, have).isEmpty());
        assertEquals(List.of(new Burnt("a", 1)), Baking.fuel(10, List.of(new Fuel("b", 50, 1), new Fuel("a", 50, 1))));
    }
}
