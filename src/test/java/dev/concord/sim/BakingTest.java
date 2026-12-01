package dev.concord.sim;

import dev.concord.sim.Baking.Batch;
import dev.concord.sim.Baking.Burnt;
import dev.concord.sim.Baking.Fetch;
import dev.concord.sim.Baking.Fire;
import dev.concord.sim.Baking.Fuel;
import dev.concord.sim.Baking.Oven;
import dev.concord.sim.Baking.Quern;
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

    @Test
    void aQuernMillsAWheatAtATimeWhileThereIsWheatAndRoom() {
        assertEquals(new Quern(10, 0, 19), Baking.mill(new Quern(10, 0, 0), 64, 19, R));
        assertEquals(new Quern(9, 1, 0), Baking.mill(new Quern(10, 0, 19), 64, 1, R));
        assertEquals(new Quern(7, 3, 5), Baking.mill(new Quern(10, 0, 0), 64, 65, R));
        // Out of wheat: the rest of the work is lost.
        assertEquals(new Quern(0, 5, 0), Baking.mill(new Quern(2, 3, 10), 64, 500, R));
        // No room for flour: nothing turns, and nothing is saved up.
        assertEquals(new Quern(5, 64, 0), Baking.mill(new Quern(5, 64, 7), 64, 100, R));
        assertEquals(new Quern(4, 64, 0), Baking.mill(new Quern(5, 63, 0), 64, 100, R));
        assertEquals(new Quern(0, 0, 0), Baking.mill(new Quern(0, 0, 3), 64, 5, R));
        assertEquals(new Quern(3, 1, 4), Baking.mill(new Quern(3, 1, 4), 64, 0, R));
    }

    @Test
    void anOvenBakesALoafAtATimeOnItsHeat() {
        // 4 ticks of burn a tick of baking: a loaf is 50 ticks, 200 burn and 3 flour, taken when it's done.
        assertEquals(new Oven(6, 0, 0, 960, 10), Baking.bake(new Oven(6, 0, 0, 1000, 0), 1600, 64, 10, R));
        assertEquals(new Oven(3, 0, 1, 800, 0), Baking.bake(new Oven(6, 0, 0, 1000, 0), 1600, 64, 50, R));
        assertEquals(new Oven(0, 0, 2, 600, 0), Baking.bake(new Oven(6, 0, 0, 1000, 0), 1600, 64, 500, R));
        // Short of heat it lights a fuel item; with none it waits where it is.
        assertEquals(new Oven(3, 1, 0, 1596, 1), Baking.bake(new Oven(3, 2, 0, 0, 0), 1600, 64, 1, R));
        assertEquals(new Oven(3, 0, 0, 0, 5), Baking.bake(new Oven(3, 0, 0, 20, 0), 1600, 64, 30, R));
        assertEquals(new Oven(3, 0, 0, 0, 5), Baking.bake(new Oven(3, 0, 0, 0, 5), 1600, 64, 30, R));
        assertEquals(new Oven(3, 1, 0, 0, 30), Baking.bake(new Oven(3, 2, 0, 0, 5), 100, 64, 25, R));
        assertEquals(new Oven(3, 0, 0, 80, 35), Baking.bake(new Oven(3, 2, 0, 0, 5), 100, 64, 30, R));
        // Something that isn't fuel is left alone.
        assertEquals(new Oven(3, 2, 0, 0, 0), Baking.bake(new Oven(3, 2, 0, 0, 0), 0, 64, 30, R));
        // Nothing to bake, or no room for bread: no heat is used, and nothing lit.
        assertEquals(new Oven(2, 4, 0, 500, 0), Baking.bake(new Oven(2, 4, 0, 500, 12), 1600, 64, 100, R));
        assertEquals(new Oven(9, 4, 64, 0, 0), Baking.bake(new Oven(9, 4, 64, 0, 0), 1600, 64, 100, R));
        assertEquals(new Oven(6, 4, 64, 300, 0), Baking.bake(new Oven(9, 4, 63, 500, 0), 1600, 64, 100, R));
    }

    @Test
    void theOvensShortfallIsTheBurnTheirFlourStillNeeds() {
        assertEquals(0, Baking.shortfall(List.of(), 30, R));
        assertEquals(1200, Baking.shortfall(List.of(new Fire(18, 46, 0)), 0, R));
        assertEquals(0, Baking.shortfall(List.of(new Fire(18, 46, 1200)), 0, R));
        assertEquals(1, Baking.shortfall(List.of(new Fire(18, 46, 1199)), 0, R));
        assertEquals(1400, Baking.shortfall(List.of(new Fire(18, 46, 0)), 4, R));
        // Flour on its way goes to the oven with the most room, all of it; heat isn't shared between ovens.
        assertEquals(3400, Baking.shortfall(List.of(new Fire(61, 3, 4800)), 64, R));
        assertEquals(200 + 4000, Baking.shortfall(List.of(new Fire(3, 10, 0), new Fire(0, 30, 0)), 60, R));
        assertEquals(1200, Baking.shortfall(List.of(new Fire(18, 46, 0)), -5, R));
        assertEquals(400 + 200, Baking.shortfall(List.of(new Fire(3, 3, 0), new Fire(0, 64, 1000), new Fire(3, 64, 0)), 20, R));
        assertEquals(200, Baking.shortfall(List.of(new Fire(3, 0, 0), new Fire(0, 64, 5000)), 60, R));
    }

    @Test
    void aFetchIsWheatAndTheFuelTheOvensLackInOneLoad() {
        List<Fuel> coal = List.of(new Fuel("coal", 1600, 50));
        List<Fire> cold = List.of(new Fire(0, 64, 0));
        Fetch f = Baking.fetch(64, 500, w -> w, cold, coal, R);
        assertEquals(61, f.wheat());
        assertEquals(List.of(new Burnt("coal", 3)), f.fuel());
        assertEquals(64, f.items());
        // A warm oven, a mill, or flour that all leaves: the hands are the wheat's.
        assertEquals(new Fetch(64, List.of()), Baking.fetch(64, 500, w -> w, List.of(new Fire(0, 64, 5000)), coal, R));
        assertEquals(new Fetch(64, List.of()), Baking.fetch(64, 500, w -> w, List.of(), coal, R));
        assertEquals(new Fetch(64, List.of()), Baking.fetch(64, 500, w -> 0, cold, coal, R));
        // Only what a quern has room for (or what there is), and the fuel for that.
        assertEquals(new Fetch(10, List.of(new Burnt("coal", 1))), Baking.fetch(64, 10, w -> w, cold, coal, R));
        // Flour already in the ovens wants its fuel too, with or without wheat to fetch.
        assertEquals(new Fetch(0, List.of(new Burnt("coal", 1))), Baking.fetch(64, 0, w -> w, List.of(new Fire(9, 55, 0)), coal, R));
        assertEquals(new Fetch(0, List.of()), Baking.fetch(64, 0, w -> w, cold, coal, R));
        assertTrue(Baking.fetch(64, 0, w -> w, cold, coal, R).empty());
        // A weak fuel: the biggest load that fits, and never more fuel than the hands hold.
        Fetch sticks = Baking.fetch(64, 500, w -> w, cold, List.of(new Fuel("stick", 100, 500)), R);
        assertEquals(38, sticks.wheat());
        assertEquals(List.of(new Burnt("stick", 24)), sticks.fuel());
        assertEquals(new Fetch(0, List.of(new Burnt("stick", 8))),
                Baking.fetch(8, 0, w -> w, List.of(new Fire(63, 1, 0)), List.of(new Fuel("stick", 100, 500)), R));
        // A share that asks for more than there is counts as all of it.
        assertEquals(19, Baking.fetch(20, 500, w -> w * 9, cold, coal, R).wheat());
    }

    @Test
    void flourIsFetchedForTheOvensOnlyWithNoWheat() {
        List<Fuel> coal = List.of(new Fuel("coal", 1600, 50));
        List<Fire> cold = List.of(new Fire(0, 64, 0));
        // Wheat goes first: flour to be had changes nothing.
        assertEquals(Baking.fetch(64, 500, w -> w, cold, coal, R), Baking.fetch(64, 500, 300, w -> w, cold, coal, R));
        // No wheat: the flour, with the fuel to bake it.
        assertEquals(new Fetch(0, 30, List.of(new Burnt("coal", 2))), Baking.fetch(64, 0, 30, w -> w, cold, coal, R));
        // All of it fits in the hands with its fuel.
        Fetch f = Baking.fetch(64, 0, 500, w -> w, cold, coal, R);
        assertEquals(new Fetch(0, 61, List.of(new Burnt("coal", 3))), f);
        assertEquals(64, f.items());
        // No ovens: no flour.
        assertTrue(Baking.fetch(64, 0, 500, w -> w, List.of(), coal, R).empty());
        // No fuel to be had: the flour alone (the ovens wait for fuel).
        assertEquals(new Fetch(0, 64, List.of()), Baking.fetch(64, 0, 500, w -> w, cold, List.of(), R));
    }
}
