package dev.concord.sim;

import dev.concord.sim.flows.Fuel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmeltingTest {
    /**
     * A shaft one block square and three high (the example's), one tuyere, under so many metres of
     * flue, run as the game does (a stand-in, as CokingTest's): the draught of the hot column and any
     * blower's push over the tuyere's loss and the flue's; the shaft trading heat with its walls, the
     * walls with the air outside. Charged so many times over, a while between each to draw and charge
     * it (its tuyere plugged): the last charge is the one read.
     */
    private static final class Run {
        Smelting.Burn b = new Smelting.Burn();
        double t = 288.15, w = 288.15, seconds, maxK, charcoalUsed;
        static final int FACES = 4 * 3 + 2, CELLS = 3;

        Run(Smelting.Ore ore, int items, double perOre, double flue, double pascals, int charges) {
            this(ore, items, perOre, flue, pascals, charges, Smelting.CHARCOAL);
        }

        Run(Smelting.Ore ore, int items, double perOre, double flue, double pascals, int charges, Fuel fuel) {
            for (int n = 0; n < charges; n++) {
                int charcoal = (int) Math.ceil(items * perOre);
                b = new Smelting.Burn();
                b.light(items * Smelting.ORE_KG, java.util.Map.of(ore.metal(), items * Smelting.ORE_KG * ore.copper()),
                        java.util.Map.of(fuel.id(), Smelting.Part.of(fuel, charcoal)));
                maxK = 0;
                for (seconds = 0; seconds < 20_000 && b.phase != Smelting.Phase.DONE; seconds++) {
                    double dp = Kiln.draught(3 + flue, t, 288.15) + pascals;
                    double air = Smelting.air(0.503 * Math.sqrt(2 * 1.2 * dp / (Smelting.tuyereLoss(1) + 1600)), 1);
                    b.step(t, air, 1);
                    second(b.heat, air);
                    b.settle();
                    maxK = Math.max(maxK, t);
                }
                charcoalUsed = (charcoal - b.fuelKg() / fuel.mass());
                if (n < charges - 1) for (int s = 0; s < 300; s++) second(0, 0);
            }
        }

        private void second(double heat, double air) {
            double cap = Math.max(1e4, b.capacity() + CELLS * 1206.0);
            t += (heat + Smelting.fromWalls(FACES, w, t) - air * 1100 * (t - 288.15)) / cap;
            w = Smelting.walls(FACES, w, t, 288.15, 1);
        }

        String says() {
            return String.format("%.2f days, peak %.0f °C, recovery %.0f%%, %d ingots, %.1f fuel burnt, short %s",
                    seconds / 1200, maxK - 273.15, b.recovery() * 100, b.ingots(), charcoalUsed, b.shortOfFuel());
        }
    }

    private static final int ORE = 24;
    /** A hand's push at a blower as a smelter keeps it up, and a shaft's at 60 rpm (Pa: BlowerBlockEntity's). */
    private static final double HAND = 80 * Smelting.STROKE, SHAFT = 120;

    @Test
    void onItsOwnDraughtItRunsShortOfCoppersMeltingAndLosesMuchOfIt() {
        Run r = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 0, 3);
        assertEquals(Smelting.Phase.DONE, r.b.phase, r.says());
        assertTrue(!r.b.shortOfFuel(), r.says());
        assertTrue(r.maxK > 1173 && r.maxK < Smelting.MELTS, r.says());
        assertTrue(r.b.recovery() > 0.35 && r.b.recovery() < 0.7, r.says());
    }

    @Test
    void blownOffAShaftItRunsOverAndGivesMostOfIt() {
        Run r = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, SHAFT, 3);
        assertEquals(Smelting.Phase.DONE, r.b.phase, r.says());
        assertTrue(r.maxK > Smelting.MELTS, r.says());
        assertTrue(r.b.recovery() > 0.7, r.says());
    }

    @Test
    void aHandAtTheBlowerComesBetween() {
        Run none = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 0, 3), hand = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, HAND, 3),
                shaft = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, SHAFT, 3);
        assertTrue(hand.b.recovery() > none.b.recovery() + 0.05 && hand.b.recovery() <= shaft.b.recovery(), none.says() + " | " + hand.says() + " | " + shaft.says());
    }

    @Test
    void washedOreGivesMoreAnItemAndLosesLessToItsSlag() {
        Run raw = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, SHAFT, 3), washed = new Run(Smelting.CONCENTRATE, ORE, Smelting.USUAL, 4, SHAFT, 3);
        assertTrue(washed.b.ingots() > raw.b.ingots(), raw.says() + " | " + washed.says());
        assertTrue(washed.b.recovery() > raw.b.recovery(), raw.says() + " | " + washed.says());
    }

    @Test
    void ironWantsABlowerMoreThanCopperDoes() {
        Run iron = new Run(Smelting.HEMATITE, ORE, Smelting.USUAL, 4, 0, 3), blown = new Run(Smelting.HEMATITE, ORE, Smelting.USUAL, 4, SHAFT, 3),
                copper = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 0, 3), copperBlown = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, SHAFT, 3);
        String says = iron.says() + " | " + blown.says();
        assertTrue(iron.b.ingots() >= 2 && iron.b.recovery() < copper.b.recovery(), says);
        assertTrue(blown.b.ingots() >= 2 * iron.b.ingots(), says);
        assertTrue(blown.b.recovery() / iron.b.recovery() > copperBlown.b.recovery() / copper.b.recovery(), says);
    }

    @Test
    void aFirstColdSmeltOfIronStillGivesABloom() {
        Run r = new Run(Smelting.HEMATITE, ORE, 2, 4, 0, 1);
        assertTrue(r.b.ingots() >= 1, r.says());
    }

    @Test
    void ironGoesInByItselfAndComesOutAsBlooms() {
        assertTrue(Smelting.together(Alloys.COPPER, Alloys.TIN) && Smelting.together(Alloys.IRON, Alloys.IRON));
        assertTrue(!Smelting.together(Alloys.COPPER, Alloys.IRON) && !Smelting.together(Alloys.IRON, Alloys.TIN));
        assertEquals(java.util.Map.of("concord:iron_bloom", 5.0), Alloys.cast(java.util.Map.of(Alloys.IRON, 5.0)));
    }

    @Test
    void aSmeltTakesAboutAGameDay() {
        Run r = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 0, 3);
        assertTrue(r.seconds > 400 && r.seconds < 1800, r.says());
    }

    @Test
    void tooLittleCharcoalRunsOutBeforeTheOresThrough() {
        Run r = new Run(Smelting.MALACHITE, ORE, Smelting.LEAST, 4, 0, 1);
        assertTrue(r.b.shortOfFuel(), r.says());
        assertTrue(r.b.recovery() < 0.35, r.says());
    }

    @Test
    void aFurnaceStillHotGivesMoreThanItsFirstCharge() {
        Run cold = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 0, 1), hot = new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 0, 3);
        assertTrue(hot.b.recovery() > cold.b.recovery(), cold.says() + " | " + hot.says());
    }

    @Test
    void nothingReducesUnderFiveHundredAndBeadsAreMostlyLost() {
        assertEquals(0, Smelting.rate(700), 0);
        assertTrue(Smelting.rate(1400) > Smelting.rate(1200));
        assertEquals(Smelting.BEADS, Smelting.runs(1200), 1e-9);
        assertTrue(Smelting.runs(Smelting.MELTS) > 0.6 && Smelting.runs(Smelting.MELTS) < 0.9);
        assertEquals(1, Smelting.runs(Smelting.RUNS_FREE + 1), 1e-9);
    }

    /** The fuel table's. */
    private static final Fuel COKE = new Fuel("coke", 29, 1, 0.02, 0.01, 0.12, 0.01, 10, 600), COAL = new Fuel("coal", 28, 1, 0.05, 0.32, 0.08, 0.015, 10, 450),
            PLANKS = new Fuel("planks", 19, 1, 0.12, 0.8, 0.01, 0, 6, 300), LOGS = new Fuel("logs", 19, 5, 0.3, 0.8, 0.01, 0, 6, 300);

    @Test
    void anyFuelBurnsButWoodRunsTooCoolToSmeltWell() {
        Run charcoal = new Run(Smelting.MALACHITE, ORE, 2, 4, 0, 3);
        StringBuilder says = new StringBuilder("charcoal: " + charcoal.says());
        Run[] r = new Run[4];
        Fuel[] f = {COKE, COAL, PLANKS, LOGS};
        for (int i = 0; i < f.length; i++) {
            r[i] = new Run(Smelting.MALACHITE, ORE, 2, 4, 0, 3, f[i]);
            says.append("\n").append(f[i].id()).append(": ").append(r[i].says()).append(", about ")
                    .append(Math.round(Smelting.onDraught(java.util.List.of(Smelting.Part.of(f[i], 1))) - 273.15)).append(" °C, ash ").append(r[i].b.ash);
        }
        System.out.println(says);
        for (Run one : r) assertEquals(Smelting.Phase.DONE, one.b.phase, says.toString());
        assertTrue(r[0].maxK > charcoal.maxK && r[1].maxK < charcoal.maxK && r[2].maxK < r[1].maxK && r[3].maxK < r[2].maxK, says.toString());
        assertTrue(r[0].b.recovery() > charcoal.b.recovery() && r[1].b.recovery() < charcoal.b.recovery() && r[2].b.recovery() < r[1].b.recovery(), says.toString());
        assertTrue(r[1].b.ash > 0, says.toString());
        for (int i = 0; i < f.length; i++) assertEquals(r[i].maxK, Smelting.onDraught(java.util.List.of(Smelting.Part.of(f[i], 1))), 100, says.toString());
    }

    @Test
    void cokeWantsKindlingOrAShaftStillHot() {
        var coke = Smelting.Part.of(COKE, 10);
        assertTrue(!Smelting.catches(java.util.List.of(coke), 288) && Smelting.catches(java.util.List.of(coke), 1000));
        assertTrue(Smelting.catches(java.util.List.of(coke, Smelting.Part.of(Smelting.CHARCOAL, 4)), 288));
        assertTrue(!Smelting.catches(java.util.List.of(), 1000));
    }

    @Test
    void whereTheNumbersSit() {
        for (int n : new int[]{1, 2, 3, 6}) System.out.println("draught, charge " + n + ": " + new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 0, n).says());
        for (double flue : new double[]{1, 2, 8}) System.out.println("draught, " + flue + " m of flue: " + new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, flue, 0, 3).says());
        for (int n : new int[]{1, 3}) System.out.println("hand, charge " + n + ": " + new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, HAND, n).says());
        for (int n : new int[]{1, 3}) System.out.println("shaft, charge " + n + ": " + new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, SHAFT, n).says());
        for (Smelting.Ore o : Smelting.ores(Alloys.IRON)) for (double pa : new double[]{0, HAND, SHAFT, 240}) for (int n : new int[]{1, 3}) {
            System.out.println(o.id() + ", " + pa + " Pa, charge " + n + ": " + new Run(o, ORE, Smelting.USUAL, 4, pa, n).says());
        }
        System.out.println("shaft 240 Pa: " + new Run(Smelting.MALACHITE, ORE, Smelting.USUAL, 4, 240, 3).says());
        System.out.println("washed, draught: " + new Run(Smelting.CONCENTRATE, ORE, Smelting.USUAL, 4, 0, 3).says());
        System.out.println("washed, shaft: " + new Run(Smelting.CONCENTRATE, ORE, Smelting.USUAL, 4, SHAFT, 3).says());
        for (double per : new double[]{0.5, 1, 2, 3}) System.out.println("draught, charcoal " + per + ": " + new Run(Smelting.MALACHITE, ORE, per, 4, 0, 3).says());
    }
}
