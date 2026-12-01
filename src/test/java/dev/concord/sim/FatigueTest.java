package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FatigueTest {
    private static final Fatigue.Params P = new Fatigue.Params(8, 1, 4, 0.5, 8, 0.04, 0.4, 40, 3, 0.25, 0.5);

    @Test
    void overtimeBuildsFatigue() {
        assertEquals(4, Fatigue.afterDay(0, 12, P), 1e-9);
        assertEquals(10, Fatigue.afterDay(6, 12, P), 1e-9);
    }

    @Test
    void restNeverGoesBelowZero() {
        assertEquals(0, Fatigue.afterDay(0, 8, P), 1e-9);
        assertEquals(0, Fatigue.afterDay(0, 0, P), 1e-9);
        assertEquals(6, Fatigue.afterDay(10, 8, P), 1e-9);
        assertEquals(5, Fatigue.afterDay(10, 6, P), 1e-9);
    }

    @Test
    void aDayALittleOverTheBaselineIsANormalDay() {
        assertEquals(6, Fatigue.afterDay(10, 8.4, P), 1e-9);
        assertEquals(6, Fatigue.afterDay(10, 8.5, P), 1e-9);
        assertEquals(10.6, Fatigue.afterDay(10, 8.6, P), 1e-9);
        Fatigue.Params old = new Fatigue.Params(8, 1, 4, 0.5, 8, 0.04, 0.4, 40, 3, 0.25, Double.NaN);
        assertEquals(10.4, Fatigue.afterDay(10, 8.4, old), 1e-9);
        assertEquals(6, Fatigue.afterDay(10, 8, old), 1e-9);
    }

    @Test
    void workOnlyAddsOvertimeAndNeverRests() {
        // An hour of work adds gainPerHour × how tiring it is, × the night factor in antisocial hours.
        assertEquals(8, Fatigue.afterWorking(0, 0, 8, 1, false, 1.5, 0.25, P), 1e-9);
        assertEquals(4.8, Fatigue.afterWorking(0, 0, 8, 0.6, false, 1.5, 0.25, P), 1e-9);
        assertEquals(12, Fatigue.afterWorking(0, 0, 8, 1, true, 1.5, 0.25, P), 1e-9);
        assertEquals(10.5, Fatigue.afterWorking(10, 2, 0.5, 1, false, 1.5, 0.25, P), 1e-9);
        assertEquals(10, Fatigue.afterWorking(10, 0, -3, 1, true, 1.5, 0.25, P), 1e-9);
        assertEquals(10, Fatigue.afterWorking(10, 0, 3, -1, true, 1.5, 0.25, P), 1e-9);
        assertEquals(10, Fatigue.afterWorking(10, 0, 3, 1, true, -2, 0.25, P), 1e-9);
        assertEquals(40, Fatigue.afterWorking(39, 0, 24, 1, false, 1.5, 0.25, P), 1e-9);
        Fatigue.Params half = new Fatigue.Params(8, 0.5, 4, 0.5, 8, 0.04, 0.4, 40, 3, 0.25, 0.5);
        assertEquals(4, Fatigue.afterWorking(0, 0, 8, 1, false, 1.5, 0.25, half), 1e-9);
        // Past the baseline since they last slept it gets harder: hour 9 at 1.125 on average, hour 10 at 1.375.
        assertEquals(1.125, Fatigue.afterWorking(0, 8, 1, 1, false, 1.5, 0.25, P), 1e-9);
        assertEquals(1.375, Fatigue.afterWorking(0, 9, 1, 1, false, 1.5, 0.25, P), 1e-9);
        assertEquals(10.5, Fatigue.afterWorking(0, 0, 10, 1, false, 1.5, 0.25, P), 1e-9);
        assertEquals(10.5, Fatigue.afterWorking(0, -4, 10, 1, false, 1.5, 0.25, P), 1e-9);
        assertEquals(10, Fatigue.afterWorking(0, 0, 10, 1, false, 1.5, -1, P), 1e-9);
        assertEquals(2.125, Fatigue.afterWorking(0, 7, 2, 1, false, 1.5, 0.25, P), 1e-9);
    }

    @Test
    void nightWorkTakesFromTheWorkFactorByItsShare() {
        assertEquals(1, Fatigue.workFactor(0, 0, 0.5, P), 1e-9);
        assertEquals(0.5, Fatigue.workFactor(0, 1, 0.5, P), 1e-9);
        assertEquals(0.625, Fatigue.workFactor(0, 0.75, 0.5, P), 1e-9);
        assertEquals(0.25, Fatigue.workFactor(5, 1, 0.5, P), 1e-9);
        assertEquals(0.5, Fatigue.workFactor(0, 3, 0.5, P), 1e-9);
        assertEquals(1, Fatigue.workFactor(0, -1, 0.5, P), 1e-9);
        assertEquals(1, Fatigue.workFactor(0, 1, -2, P), 1e-9);
        assertEquals(0, Fatigue.workFactor(0, 1, 3, P), 1e-9);
    }

    @Test
    void effortIsPlainHoursUpToTheBaselineThenGrows() {
        assertEquals(0, Fatigue.effort(3, 3, 8, 0.25), 1e-9);
        assertEquals(0, Fatigue.effort(5, 3, 8, 0.25), 1e-9);
        assertEquals(3, Fatigue.effort(2, 5, 8, 0.25), 1e-9);
        assertEquals(1.125, Fatigue.effort(8, 9, 8, 0.25), 1e-9);
        assertEquals(2.125, Fatigue.effort(7, 9, 8, 0.25), 1e-9);
        assertEquals(1.375, Fatigue.effort(9, 10, 8, 0.25), 1e-9);
        assertEquals(2, Fatigue.effort(8, 10, 8, 0), 1e-9);
    }

    @Test
    void sleepComesOffInWholeBlocks() {
        assertEquals(0, Fatigue.blocksSlept(0, 3.9, 4));
        assertEquals(1, Fatigue.blocksSlept(3.9, 4, 4));
        assertEquals(1, Fatigue.blocksSlept(0, 7.9, 4));
        assertEquals(2, Fatigue.blocksSlept(0, 8, 4));
        assertEquals(0, Fatigue.blocksSlept(4, 7.9, 4));
        assertEquals(0, Fatigue.blocksSlept(0, 10, 0));
        assertEquals(6, Fatigue.afterSleep(10, 2, 2), 1e-9);
        assertEquals(0, Fatigue.afterSleep(3, 2, 2), 1e-9);
    }

    @Test
    void fatigueIsCapped() {
        assertEquals(40, Fatigue.afterDay(39, 24, P), 1e-9);
    }

    @Test
    void efficiencyHoldsThenFallsToTheFloor() {
        assertEquals(1, Fatigue.efficiency(0, P), 1e-9);
        assertEquals(1, Fatigue.efficiency(8, P), 1e-9);
        assertEquals(0.8, Fatigue.efficiency(13, P), 1e-9);
        assertEquals(0.4, Fatigue.efficiency(40, P), 1e-9);
    }

    @Test
    void aSprintPaysOffAndARunOfLongDaysDoesNot() {
        double f = 0, sprint = 0, sustained = 0;
        for (int day = 0; day < 10; day++) {
            double out = 12 * Fatigue.efficiency(f, P);
            if (day < 3) sprint += out;
            sustained += out;
            f = Fatigue.afterDay(f, 12, P);
        }
        assertTrue(sprint > 3 * 8, "three long days beat three normal ones");
        assertTrue(sustained < 10 * 8, "ten long days lose to ten normal ones");
    }

    @Test
    void strainBuildsOverTheThresholdAndCostsWorkAfterTheGrace() {
        assertEquals(1, Fatigue.strainAfterDay(0, 9, P));
        assertEquals(0, Fatigue.strainAfterDay(1, 8.8, 1, P));
        assertEquals(0, Fatigue.strainAfterDay(1, 9, 1, P));
        assertEquals(2, Fatigue.strainAfterDay(1, 9.1, 1, P));
        assertEquals(2, Fatigue.strainAfterDay(1, 8.1, -3, P));
        assertEquals(0, Fatigue.strainAfterDay(1, 7, -3, P));
        assertEquals(0, Fatigue.strainAfterDay(1, 8, P));
        assertEquals(0, Fatigue.strainAfterDay(0, 0, P));
        assertEquals(1, Fatigue.workFactor(3, P), 1e-9);
        assertEquals(0.75, Fatigue.workFactor(4, P), 1e-9);
        assertEquals(0, Fatigue.workFactor(9, P), 1e-9);
    }

    @Test
    void loyaltyBands() {
        Loyalty.Effects e = new Loyalty.Effects(1.1, 0.01, 0.8);
        assertEquals(1.15, Loyalty.productivity(105, e), 1e-9);
        assertEquals(1.1, Loyalty.productivity(100, e), 1e-9);
        assertEquals(1.0, Loyalty.productivity(70, e), 1e-9);
        assertEquals(0.8, Loyalty.productivity(50, e), 1e-9);
    }
}
