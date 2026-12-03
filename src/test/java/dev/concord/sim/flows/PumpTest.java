package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PumpTest {
    private static long c(int x, int y, int z) {
        return FlueGraph.pack(x, y, z);
    }

    private static void run(FluidNetwork n, double seconds) {
        for (int i = 0; i < seconds * 20; i++) n.step(0.05);
    }

    /** A well at y 60 (water 0.5 m over its lowest pipe), pipe up to a pump at 64, pipe on up into a tank at 70. */
    private static PipeGraph.Built lift(double open) {
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 60; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        for (int y = 65; y <= 69; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, y == 67 ? open : 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(0, 70, 0), new PipeGraph.Tank(70, 4, 0, 288, null));
        Map<Long, Long> cells = new HashMap<>();
        for (int y = 70; y < 74; y++) cells.put(c(0, y, 0), c(0, 70, 0));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 64, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(5, 80, 5);
        Map<Long, PipeGraph.Well> wells = Map.of(head, new PipeGraph.Well(61, null));
        Map<Long, Long> wet = Map.of(c(0, 60, 0), head);
        return PipeGraph.build(Fluid.WATER, pipes, tanks, cells, Map.of(), pumps, wells, wet, p -> false, 288);
    }

    @Test
    void aPumpHoldsItsFlowWhateverItLifts() {
        PipeGraph.Built b = lift(1);
        int pump = b.pump.get(c(0, 64, 0)), tank = b.tank.get(c(0, 70, 0));
        double set = Pumping.set(4 * Math.PI, 1000); // 120 rpm: 1 kg/s
        assertEquals(1, set, 1e-9);
        b.net.displacement(pump, set, Pumping.STIFFNESS);
        run(b.net, 30);
        assertEquals(1, b.net.flow(pump), 0.03); // a little slips back past it
        // Lifting from 61 to a tank at 70 and up: about 9 m and the friction, so about 90 kPa.
        double head = b.net.head(pump);
        assertTrue(head > 80e3 && head < 130e3, "" + head);
        assertTrue(b.net.mass(tank) > 25, "" + b.net.mass(tank));
    }

    @Test
    void stoppedItHoldsTheWaterBack() {
        PipeGraph.Built b = lift(1);
        int pump = b.pump.get(c(0, 64, 0)), tank = b.tank.get(c(0, 70, 0));
        b.net.mass(tank, 2000);
        b.net.displacement(pump, 0, Pumping.STIFFNESS);
        run(b.net, 30);
        assertEquals(2000, b.net.mass(tank), 1);
    }

    @Test
    void againstAShutValveItsPressureClimbs() {
        PipeGraph.Built b = lift(0);
        int pump = b.pump.get(c(0, 64, 0));
        b.net.displacement(pump, 1, Pumping.STIFFNESS);
        run(b.net, 5);
        assertTrue(b.net.head(pump) > 3e6, "" + b.net.head(pump));
        assertTrue(Pumping.torque(b.net.head(pump)) > 300);
    }

    @Test
    void itLosesItsFlowPastSevenMetresOfLift() {
        assertEquals(1, Pumping.suction(-5 * 9806.65, 1000), 1e-9);
        assertEquals(0.5, Pumping.suction(-7 * 9806.65, 1000), 1e-9);
        assertEquals(0, Pumping.suction(-9 * 9806.65, 1000), 1e-9);
        assertEquals(1, Pumping.suction(50e3, 1000), 1e-9);
    }

    @Test
    void anAquiferRefillsFastestWhenLow() {
        double r = 0.3;
        assertEquals(0, Aquifer.drop(0), 1e-9);
        assertEquals(Aquifer.DRAWDOWN, Aquifer.drop(Aquifer.STORAGE * 2), 1e-9);
        // Drawing at the recharge rate from empty holds it there; drawing less lets it come back.
        double d = Aquifer.STORAGE;
        for (int i = 0; i < 1000; i++) d = Aquifer.step(d, r, r, 1);
        assertEquals(Aquifer.STORAGE, d, 1);
        double half = Aquifer.step(Aquifer.STORAGE / 2, 0, r, 1);
        assertEquals(Aquifer.STORAGE / 2 - r / 2, half, 1e-6);
        assertEquals(Aquifer.STORAGE / 2 * Math.exp(-r * 3600 / Aquifer.STORAGE), Aquifer.rest(Aquifer.STORAGE / 2, r, 3600), 1e-6);
        // Wet biomes have shallow, quick water; dry ones deep, slow water.
        Aquifer.Site wet = Aquifer.site(0.5, 1), dry = Aquifer.site(0.5, 0);
        assertTrue(wet.depth() < 5 && dry.depth() > 25, wet + " " + dry);
        assertTrue(wet.recharge() > 5 * dry.recharge());
    }

    @Test
    void aPumpOnAWellHeadDrawsUpThroughItAndSpills() {
        // Water at 61.5; pipes at 61 to 63 in the shaft, the head at 64 (a riser), the pump on it at 65, an end at 66 spilling up.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 61; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        pipes.put(c(0, 64, 0), new PipeGraph.Cell(0.05, 1, true));
        pipes.put(c(1, 64, 0), new PipeGraph.Cell(0.05, 1)); // beside the head: a riser doesn't join sideways
        pipes.put(c(0, 66, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 65, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(0, 64, 0);
        Map<Long, PipeGraph.Well> wells = Map.of(head, new PipeGraph.Well(61.5, null));
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, Map.of(), Map.of(), Map.of(), pumps, wells, Map.of(c(0, 61, 0), head),
                q -> q == c(0, 67, 0) || q == c(2, 64, 0), 288);
        int pump = b.pump.get(c(0, 65, 0));
        b.net.displacement(pump, 1, Pumping.STIFFNESS);
        run(b.net, 20);
        assertEquals(1, b.net.flow(pump), 0.03);
        assertEquals(1, b.net.flow(b.spills.get(c(0, 67, 0))), 0.03);
        for (List<Long> path : b.path.values()) for (long q : path) assertTrue(q > 0, "a stand-in in a drawn path");
    }
}
