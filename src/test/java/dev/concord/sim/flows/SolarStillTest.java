package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolarStillTest {
    @Test
    void theSunIsHighestAtNoonAndGoneByNightOrUnderARoof() {
        assertEquals(1, SolarStill.sun(6000, false, true), 1e-9);
        assertEquals(0, SolarStill.sun(0, false, true), 1e-9);
        assertEquals(0, SolarStill.sun(18000, false, true), 0);
        assertEquals(0, SolarStill.sun(6000, false, false), 0);
        assertEquals(SolarStill.OVERCAST, SolarStill.sun(24000 + 6000, true, true), 1e-9);
    }

    @Test
    void aTemperateDayGivesAboutFifteenLitres() {
        SolarStill.State s = new SolarStill.State(0, 0, 0, 0);
        double given = 0;
        for (int t = 0; t < 24000; t += 20) {
            s = SolarStill.fill(s, SolarStill.room(s), 0);
            SolarStill.State next = SolarStill.step(s, SolarStill.sun(t, false, true), SolarStill.warmth(0.8), 1);
            given += next.fresh();
            s = new SolarStill.State(next.water(), next.salt(), next.crust(), 0);
        }
        assertEquals(15.3, given, 0.2);
    }

    @Test
    void whatLeavesThePanIsWhatTheDistillateGains() {
        SolarStill.State s = SolarStill.step(new SolarStill.State(20, 0.7, 0, 0), 1, 1, 100);
        assertEquals(4, s.fresh(), 1e-9);
        assertEquals(16, s.water(), 1e-9);
        assertEquals(0.7, s.salt(), 1e-9);
    }

    @Test
    void itStopsWhenItsDistillateHasNowhereToGo() {
        SolarStill.State s = SolarStill.step(new SolarStill.State(20, 0, 0, 9.5), 1, 1, 1000);
        assertEquals(SolarStill.HOLDS, s.fresh(), 1e-9);
        assertEquals(19.5, s.water(), 1e-9);
    }

    @Test
    void saltCrustsOutOncePastWhatTheBrineHoldsAndAllOfItWhenThePanDries() {
        SolarStill.State s = SolarStill.step(new SolarStill.State(2, 1, 0, 0), 1, 1, 25); // 1 kg of water left
        assertEquals(SolarStill.SATURATED, s.salt(), 1e-9);
        assertEquals(1 - SolarStill.SATURATED, s.crust(), 1e-9);
        s = SolarStill.step(s, 1, 1, 1000);
        assertEquals(0, s.water(), 1e-9);
        assertEquals(1, s.crust(), 1e-9);
        assertTrue(s.salt() < 1e-9);
    }

    @Test
    void seaWaterLeavesItsSalt() {
        // 3.5% salt: a pan kept topped up crusts out what it's fed once it's saturated.
        SolarStill.State s = new SolarStill.State(0, 0, 0, 0);
        double fed = 0;
        for (int i = 0; i < 20000; i++) {
            double room = SolarStill.room(s);
            s = SolarStill.fill(s, room * 0.965, room * 0.035);
            fed += room * 0.035;
            SolarStill.State next = SolarStill.step(s, 1, 1, 1);
            s = new SolarStill.State(next.water(), next.salt(), next.crust(), 0);
        }
        assertEquals(fed, s.salt() + s.crust(), 1e-6);
        assertTrue(s.crust() > 10);
    }
}
