package dev.concord.sim.process;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YieldsTest {
    private static final Yields.Spec WASH = new Yields.Spec(1, new double[]{0.8, 0.05}, 50, 5);

    private static Yields.State start(int in, double litres) {
        return new Yields.State(in, new int[]{0, 0}, new double[]{0, 0}, 0, litres);
    }

    @Test
    void partItemsAddUpToTheRecipesYieldOverManyBatches() {
        Yields.State s = Yields.run(start(20, 1000), WASH, 64, 20 * 50);
        assertEquals(0, s.in());
        assertEquals(16, s.out()[0]);
        assertEquals(1, s.out()[1]);
        assertEquals(900, s.litres(), 1e-9);
    }

    @Test
    void aBatchGivesNothingWholeUntilThePartsMakeOne() {
        Yields.State s = Yields.run(start(5, 100), WASH, 64, 50);
        assertEquals(0, s.out()[0]);
        assertEquals(0.8, s.part()[0], 1e-9);
        s = Yields.run(s, WASH, 64, 50);
        assertEquals(1, s.out()[0]);
        assertEquals(0.6, s.part()[0], 1e-9);
    }

    @Test
    void shortOfItsLiquidItStandsAndWorkOnNothingIsLost() {
        Yields.State s = Yields.run(start(5, 7), WASH, 64, 500);
        assertEquals(4, s.in());
        assertEquals(2, s.litres(), 1e-9);
        assertEquals(0, s.progress());
        assertFalse(Yields.ready(s, WASH, 64));
    }

    @Test
    void itStopsWhenAnOutputWouldNotFit() {
        Yields.State full = new Yields.State(5, new int[]{64, 0}, new double[]{0.1, 0}, 0, 100);
        assertTrue(Yields.ready(full, WASH, 64)); // 0.9: nothing whole comes of this batch
        Yields.State s = Yields.run(full, WASH, 64, 500);
        assertEquals(4, s.in());
        assertEquals(64, s.out()[0]);
    }

    @Test
    void workCarriesOverBetweenTicks() {
        Yields.State s = start(1, 5);
        for (int i = 0; i < 49; i++) s = Yields.run(s, WASH, 64, 1);
        assertEquals(1, s.in());
        assertEquals(49, s.progress(), 1e-9);
        s = Yields.run(s, WASH, 64, 1);
        assertEquals(0, s.in());
    }
}
