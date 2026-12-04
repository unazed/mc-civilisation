package dev.concord.sim.wind;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SailsTest {
    /** A mill's front pointing straight into a wind from this bearing. */
    private static double[] into(double from) {
        double[] t = Wind.toward(from);
        return new double[]{-t[0], -t[1]};
    }

    @Test
    void everySailsLeverIsCounted() {
        assertEquals(4, Sails.leverSum(1), 1e-12);
        assertEquals(4 * (1 + 2 + 3), Sails.leverSum(3), 1e-12);
    }

    @Test
    void facingTheWindItTakesAllOfIt() {
        double from = 1.1;
        double[] f = into(from);
        assertEquals(4, Sails.head(4, from, f[0], f[1], 10), 1e-9);
    }

    @Test
    void sideOnOrFromBehindItTakesNone() {
        double from = 0.4;
        double[] f = into(from);
        assertEquals(0, Sails.head(4, from, -f[1], f[0], 10), 1e-9); // side-on
        assertEquals(0, Sails.head(4, from, -f[0], -f[1], 10), 1e-9); // from behind
    }

    @Test
    void aQuarterOffItTakesTheWindsShareAtItsFront() {
        double from = 0.4, off = Math.toRadians(45);
        double[] f = into(from + off);
        assertEquals(4 * Math.cos(off), Sails.head(4, from, f[0], f[1], 10), 1e-9);
    }

    @Test
    void aStormGivesNoMoreThanTheStrongestFairWind() {
        double from = 2;
        double[] f = into(from);
        double fair = Wind.fair(10);
        assertEquals(fair, Sails.head(fair * Wind.THUNDER, from, f[0], f[1], 10), 1e-9);
        assertEquals(Sails.stall(fair, 4), Sails.stall(Sails.head(30, from, f[0], f[1], 10), 4), 1e-9);
    }

    @Test
    void torqueGoesWithTheWindSquaredAndTheSailsLevers() {
        assertEquals(0.5 * Sails.RHO * 25 * Sails.leverSum(3), Sails.stall(5, 3), 1e-9);
        assertEquals(4 * Sails.stall(3, 3), Sails.stall(6, 3), 1e-9);
        assertTrue(Sails.stall(5, 4) > Sails.stall(5, 3));
        assertEquals(0, Sails.stall(0, 3), 1e-12);
    }

    @Test
    void itFreewheelsWithItsTipsAtTheTipRatio() {
        for (int arms = 1; arms <= 6; arms++) {
            for (double head : new double[]{1, 4, 7}) {
                double speed = Sails.stall(head, arms) / Sails.drag(head, arms); // rad/s where drive = drag × speed
                assertEquals(Sails.TIP_RATIO * head, speed * (arms + 0.5), 1e-9);
            }
        }
        assertEquals(0, Sails.drag(0, 3), 1e-12);
    }

    @Test
    void shelterTakesTheMostRightByTheMillAndNothingPastItsReach() {
        assertEquals(1, Sails.ray(0), 1e-12); // nothing upwind
        assertEquals(1 - Sails.SHELTERED, Sails.ray(1), 1e-12);
        for (int d = 1; d < Sails.SHELTER; d++) assertTrue(Sails.ray(d) < Sails.ray(d + 1));
        assertTrue(Sails.ray(Sails.SHELTER) < 1);
        assertEquals(1, Sails.ray(Sails.SHELTER + 1), 1e-12);
    }

    @Test
    void aMillWalledInUpwindKeepsMostOfItsWind() {
        // Soft on purpose: the worst shelter still leaves 60% of the wind, so over a third of the torque.
        double open = Sails.stall(5, 3), walled = Sails.stall(5 * Sails.ray(1), 3);
        assertEquals(0.36, walled / open, 1e-9);
    }
}
