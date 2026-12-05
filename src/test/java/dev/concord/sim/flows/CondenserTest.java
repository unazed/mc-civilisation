package dev.concord.sim.flows;

import dev.concord.sim.kinetics.SteamEngine;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CondenserTest {
    private static final double C = 273.15, DT = 0.05;

    /** Runs a one-shell condenser with one water box for so long (s), its hotwell kept drained; hands back the last step. */
    private static Condenser.Step run(Condenser.State s, double steam, double water, double waterC, double seconds, boolean drain) {
        Condenser.Box[] boxes = {new Condenser.Box(water, waterC + C)};
        Condenser.Step last = null;
        for (int i = 0; i < seconds / DT; i++) {
            double drained = drain ? s.water / DT : 0;
            last = Condenser.step(1, 1, s, steam, boxes, drained, DT);
        }
        return last;
    }

    @Test
    void plentyOfColdWaterHoldsAGoodVacuum() {
        // A small engine's 50 kg/h on half a kilo a second at 15 °C: 85–95 kPa of vacuum, the water out
        // about 15 K warmer, and it condenses what comes in.
        var s = new Condenser.State();
        var step = run(s, 50 / 3600.0, 0.5, 15, 600, true);
        double vacuum = Fluid.ATMOSPHERE - s.pascals;
        assertTrue(vacuum > 85e3 && vacuum < 95e3, "vacuum " + vacuum);
        assertEquals(50 / 3600.0, step.condensed(), 1e-4);
        assertEquals(0, step.vented(), 1e-9);
        double out = step.outKelvin()[0] - C;
        assertTrue(out > 25 && out < 40, "water out at " + out + " °C");
    }

    @Test
    void theHeatTheWaterTakesIsTheSteamsLatentHeat() {
        var s = new Condenser.State();
        var step = run(s, 50 / 3600.0, 0.5, 15, 600, true);
        double latent = Boiler.latent(Condenser.steamKelvin(s.pascals));
        assertEquals(step.condensed() * latent, step.watts()[0], 1);
        assertEquals(step.watts()[0], 0.5 * 4186 * (step.outKelvin()[0] - (15 + C)), 1);
    }

    @Test
    void littleWaterGivesAPoorVacuum() {
        var good = new Condenser.State();
        run(good, 50 / 3600.0, 0.5, 15, 600, true);
        var poor = new Condenser.State();
        run(poor, 50 / 3600.0, 0.05, 15, 600, true);
        assertTrue(poor.pascals > good.pascals + 30e3, poor.pascals + " against " + good.pascals);
        var warm = new Condenser.State();
        run(warm, 50 / 3600.0, 0.5, 40, 600, true);
        assertTrue(warm.pascals > good.pascals, "warm water: " + warm.pascals);
    }

    @Test
    void withNoWaterItsReliefValveLetsTheSteamGo() {
        var s = new Condenser.State();
        var step = run(s, 50 / 3600.0, 0, 15, 300, true);
        assertEquals(50 / 3600.0, step.vented(), 1e-4);
        assertTrue(s.pascals > Condenser.RELIEF && s.pascals < Condenser.RELIEF + 1000, "shell at " + s.pascals);
    }

    @Test
    void itsAirKeepsItFromAPerfectVacuum() {
        var s = new Condenser.State();
        run(s, 0, 0.5, 15, 600, true);
        assertEquals(Boiler.saturation(15 + C) + Condenser.AIR, s.pascals, 300);
    }

    @Test
    void aHotwellNothingEmptiesDrownsItsTubes() {
        var s = new Condenser.State();
        run(s, 200 / 3600.0, 0.5, 15, 60, false);
        double early = s.pascals;
        run(s, 200 / 3600.0, 0.5, 15, 3 * 3600, false);
        assertTrue(Condenser.flooded(1, 1, s.water) > 0.5, "flooded " + Condenser.flooded(1, 1, s.water));
        assertTrue(s.pascals > early + 50e3, "vacuum lost: " + early + " to " + s.pascals);
    }

    @Test
    void anEngineGetsAboutAThirdMoreFromTheVacuum() {
        var s = new Condenser.State();
        run(s, 50 / 3600.0, 0.5, 15, 600, true);
        double pipe = 600e3 + Fluid.ATMOSPHERE, cutoff = 1 / 3.0;
        double open = SteamEngine.meanTorque(SteamEngine.Size.SMALL, pipe, Fluid.ATMOSPHERE, cutoff);
        double condensing = SteamEngine.meanTorque(SteamEngine.Size.SMALL, pipe, s.pascals, cutoff);
        double gain = condensing / open;
        assertTrue(gain > 1.25 && gain < 1.4, "gain " + gain);
    }

    // ---- its shape ----

    private final Map<Long, CondenserShape.Part> world = new HashMap<>();

    private static long c(int x, int y, int z) {
        return Cells.pack(x, y, z);
    }

    private CondenserShape.Found find(long start) {
        return CondenserShape.find(start, 0, q -> world.getOrDefault(q, CondenserShape.Part.NONE));
    }

    @Test
    void twoShellsAWaterBoxAndAHotwell() {
        world.put(c(0, 1, 0), CondenserShape.Part.SHELL);
        world.put(c(1, 1, 0), CondenserShape.Part.SHELL);
        world.put(c(2, 1, 0), CondenserShape.Part.BOX);
        world.put(c(1, 0, 0), CondenserShape.Part.HOTWELL);
        var f = find(c(1, 1, 0));
        assertTrue(f.formed());
        assertEquals(c(0, 1, 0), f.lead());
        assertEquals(2, f.shells().size());
        assertEquals(1, f.boxes().size());
        assertEquals(1, f.hotwells().size());
        assertTrue(f.problems().isEmpty());
    }

    @Test
    void noWaterBoxIsNoCondenserAndNoHotwellIsAWarning() {
        world.put(c(0, 1, 0), CondenserShape.Part.SHELL);
        var f = find(c(0, 1, 0));
        assertFalse(f.formed());
        assertTrue(f.problems().contains("no_water_box"));
        assertTrue(f.problems().contains("no_hotwell"));
        world.put(c(-1, 1, 0), CondenserShape.Part.BOX);
        world.put(c(1, 1, 0), CondenserShape.Part.BOX);
        f = find(c(0, 1, 0));
        assertTrue(f.formed());
        assertEquals(2, f.boxes().size());
    }

    @Test
    void tooLongARowIsNone() {
        for (int x = 0; x <= CondenserShape.MOST; x++) world.put(c(x, 1, 0), CondenserShape.Part.SHELL);
        world.put(c(-1, 1, 0), CondenserShape.Part.BOX);
        assertFalse(find(c(2, 1, 0)).formed());
    }
}
