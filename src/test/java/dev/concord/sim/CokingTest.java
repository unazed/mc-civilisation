package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CokingTest {
    /**
     * A 3 × 3 × 2 oven of nine beds of coal (the game test's) under 4 m of flue, run as the game does: the flue's air
     * through the door gap (a stand-in: the draught of the hot column over the loss of the door and
     * the flue, the flue's set so it draws what the game's did, about 150 g/s), the chamber trading
     * heat with its walls, the walls with the air outside.
     */
    private static final class Run {
        final Coking.Burn b = new Coking.Burn();
        double t, w, seconds, maxK;

        Run(double walls, int perBed) {
            int faces = 9 + 9 + 3 * 4 * 2, cells = 18;
            t = Math.min(walls, 900);
            w = walls;
            b.light(9 * perBed, perBed);
            for (seconds = 0; seconds < 20_000 && b.phase != Coking.Phase.DONE; seconds++) {
                double dp = Kiln.draught(3 + 4, t, 288.15);
                double air = Coking.air(0.503 * Math.sqrt(2 * 1.2 * dp / (Coking.doorLoss(1, b.gap(), false) + 1600)), 1, b.gap());
                b.step(t, air, 1);
                double cap = Math.max(1e4, b.capacity() + cells * 1206.0);
                double next = t + (b.heat + Coking.fromWalls(faces, w, t) - air * 1100 * (t - 288.15)) / cap;
                w = Coking.walls(faces, w, t, 288.15, 1);
                t = b.boil(next, cap)[0];
                b.settle();
                maxK = Math.max(maxK, t);
            }
        }
    }

    @Test
    void aHotOvenCokesInAboutADayToAboutSixtyPercent() {
        Run r = new Run(1000, Coking.FULL);
        assertEquals(Coking.Phase.DONE, r.b.phase);
        double days = r.seconds / 1200;
        assertTrue(days > 0.5 && days < 1.3, "done after " + days + " days");
        double share = r.b.items() / (9.0 * Coking.FULL);
        assertTrue(share > 0.55 && share < 0.65, "coke " + share);
        assertTrue(r.maxK > 973 && r.maxK < 1473, "peaked at " + (r.maxK - 273.15) + " °C");
    }

    @Test
    void aColdOvenTakesLongerAndGivesLessWhileItsWallsWarm() {
        Run cold = new Run(288.15, Coking.FULL), hot = new Run(1000, Coking.FULL);
        assertEquals(Coking.Phase.DONE, cold.b.phase);
        assertTrue(cold.seconds > hot.seconds * 1.5, cold.seconds + " vs " + hot.seconds);
        assertTrue(cold.b.items() < hot.b.items(), cold.b.items() + " vs " + hot.b.items());
        assertTrue(cold.b.items() > 0.4 * 9 * Coking.FULL, cold.b.items() + " coke");
    }

    @Test
    void shallowerBedsCokeSooner() {
        assertTrue(new Run(1000, 4).seconds < new Run(1000, Coking.FULL).seconds);
    }

    @Test
    void nothingCokesUnderThreeHundredAndFifty() {
        assertEquals(0, Coking.rate(600), 0);
        assertTrue(Coking.rate(1373) > Coking.rate(1173));
    }

    @Test
    void itsWallsHoldTheHeatForAWhileThenCool() {
        int faces = 80;
        double w = 1273.15;
        for (int s = 0; s < 300; s++) w = Coking.walls(faces, w, w, 288.15, 1);
        assertTrue(w > Coking.IGNITES, "after five minutes the walls are " + (w - 273.15) + " °C");
        for (int s = 0; s < 2400; s++) w = Coking.walls(faces, w, w, 288.15, 1);
        assertTrue(w < Coking.IGNITES, "after two days the walls are " + (w - 273.15) + " °C");
    }

    @Test
    void cokeDrawnHotUnquenchedLosesAShareAndQuenchedNone() {
        Coking.Burn hot = done(), wet = done();
        wet.quenched = true;
        int a = hot.draw(1, 900), b = wet.draw(1, 900);
        assertEquals(Math.round(b * (1 - Coking.FLARES)), a, 1);
        assertEquals(Coking.Phase.UNLIT, hot.phase);
    }

    @Test
    void theBedsShareTheCokeAndTheLastTakesWhatsLeft() {
        Coking.Burn b = done();
        int all = b.items(), got = 0;
        for (int beds = 3; beds >= 1; beds--) got += b.draw(beds, 300);
        assertEquals(all, got);
    }

    @Test
    void quenchingTakesLessThanHalfALitreAKgOfCokeFromAThousandDegrees() {
        double kg = Coking.quench(1273.15, 100 * 1100);
        assertTrue(kg > 25 && kg < 50, kg + " kg");
        assertEquals(0, Coking.quench(350, 1e5), 0);
    }

    @Test
    void anOpenDoorLetsMoreInThanTheGap() {
        assertTrue(Coking.doorLoss(1, 1, true) < Coking.doorLoss(1, 1, false));
        assertTrue(Coking.doorLoss(2, 1, false) < Coking.doorLoss(1, 1, false));
        assertTrue(Coking.doorLoss(1, 0, false) > 1e5);
    }

    private static Coking.Burn done() {
        Coking.Burn b = new Coking.Burn();
        b.light(100, Coking.FULL);
        b.volatiles = 0;
        b.coked = 1;
        b.settle();
        return b;
    }

    /**
     * A sealed by-product oven of the game test's size (nine full beds, 3 × 3 × 2) with so many heating
     * walls burning its own gas (cleaned of what it carries), their air set to it: its walls start at
     * a temperature (°C), or it's warmed through its open door first and sealed once they reach 600 °C.
     * Returns {days, coke, walls °C at the end, gas made kg, gas burnt kg}.
     */
    private static double[] sealed(int heaters, double wallsC, boolean warmFirst) {
        int faces = 42, cells = 18;
        Coking.Burn b = new Coking.Burn();
        b.light(9 * Coking.FULL, Coking.FULL);
        double amb = 288.15, t = wallsC + 273.15, w = t, steam = 0, made = 0, burnt = 0, sec = 0;
        double[] flame = new double[heaters];
        java.util.Arrays.fill(flame, amb);
        boolean sealed = !warmFirst;
        while (b.phase == Coking.Phase.BURNING && sec < 10_000) {
            double cap = Math.max(1e4, b.capacity() + cells * 1206.0), air = 0;
            if (!sealed) {
                double dp = Kiln.draught(7, t, amb);
                air = Coking.air(0.503 * Math.sqrt(2 * 1.2 * Math.max(0, dp) / (Coking.doorLoss(1, 1, true) + 1600)), 1, 1);
            }
            b.pace = sealed ? Coking.SEALED_PACE : 1;
            b.step(t, air, 1);
            double raw = sealed ? Coking.raw(b.unburnt, steam)[0] : 0;
            double gas = sealed ? b.unburnt * (1 - Coking.TAR - Coking.AMMONIA - Coking.FORMED_WATER) : 0, given = 0;
            made += gas;
            for (int i = 0; i < heaters; i++) {
                double g = Coking.burns(Math.min(Coking.BURNER, gas / heaters), 0.25);
                double a = Math.max(g * Coking.GAS_AIR * 1.2, 0.003), link = Coking.FLAME_LINK * (flame[i] - w);
                flame[i] += (g * Coking.GAS_HEAT - link - (a + g) * 1200 * (flame[i] - amb)) / Coking.FLAME_HEAT;
                given += link;
                burnt += g;
            }
            t += (b.heat + Coking.fromWalls(faces, w, t) - raw * Coking.RAW_CP * (t - amb) - (t - amb)) / cap;
            double[] r = b.boil(t, cap);
            t = r[0];
            steam = r[1];
            w = Coking.walls(faces, w, t, amb, given, 1);
            b.settle();
            sec++;
            if (!sealed && w >= Coking.IGNITES) sealed = true;
        }
        return new double[]{b.phase == Coking.Phase.DONE ? sec / 1200 : Double.POSITIVE_INFINITY, b.items(), w - 273.15, made, burnt};
    }

    @Test
    void aSealedOvenKeepsItselfHotOnItsOwnGas() {
        // Three heating walls on what the last charge left in its walls: done in under a day, all its
        // coke (none burns), its walls hot enough for the next, some of its gas to spare.
        double[] r = sealed(3, 720, false);
        assertTrue(r[0] < 1, "done after " + r[0] + " days");
        assertTrue(r[1] >= 0.62 * 9 * Coking.FULL, r[1] + " coke");
        assertTrue(r[2] >= 720, "walls left at " + r[2] + " °C");
        assertTrue(r[4] < 0.9 * r[3], "burnt " + r[4] + " of " + r[3] + " kg of gas");
        // Hotter, it cokes sooner and spares more of its gas.
        double[] hot = sealed(3, 950, false);
        assertTrue(hot[0] < r[0] && hot[4] / hot[3] < r[4] / r[3], "hot: " + hot[0] + " days, burnt " + hot[4] + " of " + hot[3]);
    }

    @Test
    void aColdOvenIsWarmedThroughItsDoorThenSealed() {
        // From cold, burnt as a beehive until its walls reach 600 °C: slower and it loses some coke to it,
        // but it's sealed hot enough to carry on on its gas.
        double[] r = sealed(3, 15, true);
        assertTrue(r[0] > 1 && r[0] < 3, "done after " + r[0] + " days");
        assertTrue(r[1] < 0.62 * 9 * Coking.FULL && r[1] > 0.5 * 9 * Coking.FULL, r[1] + " coke");
        assertTrue(r[2] >= 600, "walls left at " + r[2] + " °C");
        // Sealed cold, nothing heats it: it never cokes.
        assertTrue(Double.isInfinite(sealed(3, 15, false)[0]));
    }

    /**
     * A sealed oven a × b × h on its own gas, so many heating walls, its walls starting at a temperature
     * (°C), coked high or low (its heating walls out over LOW_HOLD). Returns {days, coke, gas made kg,
     * gas burnt kg, tar kg, chamber °C at the end}.
     */
    private static double[] sealed(int a, int b, int h, int heaters, double wallsC, boolean low) {
        int faces = 2 * a * b + 2 * h * (a + b), cells = a * b * h;
        Coking.Burn bu = new Coking.Burn();
        bu.light(a * b * Coking.FULL, Coking.FULL, low);
        double amb = 288.15, t = wallsC + 273.15, w = t, steam = 0, made = 0, burnt = 0, sec = 0, tar = 0;
        double[] flame = new double[heaters], s = Coking.shares(low);
        java.util.Arrays.fill(flame, amb);
        while (bu.phase == Coking.Phase.BURNING && sec < 20_000) {
            double cap = Math.max(1e4, bu.capacity() + cells * 1206.0);
            bu.pace = Coking.SEALED_PACE;
            bu.step(t, 0, 1);
            double raw = Coking.raw(bu.unburnt, steam, low)[0];
            double gas = bu.unburnt * (1 - s[0] - s[1] - s[2]), given = 0;
            tar += bu.unburnt * s[0];
            made += gas;
            for (int i = 0; i < heaters; i++) {
                double g = low && t > Coking.LOW_HOLD ? 0 : Coking.burns(Math.min(Coking.BURNER, gas / heaters), 0.25);
                double air = Math.max(g * Coking.GAS_AIR * 1.2, 0.003), link = Coking.FLAME_LINK * (flame[i] - w);
                flame[i] += (g * Coking.GAS_HEAT - link - (air + g) * 1200 * (flame[i] - amb)) / Coking.FLAME_HEAT;
                given += link;
                burnt += g;
            }
            t += (bu.heat + Coking.fromWalls(faces, w, t) - raw * Coking.RAW_CP * (t - amb) - (t - amb)) / cap;
            double[] r = bu.boil(t, cap);
            t = r[0];
            steam = r[1];
            w = Coking.walls(faces, w, t, amb, given, 1);
            bu.settle();
            sec++;
        }
        return new double[]{bu.phase == Coking.Phase.DONE ? sec / 1200 : Double.POSITIVE_INFINITY, bu.items(), made, burnt, tar, t - 273.15};
    }

    @Test
    void cokedLowItGivesMoreTarLessGasAndLessCokeSlower() {
        double[] high = sealed(3, 3, 2, 3, 720, false), low = sealed(3, 3, 2, 3, 720, true);
        assertTrue(low[4] > 2.4 * high[4], "tar " + low[4] + " low, " + high[4] + " high");
        assertTrue(low[2] < 0.55 * high[2], "gas " + low[2] + " low, " + high[2] + " high");
        assertTrue(low[1] < high[1] && low[1] > 0.85 * high[1], "coke " + low[1] + " low, " + high[1] + " high");
        assertTrue(low[0] > 1.2 * high[0] && low[0] < 1.7 * high[0], "days " + low[0] + " low, " + high[0] + " high");
        assertTrue(low[5] < 610, "held at " + low[5] + " °C");
        assertTrue(low[3] < low[2], "it still keeps itself hot on its own gas: burnt " + low[3] + " of " + low[2]);
    }

    @Test
    void aBiggerOvenHeatedInProportionCokesAsFastAndSparesMoreOfItsGas() {
        // A heating wall for every three beds or so: the bigger oven loses less through its walls a kg.
        double[] small = sealed(3, 3, 2, 3, 720, false), big = sealed(7, 7, 2, 12, 720, false);
        assertTrue(Math.abs(big[0] - small[0]) < 0.1 * small[0], "days " + big[0] + " big, " + small[0] + " small");
        double spareSmall = 1 - small[3] / small[2], spareBig = 1 - big[3] / big[2];
        assertTrue(spareBig > spareSmall + 0.08, "spare gas " + spareBig + " big, " + spareSmall + " small");
    }

    @Test
    void itsRawGasCarriesItsTarAmmoniaAndWater() {
        double[] r = Coking.raw(0.032, 0.008);
        assertEquals(0.04, r[0], 1e-12);
        assertEquals(0.032 * Coking.TAR / 0.04, r[1], 1e-12);
        assertEquals((0.032 * Coking.FORMED_WATER + 0.008) / 0.04, r[3], 1e-12);
        assertTrue(r[1] + r[2] + r[3] < 1);
    }

    @Test
    void aChargeThrownIntoAHotOvenDriesOverAMinuteNotInAFlash() {
        Coking.Burn b = new Coking.Burn();
        b.light(144, Coking.FULL);
        double all = b.water, first = b.boil(1300, 1e6)[1], kg = first;
        assertTrue(first <= all / Coking.DRIES + 1e-9, first + " of " + all);
        for (int s = 1; s < Coking.DRIES + 5; s++) kg += b.boil(1300, 1e6)[1];
        assertEquals(all, kg, 1e-6);
    }
}
