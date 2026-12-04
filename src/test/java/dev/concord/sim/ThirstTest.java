package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThirstTest {
    @Test
    void aDaysSittingsAddUpToADaysWater() {
        // Three sittings eight hours apart: a third of a day's water each.
        double total = 0;
        long last = 0;
        for (long now : new long[]{8000, 16000, 24000}) {
            total += Thirst.wanted(now, last);
            last = now;
        }
        assertEquals(Thirst.LITRES_A_DAY, total, 1e-9);
    }

    @Test
    void thirstStopsBuildingAtADays() {
        assertEquals(Thirst.LITRES_A_DAY, Thirst.wanted(10 * 24000, 0), 1e-9);
        assertEquals(Thirst.FIRST, Thirst.wanted(5000, -1), 1e-9); // never drank here
        assertEquals(Thirst.FIRST, Thirst.wanted(5000, 9000), 1e-9); // a clock set back
        assertEquals(0, Thirst.wanted(5000, 5000), 0);
    }

    @Test
    void enoughWaterGivesEveryoneWhatTheyWant() {
        assertArrayEquals(new double[]{5, 10, 0}, Thirst.pour(new double[]{5, 10, 0}, 100), 1e-12);
    }

    @Test
    void shortWaterIsSharedEvenlyByWant() {
        double[] got = Thirst.pour(new double[]{5, 10, 5}, 10);
        assertArrayEquals(new double[]{2.5, 5, 2.5}, got, 1e-12);
        assertEquals(0.5, Thirst.met(got[1], 10), 1e-12);
        assertArrayEquals(new double[]{0, 0}, Thirst.pour(new double[]{5, 10}, 0), 0);
    }

    @Test
    void theFactorIsTheAverageAndNobodyStartsThirsty() {
        assertEquals(1, Thirst.factor(new double[0]), 0);
        assertEquals(0.5, Thirst.factor(new double[]{1, 0, 0.5, 0.5}), 1e-12);
        assertEquals(1, Thirst.met(0, 0), 0);
    }

    @Test
    void goingWithoutWaterOnlyNudgesLoyalty() {
        assertEquals(100, new Loyalty.Factors(1, 1, 1, 1, 1).score(), 1e-9);
        assertEquals(100, Loyalty.Factors.amenitiesMet(1, 1, 1, 1).score(), 1e-9); // where there's no water to count, it's met
        double dry = new Loyalty.Factors(1, 1, 1, 1, 0).score();
        assertEquals(100 - Loyalty.WATER, dry, 1e-9);
        assertTrue(Loyalty.band(dry) == Loyalty.Band.CONTENT, "no water alone never unsettles anyone");
        assertEquals(98, new Loyalty.Factors(1, 1, 1, 1, 0.5).score(), 1e-9);
    }

    @Test
    void aTankLastsItsVillagersSoLong() {
        assertEquals(2.5, Thirst.days(1000, 20), 1e-12); // a full tank block and twenty villagers
        assertTrue(Double.isInfinite(Thirst.days(1000, 0)));
    }
}
