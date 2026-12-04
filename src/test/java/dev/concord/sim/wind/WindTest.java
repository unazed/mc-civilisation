package dev.concord.sim.wind;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindTest {
    @Test
    void theSameSeedBlowsTheSame() {
        Wind a = new Wind(42), b = new Wind(42);
        assertEquals(a.prevailing(), b.prevailing(), 0);
        assertEquals(a.speed(120, -300, 30, 3.4, 77, 0, 0), b.speed(120, -300, 30, 3.4, 77, 0, 0), 0);
    }

    @Test
    void itStaysNearItsPrevailingDirection() {
        Wind w = new Wind(7);
        double most = 0;
        for (double day = 0; day < 200; day += 0.37) {
            for (int x = -2000; x <= 2000; x += 500) {
                double off = Math.abs(Math.IEEEremainder(w.from(x, -x, day) - w.prevailing(), Math.PI * 2));
                most = Math.max(most, off);
            }
        }
        assertTrue(most <= Wind.VEER + Wind.WOBBLE + 1e-9, "veered " + Math.toDegrees(most));
        assertTrue(most > Wind.VEER / 2, "it should veer some");
    }

    @Test
    void placeAndGustsAreSmall() {
        Wind w = new Wind(99);
        double lo = 2, hi = 0;
        for (int x = -5000; x <= 5000; x += 97) {
            for (int z = -5000; z <= 5000; z += 389) {
                double l = w.local(x, z, 1.5);
                lo = Math.min(lo, l);
                hi = Math.max(hi, l);
                double g = w.gust(x, z, x * 0.01 + z);
                assertTrue(Math.abs(g - 1) <= Wind.GUST + 1e-12);
            }
        }
        assertTrue(lo >= 1 - Wind.LOCAL - 1e-12 && hi <= 1 + Wind.LOCAL + 1e-12);
        assertTrue(hi - lo > Wind.LOCAL, "the place should matter a little: " + lo + " to " + hi);
    }

    @Test
    void theDaysWindStaysInItsRangeAndWeatherRaisesIt() {
        Wind w = new Wind(3);
        for (double day = 0; day < 100; day += 0.13) {
            double v = w.base(day, 0, 0);
            assertTrue(v >= Wind.CALM - 1e-9 && v <= Wind.BREEZY + 1e-9);
            assertEquals(v * Wind.RAIN, w.base(day, 1, 0), 1e-9);
            assertEquals(v * Wind.THUNDER, w.base(day, 1, 1), 1e-9);
        }
    }

    @Test
    void higherIsWindierByTheSeventhRoot() {
        assertEquals(1, Wind.height(Wind.REF), 1e-12);
        assertEquals(Math.pow(2, 1.0 / 7), Wind.height(2 * Wind.REF), 1e-12);
        assertEquals(Wind.height(1), Wind.height(-5), 0);
    }

    @Test
    void bearingsAreCompassOnes() {
        double[] fromNorth = Wind.toward(0), fromEast = Wind.toward(Math.PI / 2);
        assertEquals(0, fromNorth[0], 1e-12);
        assertEquals(1, fromNorth[1], 1e-12); // from the north, it blows south (+z)
        assertEquals(-1, fromEast[0], 1e-12);
        assertEquals(4, Wind.point(Math.PI));
        assertEquals(7, Wind.point(Math.toRadians(-45)));
        assertEquals(0, Wind.point(Math.toRadians(350)));
    }

    @Test
    void sailsSpillWhatAStormAddsButKeepEveryFairWind() {
        Wind w = new Wind(42);
        for (double above : new double[]{1, 64, 200}) {
            double worst = 0;
            for (int d = 0; d < 400; d++) {
                for (int i = 0; i < 20; i++) {
                    // No fair wind is ever cut...
                    double fair = w.speed(i * 97, i * 31, above, d / 4.0, d * 7 + i, 0, 0);
                    assertEquals(fair, Wind.taken(fair, above), 1e-12);
                    // ...and a thunderstorm never gives more than the best fair day.
                    worst = Math.max(worst, Wind.taken(w.speed(i * 97, i * 31, above, d / 4.0, d * 7 + i, 1, 1), above));
                }
            }
            assertTrue(worst <= Wind.fair(above) + 1e-12);
            assertTrue(worst > Wind.BREEZY * Wind.height(above) * 0.9, "a storm still blows hard: " + worst);
        }
    }
}
