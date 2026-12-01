package dev.concord.sim;

import dev.concord.sim.Baking.Batch;
import dev.concord.sim.Baking.Burnt;
import dev.concord.sim.Baking.Fuel;
import dev.concord.sim.Baking.Load;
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

    @Test
    void aLoadsFuelComesOutOfWhatTheBakerCarries() {
        List<Fuel> coal = List.of(new Fuel("coal", 1600, 50));
        // 64 wheat would want 3 coal on top: 61 wheat, 20 loaves and the 3 coal fill the hands.
        Load l = Baking.load(64, 500, 0, 0, coal, true, true, f -> f, R);
        assertEquals(new Batch(61, 0, 20, 1, 61 * 20 + 20 * 50), l.batch());
        assertEquals(List.of(new Burnt("coal", 3)), l.fuel());
        assertEquals(64, l.items());
        // Heat that covers the loaves leaves the hands to the wheat.
        Load warm = Baking.load(64, 500, 0, 21 * 200, coal, true, true, f -> f, R);
        assertEquals(64, warm.batch().wheat());
        assertTrue(warm.fuel().isEmpty());
        // Heat for some of them: fuel only for the rest.
        Load part = Baking.load(64, 500, 0, 20 * 200, coal, true, true, f -> f, R);
        assertEquals(new Batch(63, 0, 21, 0, 63 * 20 + 21 * 50), part.batch());
        assertEquals(List.of(new Burnt("coal", 1)), part.fuel());
        // A weak fuel takes a good share of the hands: the biggest batch that still fits.
        Load sticks = Baking.load(64, 500, 0, 0, List.of(new Fuel("stick", 100, 500)), true, true, f -> f, R);
        assertEquals(38, sticks.batch().wheat());
        assertEquals(12, sticks.batch().loaves());
        assertEquals(List.of(new Burnt("stick", 24)), sticks.fuel());
        // Flour taken as it is shares the hands with its fuel too.
        Load flour = Baking.load(64, 0, 500, 0, List.of(new Fuel("stick", 100, 500)), false, true, f -> f, R);
        assertEquals(new Batch(0, 36, 12, 0, 12 * 50), flour.batch());
        assertEquals(60, flour.items());
        // A mill takes no fuel, and no fuel at all still mills.
        assertEquals(64, Baking.load(64, 500, 0, 0, coal, true, false, f -> f, R).items());
        assertEquals(new Batch(64, 0, 0, 64, 64 * 20), Baking.load(64, 500, 0, 0, List.of(), true, true, f -> f, R).batch());
        assertTrue(Baking.load(64, 0, 0, 0, coal, true, true, f -> f, R).batch().empty());
        assertTrue(Baking.load(64, 0, 500, 0, List.of(), false, true, f -> f, R).batch().empty());
    }
}
