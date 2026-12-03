package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThermalNetworkTest {
    @Test
    void twoBodiesMeetAtTheirCapacityWeightedMeanAndKeepTheirHeat() {
        ThermalNetwork t = new ThermalNetwork();
        int hot = t.body(1000, 500), cold = t.body(3000, 300);
        t.link(hot, cold, 50);
        double e = t.energy();
        for (int i = 0; i < 2000; i++) t.step(1);
        assertEquals(350, t.temperature(hot), 1e-6);
        assertEquals(350, t.temperature(cold), 1e-6);
        assertEquals(e, t.energy(), 1e-6);
    }

    @Test
    void aBodyCoolsToTheAirOnItsTimeConstant() {
        ThermalNetwork t = new ThermalNetwork();
        int body = t.body(2000, 400), air = t.fixed(300);
        t.link(body, air, 20); // C/G = 100 s
        for (int i = 0; i < 1000; i++) t.step(0.1);
        assertEquals(300 + 100 * Math.exp(-1), t.temperature(body), 0.1);
    }

    @Test
    void heatInSettlesWhereItAllLeaves() {
        ThermalNetwork t = new ThermalNetwork();
        int body = t.body(500, 300), air = t.fixed(300);
        t.link(body, air, 10);
        t.heat(body, 2000);
        for (int i = 0; i < 500; i++) t.step(5);
        assertEquals(500, t.temperature(body), 1e-6); // 2000 W over 10 W/K
    }

    @Test
    void hugeStepsStayStable() {
        ThermalNetwork t = new ThermalNetwork();
        int a = t.body(1, 1000), b = t.body(1, 0), air = t.fixed(300);
        t.link(a, b, 1e6);
        t.link(b, air, 1e3);
        for (int i = 0; i < 10; i++) t.step(1000);
        assertTrue(Math.abs(t.temperature(a) - 300) < 1 && Math.abs(t.temperature(b) - 300) < 1);
    }
}
