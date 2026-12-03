package dev.concord.sim.process;

import dev.concord.sim.Baking;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BatchesTest {
    private static final Baking.Rules R = Baking.STANDARD;

    @Test
    void aQuernWorksAsTheBakehousesDid() {
        Random rnd = new Random(1);
        for (int k = 0; k < 5000; k++) {
            Baking.Quern q = new Baking.Quern(rnd.nextInt(6), 60 + rnd.nextInt(5), rnd.nextDouble() * 20);
            double work = rnd.nextDouble() * 90;
            Baking.Quern want = Baking.mill(q, 64, work, R);
            Batches.State got = Batches.run(new Batches.State(new int[]{q.wheat()}, new int[]{q.flour()}, 0, 0, q.progress()),
                    Recipe.quern(R), 64, work, 0);
            assertEquals(want.wheat(), got.in()[0]);
            assertEquals(want.flour(), got.out()[0]);
            assertEquals(want.progress(), got.progress(), 1e-12);
        }
    }

    @Test
    void anOvenWorksAsTheBakehousesDid() {
        Random rnd = new Random(2);
        int[] burns = {0, 200, 800, 1600, 2400};
        for (int k = 0; k < 5000; k++) {
            Baking.Oven o = new Baking.Oven(rnd.nextInt(10), rnd.nextInt(3), 60 + rnd.nextInt(5), rnd.nextDouble() * 300, rnd.nextDouble() * 50);
            int fuelBurn = burns[rnd.nextInt(burns.length)];
            double work = rnd.nextDouble() * 200;
            Baking.Oven want = Baking.bake(o, fuelBurn, 64, work, R);
            Batches.State got = Batches.run(new Batches.State(new int[]{o.flour()}, new int[]{o.bread()}, o.fuel(), o.burn(), o.progress()),
                    Recipe.oven(R), 64, work, fuelBurn);
            assertEquals(want.flour(), got.in()[0]);
            assertEquals(want.bread(), got.out()[0]);
            assertEquals(want.fuel(), got.fuel());
            assertEquals(want.burn(), got.burn(), 1e-9);
            assertEquals(want.progress(), got.progress(), 1e-9);
        }
    }

    @Test
    void severalInputsAndOutputsGoTogether() {
        Batches.Spec p = new Batches.Spec(new int[]{2, 1}, new int[]{1, 3}, 10, 0);
        Batches.State s = Batches.run(new Batches.State(new int[]{5, 2}, new int[]{0, 0}, 0, 0, 0), p, 64, 35, 0);
        assertEquals(1, s.in()[0]); // two batches: the second input ran out
        assertEquals(0, s.in()[1]);
        assertEquals(2, s.out()[0]);
        assertEquals(6, s.out()[1]);
        assertEquals(0, s.progress(), 0); // the third batch's work was lost on nothing
    }

    @Test
    void aRecipeGivesItsBatchInItsOwnUnits() {
        Recipe r = Recipe.parse("x:crush", """
                {"machine": "m", "inputs": [{"item": "a"}], "outputs": [{"item": "b", "count": 2}], "effort": {"kind": "rotation", "amount": 2400}}""");
        Batches.Spec p = r.spec();
        assertEquals(2400, p.time(), 0);
        assertEquals(0, p.burnRate(), 0);
        assertEquals(2, p.out()[0]);
    }
}
