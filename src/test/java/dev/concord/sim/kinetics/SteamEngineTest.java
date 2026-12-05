package dev.concord.sim.kinetics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SteamEngineTest {
    private static final double ATM = 101_325, P600 = 600e3 + ATM, HOT = 273.15 + 165;

    @Test
    void aSmallCylinderGivesAbout490NmAt600kPa() {
        double t = SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0);
        assertTrue(t > 440 && t < 540, "" + t);
        double big = SteamEngine.meanTorque(SteamEngine.Size.LARGE, P600, ATM, 1 / 3.0);
        assertTrue(big > 1050 && big < 1250, "" + big);
    }

    @Test
    void itUsesAboutFifteenKgOfSteamAKwh() {
        double w = 120 * 2 * Math.PI / 60;
        double kw = SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0) * w / 1000;
        double kgPerHour = SteamEngine.perTurn(SteamEngine.Size.SMALL, P600, HOT, 1 / 3.0) * 120 * 60;
        double rate = kgPerHour / kw;
        assertTrue(rate > 10 && rate < 22, "" + rate + " kg/kWh");
    }

    @Test
    void earlierCutoffSavesSteamButGivesLessTorque() {
        double early = SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 0.25), late = SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 0.75);
        assertTrue(late > early);
        double earlyRate = SteamEngine.perTurn(SteamEngine.Size.SMALL, P600, HOT, 0.25) / early;
        double lateRate = SteamEngine.perTurn(SteamEngine.Size.SMALL, P600, HOT, 0.75) / late;
        assertTrue(earlyRate < lateRate, "steam a N·m: early " + earlyRate + ", late " + lateRate);
    }

    @Test
    void steamNoBetterThanTheExhaustGivesNothing() {
        assertEquals(0, SteamEngine.meanTorque(SteamEngine.Size.SMALL, ATM, ATM, 1 / 3.0));
    }

    @Test
    void oneCylinderHasDeadCentresAndTwoQuarteredDoNot() {
        double mean = 400;
        assertEquals(0, SteamEngine.at(mean, 0), 1e-9);
        assertEquals(0, SteamEngine.at(mean, Math.PI), 1e-9);
        // Averaged round a turn it gives its mean.
        double sum = 0;
        int n = 3600;
        for (int i = 0; i < n; i++) sum += SteamEngine.at(mean, 2 * Math.PI * i / n);
        assertEquals(mean, sum / n, 0.5);
        // Two set π/2 apart never give less than about seven tenths of their mean together.
        double least = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            least = Math.min(least, SteamEngine.at(mean, a + SteamEngine.phase(0, 2)) + SteamEngine.at(mean, a + SteamEngine.phase(1, 2)));
        }
        assertTrue(least > 0.69 * 2 * mean, "" + least);
    }

    @Test
    void theGovernorShutsOverTheLastQuarterOfItsSpeed() {
        assertEquals(1, SteamEngine.throttle(0, 12), 1e-12);
        assertEquals(1, SteamEngine.throttle(9, 12), 1e-12);
        assertEquals(0.5, SteamEngine.throttle(10.5, 12), 1e-12);
        assertEquals(0, SteamEngine.throttle(13, 12), 1e-12);
        assertEquals(1, SteamEngine.throttle(50, 0), 1e-12); // none fitted
    }

    private static double rad(double rpm) {
        return rpm * 2 * Math.PI / 60;
    }

    /** Where push meets what it loses with speed and its bed's friction (rpm): an engine with nothing on it. */
    private static double unloaded(double set) {
        double w = 0;
        for (double rpm = 1; rpm < 2000; rpm += 1) {
            double t = SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0, rad(rpm), set);
            if (t < SteamEngine.viscous(SteamEngine.Size.SMALL) * rad(rpm) + 15) return rpm;
        }
        return w;
    }

    @Test
    void withoutAGovernorSteamRisesWithSpeedAndLevelsOff() {
        double last = 0;
        for (double rpm = 30; rpm <= 600; rpm += 30) {
            double s = SteamEngine.perSecond(SteamEngine.Size.SMALL, P600, ATM, HOT, 1 / 3.0, rad(rpm), 0);
            assertTrue(s > last, "steam fell at " + rpm + " rpm");
            last = s;
        }
        double at300 = SteamEngine.perSecond(SteamEngine.Size.SMALL, P600, ATM, HOT, 1 / 3.0, rad(300), 0);
        assertTrue(last / at300 < 1.45, "still climbing steeply: " + last / at300); // twice the speed, 1.4 times the steam
        // The push a turn falls with speed.
        assertTrue(SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0, rad(300), 0)
                < SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0, rad(60), 0));
    }

    @Test
    void anUngovernedEngineWithNothingOnItTopsOutAt400To500Rpm() {
        double rpm = unloaded(0);
        assertTrue(rpm > 380 && rpm < 520, rpm + " rpm");
    }

    @Test
    void aGovernedEngineHoldsJustUnderItsSetting() {
        double rpm = unloaded(rad(120));
        assertTrue(rpm > 105 && rpm <= 120, rpm + " rpm");
    }

    @Test
    void theSlopeIsTheCurvesOwn() {
        double w = rad(100), h = 1e-4;
        double numeric = (SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0, w + h, 0)
                - SteamEngine.meanTorque(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0, w - h, 0)) / (2 * h);
        assertEquals(numeric, SteamEngine.slope(SteamEngine.Size.SMALL, P600, ATM, 1 / 3.0, w, 0), Math.abs(numeric) * 0.02);
        assertTrue(numeric < 0);
    }
}
