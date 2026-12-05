package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SteamWallTest {
    private static final double C = Boiler.ZERO;

    @Test
    void aBareMainLosesAFewHundredWattsAMetre() {
        // 50 mm, steam at 165 °C (6 bar absolute) in a 15 °C room.
        double[] l = SteamWall.loss(C + 165, Boiler.saturation(C + 165), C + 15, SteamWall.area(1, 0.05));
        assertTrue(l[0] > 200 && l[0] < 400, "" + l[0]);
        // Saturated: all of it condenses, about half a kg an hour a metre.
        assertEquals(l[0] / Boiler.latent(C + 165), l[1], 1e-12);
        assertTrue(l[1] * 3600 > 0.3 && l[1] * 3600 < 0.7, "" + l[1] * 3600);
    }

    @Test
    void superheatedSteamCoolsWithoutCondensing() {
        double[] l = SteamWall.loss(C + 200, 101_325, C + 15, 1);
        assertTrue(l[0] > 0);
        assertEquals(0, l[1]);
    }

    @Test
    void nothingIsLostToWarmerAir() {
        double[] l = SteamWall.loss(C + 15, 101_325, C + 20, 1);
        assertEquals(0, l[0]);
        assertEquals(0, l[1]);
    }
}
