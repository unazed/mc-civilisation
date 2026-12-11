package dev.concord.sim.flows;

import dev.concord.sim.Coking;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GasCoolerTest {
    private static final double C = 273.15;

    /** A by-product oven's raw gas in full flow: 60 g/s at 800 °C, its volatiles' tar, ammonia and water. */
    private static GasCooler.In raw() {
        double[] r = Coking.raw(0.06, 0);
        return new GasCooler.In(r[0], 800 + C, r[1], r[2], r[3]);
    }

    private static GasCooler.Out cool(int shells, double water) {
        return GasCooler.step(shells, 0, raw(), new Condenser.Box[]{new Condenser.Box(water, 15 + C)}, Fluid.ATMOSPHERE);
    }

    @Test
    void plentyOfColdWaterTakesOutTheTarAndTheLiquor() {
        GasCooler.Out o = cool(3, 1.5);
        GasCooler.In in = raw();
        assertTrue(o.kelvin() < 45 + C, "gas out at " + (o.kelvin() - C) + " °C");
        assertTrue(o.tarOut() > 0.9 * in.kgPerSecond() * in.tar(), "tar " + o.tarOut());
        assertTrue(o.liquorOut() > 0.8 * in.kgPerSecond() * in.water(), "liquor " + o.liquorOut());
        assertTrue(o.liquorAmmonia() > 0 && o.liquorAmmonia() < 0.1, "liquor's ammonia " + o.liquorAmmonia());
        // Nothing lost: what's left and what fell out is what came in.
        assertEquals(in.kgPerSecond(), o.gas() + o.tarOut() + o.liquorOut(), 1e-9);
        // The heat it gave up is what warmed the water.
        assertEquals(o.watts()[0], 1.5 * 4186 * (o.outKelvin()[0] - (15 + C)), 1e-6);
    }

    @Test
    void moreShellsCoolItFurther() {
        double one = cool(1, 1.5).kelvin(), three = cool(3, 1.5).kelvin();
        assertTrue(three < one, "one shell " + (one - C) + " °C, three " + (three - C));
        assertTrue(one > 60 + C, "one shell is short of tubes for this much gas: " + (one - C) + " °C");
    }

    @Test
    void tooLittleWaterWarmsThroughAndLetsTheGasOutHot() {
        GasCooler.Out o = cool(3, 0.05);
        assertTrue(o.outKelvin()[0] > 60 + C && o.outKelvin()[0] <= 100 + C + 1e-6, "water out at " + (o.outKelvin()[0] - C)); // never past the boil
        assertEquals(o.watts()[0], 0.05 * 4186 * (o.outKelvin()[0] - (15 + C)), 1e-6);
        assertTrue(o.kelvin() > 60 + C, "gas out at " + (o.kelvin() - C));
    }

    @Test
    void noWaterNoCooling() {
        GasCooler.Out o = GasCooler.step(3, 0, raw(), new Condenser.Box[0], Fluid.ATMOSPHERE);
        assertEquals(800 + C, o.kelvin(), 1e-9);
        assertEquals(0, o.tarOut(), 1e-12);
        assertEquals(0, o.liquorOut(), 1e-12);
    }

    @Test
    void drownedTubesCoolNothing() {
        GasCooler.Out o = GasCooler.step(3, 1, raw(), new Condenser.Box[]{new Condenser.Box(1.5, 15 + C)}, Fluid.ATMOSPHERE);
        assertEquals(800 + C, o.kelvin(), 1e-9);
    }

    @Test
    void theReliefValveShutsAtItsPressureHoweverBigTheSlug() {
        // A tick's worth of hot raw gas at an oven's first minute (9 g at 1,100 K into one shell): well past
        // the valve. It lets go down to where it shuts, not the whole shell.
        Condenser.State s = new Condenser.State();
        s.gas = 0.009;
        s.gasKelvin = 1100;
        assertTrue(Condenser.gasPascals(1, s) > Condenser.RELIEF + 5000, "" + Condenser.gasPascals(1, s));
        s.gas -= Condenser.relieved(1, s, 0.05);
        assertEquals(Condenser.RELIEF, Condenser.gasPascals(1, s), 1e-6);
        // Just over, it lets go only what its flow passes; under, nothing.
        s.gas *= 1.0001;
        double over = Condenser.gasPascals(1, s) - Condenser.RELIEF;
        assertEquals(Math.min(over * Condenser.RELIEF_FLOW * 0.05, s.gas * (1 - 1 / 1.0001)), Condenser.relieved(1, s, 0.05), 1e-12);
        s.gas *= 0.5;
        assertEquals(0, Condenser.relieved(1, s, 0.05), 0);
    }
}
