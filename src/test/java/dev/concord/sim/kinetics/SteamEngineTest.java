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
    void theGovernorShutsAtItsSpeed() {
        assertEquals(1, SteamEngine.throttle(0, 12), 1e-12);
        assertEquals(0.5, SteamEngine.throttle(6, 12), 1e-12);
        assertEquals(0, SteamEngine.throttle(13, 12), 1e-12);
        assertEquals(1, SteamEngine.throttle(50, 0), 1e-12); // none fitted
    }
}
