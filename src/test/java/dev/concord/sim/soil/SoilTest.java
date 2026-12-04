package dev.concord.sim.soil;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoilTest {
    private static final Soil.Climate DESERT = new Soil.Climate(0, 2), PLAINS = new Soil.Climate(0.4, 0.8), SWAMP = new Soil.Climate(0.9, 0.8);

    /** A plot's mean level and growth over many ticks, raining a share of the time in spells. */
    private static double[] run(Soil.Climate c, int held, double irrigation, double rainShare, long seed) {
        Random r = new Random(seed);
        int level = Soil.MOIST, ticks = 200_000;
        double levels = 0, growth = 0;
        boolean raining = false;
        for (int i = 0; i < ticks; i++) {
            // Spells about a day long (18 ticks), so often that it rains the share of the time asked.
            if (i % 18 == 0) raining = r.nextDouble() < rainShare;
            double in = irrigation + (raining ? Soil.rain(c) : 0), out = Soil.drink(1, true) + c.evaporation();
            level = Soil.step(level, new Soil.Flows(in, out), held, r.nextDouble());
            levels += level;
            growth += Soil.growth(level);
        }
        return new double[]{levels / ticks, growth / ticks};
    }

    @Test
    void aCropGrowsBestOnMoistSoilAndNeverFasterThanThat() {
        for (int level = 0; level <= Soil.FULL; level++) assertTrue(Soil.growth(level) <= 1 && Soil.growth(level) > 0);
        for (int level = Soil.MOIST; level <= Soil.WET; level++) assertEquals(1, Soil.growth(level), 1e-9);
        assertTrue(Soil.growth(Soil.DRY) < Soil.growth(2) && Soil.growth(2) < Soil.growth(3) && Soil.growth(3) < 1);
        assertTrue(Soil.growth(Soil.FULL) < 1); // waterlogged
    }

    @Test
    void climatesGoFromAridToHumid() {
        assertEquals(0, DESERT.humidity(), 1e-9);
        assertTrue(PLAINS.humidity() > 0.3 && PLAINS.humidity() < 0.6, "" + PLAINS.humidity());
        assertTrue(SWAMP.humidity() > 0.9);
        assertTrue(DESERT.evaporation() > 2 * PLAINS.evaporation() && PLAINS.evaporation() > SWAMP.evaporation());
        assertEquals(1, DESERT.reach());
        assertEquals(2, PLAINS.reach());
        assertEquals(4, SWAMP.reach());
    }

    @Test
    void aMadeUpClimateRunsFromAridToHumid() {
        assertEquals(0, Soil.made(-1, 1).humidity(), 1e-9);
        assertTrue(Soil.made(1, -1).humidity() > 0.95);
        double middling = Soil.made(0, 0).humidity();
        assertTrue(middling > 0.3 && middling < 0.7, "" + middling);
        assertTrue(Soil.made(0, 1).evaporation() > Soil.made(0, -1).evaporation());
    }

    @Test
    void waterNearbyHoldsSoilLessWetAndLessFarWhereItsDry() {
        // Beside water a plot is at least moist anywhere; further off only where it's humid.
        assertEquals(Soil.MOIST, DESERT.held(1));
        assertEquals(Soil.DRY, DESERT.held(2));
        assertEquals(Soil.DRY, DESERT.ground());
        assertTrue(PLAINS.ground() > Soil.DRY && PLAINS.ground() < Soil.MOIST, "" + PLAINS.ground());
        assertEquals(Soil.MOIST, SWAMP.ground());
        assertTrue(PLAINS.held(1) >= Soil.MOIST && PLAINS.held(2) > PLAINS.ground() && PLAINS.held(2) < PLAINS.held(1));
        assertEquals(PLAINS.ground(), PLAINS.held(3));
        assertEquals(Soil.WET, SWAMP.held(1));
        assertTrue(SWAMP.held(4) >= Soil.MOIST - 1 && SWAMP.held(4) <= SWAMP.held(1));
        assertEquals(SWAMP.ground(), SWAMP.held(5));
        for (Soil.Climate c : new Soil.Climate[]{DESERT, PLAINS, SWAMP}) {
            for (int d = 1; d < c.reach(); d++) assertTrue(c.held(d + 1) <= c.held(d));
            assertTrue(c.held(1) < Soil.FULL); // water beside a plot never waterlogs it
        }
    }

    @Test
    void aPlotBesideWaterStaysWhereTheWaterHoldsIt() {
        // No rain: the water alone keeps it at its level, in a desert too.
        assertEquals(Soil.MOIST, run(DESERT, DESERT.held(1), 0, 0, 1)[0], 0.3);
        assertTrue(run(DESERT, DESERT.held(1), 0, 0, 1)[1] > 0.9);
        assertEquals(Soil.WET, run(SWAMP, SWAMP.held(1), 0, 0, 2)[0], 0.3);
    }

    @Test
    void withNoWaterADesertPlotIsDryAndAPlainsOneGetsByOnRain() {
        double[] desert = run(DESERT, DESERT.held(0), 0, 0.2, 3), plains = run(PLAINS, PLAINS.held(0), 0, 0.2, 4), swamp = run(SWAMP, SWAMP.held(0), 0, 0.2, 5);
        assertTrue(desert[1] < 0.2, "" + desert[1]); // rain adds nothing where none falls
        assertTrue(plains[1] > 0.6 && plains[1] < 0.9, "" + plains[1]); // short in the dry spells
        assertTrue(swamp[1] > 0.9 && swamp[1] > plains[1], swamp[1] + " " + plains[1]);
    }

    @Test
    void irrigationMakesUpWhatsShortAndTooMuchWaterlogs() {
        // What a desert plot loses a tick, put back: moist, at full growth.
        double lost = Soil.drink(1, true) + DESERT.evaporation();
        double[] enough = run(DESERT, 0, lost, 0, 6);
        assertTrue(enough[1] > 0.85, "" + enough[1]);
        // Short of it, the soil settles drier and the crop slower, by degrees: no cliff.
        double half = run(DESERT, DESERT.held(0), lost / 2, 0, 10)[1], most = run(DESERT, DESERT.held(0), 0.75 * lost, 0, 11)[1];
        assertTrue(half > 0.4 && half < 0.65, "" + half);
        assertTrue(most > 0.7 && most < 0.95 && most > half, "" + most);
        // Twice it does no harm (wet soil sheds what it can't take); five times and it's sodden some of the time.
        assertTrue(run(DESERT, 0, 2 * lost, 0, 12)[1] > 0.95);
        double[] drowned = run(DESERT, 0, 5 * lost, 0, 7);
        assertTrue(drowned[0] > 6 && drowned[1] < 0.97 && drowned[1] > 0.8, drowned[0] + " " + drowned[1]);
        // Litres to levels: 4 L on one plot is a level; shared among plots.
        assertEquals(1, Soil.irrigated(4, 1), 1e-9);
        assertEquals(0.25, Soil.irrigated(8, 8), 1e-9);
        assertEquals(0, Soil.irrigated(8, 0), 1e-9);
    }

    @Test
    void aLevelMovesByWholeLevelsAndByChanceForThePart() {
        Soil.Flows losing = new Soil.Flows(0, 0.25);
        assertEquals(4, Soil.step(4, losing, 0, 0.1)); // a quarter of a level: it goes one time in four
        assertEquals(3, Soil.step(4, losing, 0, 0.9));
        assertEquals(Soil.DRY, Soil.step(Soil.DRY, losing, 0, 0));
        assertEquals(Soil.DRY, Soil.step(0, losing, 0, 0.99)); // farmland just taken on, bone dry
        assertEquals(Soil.FULL, Soil.step(Soil.FULL, new Soil.Flows(2, 0), 0, 0.5));
        // Seeping draws it up to what it's held at, never past.
        assertEquals(5, Soil.step(4, new Soil.Flows(0, 0), 5, 0.4));
        assertEquals(5, Soil.step(5, new Soil.Flows(0, 0), 5, 0.4));
        // Sodden soil drains.
        assertEquals(Soil.FULL - 1, Soil.step(Soil.FULL, new Soil.Flows(0, 0), 0, 0.6));
    }

    @Test
    void theSettledSharesMatchWhatAPlotDoes() {
        for (Soil.Climate c : new Soil.Climate[]{DESERT, PLAINS, SWAMP}) {
            Soil.Flows dry = new Soil.Flows(0, Soil.drink(1, true) + c.evaporation());
            double[] shares = Soil.settled(dry, dry, 0, c.held(1));
            double sum = 0;
            for (double s : shares) sum += s;
            assertEquals(1, sum, 1e-6);
            assertEquals(run(c, c.held(1), 0, 0, 8)[1], Soil.growth(shares), 0.03);
        }
        // With irrigation and no water nearby.
        Soil.Flows fed = new Soil.Flows(0.15, Soil.drink(1, true) + PLAINS.evaporation());
        assertEquals(run(PLAINS, 0, 0.15, 0, 9)[1], Soil.growth(Soil.settled(fed, fed, 0, 0)), 0.03);
    }
}
