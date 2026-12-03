package dev.concord.sim;

import dev.concord.sim.Baking.Oven;
import dev.concord.sim.Baking.Quern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BakingTest {
    private static final Baking.Rules R = Baking.STANDARD;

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
}
