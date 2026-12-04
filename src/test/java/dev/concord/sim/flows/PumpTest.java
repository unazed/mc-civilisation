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
        return lift(open, 61, 0.05);
    }

    /** As above with the well's water at a height (its lowest pipe under it) and the pipes' bore. */
    private static PipeGraph.Built lift(double open, double water, double bore) {
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        int low = (int) Math.floor(water) - 1;
        for (int y = low; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(bore, 1));
        for (int y = 65; y <= 69; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(bore, y == 67 ? open : 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(0, 70, 0), new PipeGraph.Tank(70, 4, 0, 288, null));
        Map<Long, Long> cells = new HashMap<>();
        for (int y = 70; y < 74; y++) cells.put(c(0, y, 0), c(0, 70, 0));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 64, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(5, 80, 5);
        Map<Long, PipeGraph.Well> wells = Map.of(head, new PipeGraph.Well(water, null));
        Map<Long, Long> wet = Map.of(c(0, low, 0), head);
        return PipeGraph.build(Fluid.WATER, pipes, tanks, cells, Map.of(), pumps, wells, wet, p -> false, 288);
    }

    /**
     * Runs a pump the way the game does: each tick it's set from its shaft's speed (rad/s at a time, s)
     * and what its suction feels of its inlet. Hands back the least and most it moved over the last 5 s.
     */
    private static double[] drive(FluidNetwork n, int pump, java.util.function.DoubleUnaryOperator speed, double seconds) {
        double felt = Double.NaN, least = Double.MAX_VALUE, most = -Double.MAX_VALUE;
        int ticks = (int) Math.round(seconds * 20);
        for (int i = 0; i < ticks; i++) {
            felt = Pumping.felt(felt, n.gauge(n.from(pump)), 0.05);
            n.displacement(pump, Pumping.set(speed.applyAsDouble(i / 20.0), 1000) * Pumping.suction(felt, 1000), Pumping.STIFFNESS);
            n.step(0.05);
            if (i >= ticks - 100) {
                least = Math.min(least, n.flow(pump));
                most = Math.max(most, n.flow(pump));
            }
        }
        return new double[]{least, most};
    }

    @Test
    void atRestItsInletOnlyFeelsTheWaterHangingUnderIt() {
        // The pump's inlet is at 64.5, the water at 61: 3.5 m of water hangs from it, and nothing more.
        PipeGraph.Built b = lift(1);
        int pump = b.pump.get(c(0, 64, 0));
        drive(b.net, pump, t -> 0, 5);
        assertEquals(-3.5 * 9806.65, b.net.gauge(b.net.from(pump)), 500);
        // The same with an open end over it, which can't draw air in.
        PipeGraph.Built s = spilling();
        int p = s.pump.get(c(0, 65, 0));
        drive(s.net, p, t -> 0, 5);
        assertEquals(-4 * 9806.65, s.net.gauge(s.net.from(p)), 500);
    }

    @Test
    void spunUpFromRestItPrimesAndRunsSteadily() {
        for (double bore : new double[]{0.05, 0.025}) {
            PipeGraph.Built b = lift(1, 61, bore);
            int pump = b.pump.get(c(0, 64, 0));
            double[] flow = drive(b.net, pump, t -> Math.min(1, t / 5) * 4 * Math.PI, 30); // to 120 rpm over 5 s
            assertEquals(1, flow[0], 0.03, "bore " + bore);
            assertTrue(flow[1] - flow[0] < 0.005, "bore " + bore + ": " + flow[0] + " to " + flow[1]);
            PipeGraph.Built s = spilling();
            int p = s.pump.get(c(0, 65, 0));
            double[] out = drive(s.net, p, t -> Math.min(1, t / 5) * 4 * Math.PI, 30);
            assertEquals(1, out[0], 0.03);
            assertTrue(out[1] - out[0] < 0.005, out[0] + " to " + out[1]);
        }
    }

    @Test
    void everyPipeUnderAWellsWaterDrawsFromIt() {
        // As the game builds it: water at 61, pipes from 57 up to the pump at 64, and every one whose floor
        // is under the water (57 to 60) stands in it, each a joint of its own with its own way in.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 57; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        for (int y = 65; y <= 69; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, Long> cells = new HashMap<>();
        for (int y = 70; y < 74; y++) cells.put(c(0, y, 0), c(0, 70, 0));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 64, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(5, 80, 5);
        Map<Long, Long> wet = new HashMap<>();
        for (int y = 57; y <= 60; y++) wet.put(c(0, y, 0), head);
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, Map.of(c(0, 70, 0), new PipeGraph.Tank(70, 4, 0, 288, null)), cells, Map.of(), pumps,
                Map.of(head, new PipeGraph.Well(61, null, 1000 * Fluid.G / 2.8)), wet, p -> false, 288);
        for (int y = 57; y <= 60; y++) assertEquals(c(0, y, 0), b.cellOf.get(b.at.get(c(0, y, 0))[0]), "a wet pipe is its own joint");
        int pump = b.pump.get(c(0, 64, 0)), tank = b.tank.get(c(0, 70, 0));
        drive(b.net, pump, t -> 0, 5);
        assertEquals(-3.5 * 9806.65, b.net.gauge(b.net.from(pump)), 500); // still, only the water hanging under it
        double before = b.net.mass(tank);
        double[] flow = drive(b.net, pump, t -> Math.min(1, t / 5) * 4 * Math.PI, 30);
        assertEquals(1, flow[0], 0.03);
        assertTrue(flow[1] - flow[0] < 0.005, flow[0] + " to " + flow[1]);
        assertEquals(flow[0], b.net.flow(b.seep.get(head)), 0.01); // what's pumped seeps in, by whichever pipes
        assertTrue(b.net.mass(tank) - before > 25, "" + (b.net.mass(tank) - before));
        // Drawn down 1 / 2.8 m at 1 kg/s.
        assertEquals(-1000 * Fluid.G / 2.8 * flow[0], b.net.gauge(b.wellBore.get(head)), 200);
    }

    @Test
    void aPumpOnATankRunDryPullsNoHarderThanTheWaterCanTakeAndPicksUpAgain() {
        // A tank with 20 kg in it, a pipe along its floor to a pump, and on into a tall tank.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int x = 1; x <= 3; x++) pipes.put(c(x, 64, 0), new PipeGraph.Cell(0.05, 1));
        pipes.put(c(5, 64, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(0, 64, 0), new PipeGraph.Tank(64, 1, 20, 288, null), c(6, 64, 0), new PipeGraph.Tank(64, 4, 0, 288, null));
        Map<Long, Long> cells = new HashMap<>();
        cells.put(c(0, 64, 0), c(0, 64, 0));
        for (int y = 64; y < 68; y++) cells.put(c(6, y, 0), c(6, 64, 0));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(4, 64, 0), new PipeGraph.Pump(new int[]{-1, 0, 0}, new int[]{1, 0, 0}, 0.05));
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, tanks, cells, Map.of(), pumps, Map.of(), Map.of(), p -> false, 288);
        FluidNetwork n = b.net;
        int pump = b.pump.get(c(4, 64, 0)), from = b.tank.get(c(0, 64, 0));
        // The game's loop, kept going across the tank's running dry and its being filled again.
        double felt = Double.NaN, least = Double.MAX_VALUE, all = 0;
        for (int i = 0; i < n.nodes(); i++) all += n.mass(i);
        for (int i = 0; i < 20 * 70; i++) {
            if (i == 20 * 60) {
                n.mass(from, n.mass(from) + 500);
                all += 500;
            }
            felt = Pumping.felt(felt, n.gauge(n.from(pump)), 0.05);
            n.displacement(pump, Pumping.set(4 * Math.PI, 1000) * Pumping.suction(felt, 1000), Pumping.STIFFNESS);
            n.step(0.05);
            for (int k = 0; k < n.nodes(); k++) least = Math.min(least, n.pressure(k));
            if (i == 20 * 60 - 1) {
                // Dry: nothing moves, and its inlet reads the pressure water breaks at, not megapascals under nothing.
                assertEquals(0, n.mass(from), 1e-9);
                assertEquals(0, n.flow(pump), 1e-6);
                assertEquals(FluidNetwork.VAPOUR, n.pressure(n.from(pump)), 1e-6);
            }
            if (i == 20 * 65) assertTrue(n.flow(pump) > 0.95, "5 s after it's filled again: " + n.flow(pump));
        }
        assertTrue(least >= FluidNetwork.VAPOUR, "" + least);
        assertEquals(1, n.flow(pump), 0.03);
        double held = 0;
        for (int i = 0; i < n.nodes(); i++) held += n.mass(i);
        assertEquals(all, held, 1e-6);
    }

    @Test
    void aTankStraightOnItsOutletFills() {
        // Water at 61.5, pipes up the shaft, the pump at 64 with a tank set right on top of it: no pipe between.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 61; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 64, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(5, 80, 5);
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, Map.of(c(0, 65, 0), new PipeGraph.Tank(65, 1, 0, 288, null)),
                Map.of(c(0, 65, 0), c(0, 65, 0)), Map.of(), pumps, Map.of(head, new PipeGraph.Well(61.5, null)), Map.of(c(0, 61, 0), head), q -> false, 288);
        int pump = b.pump.get(c(0, 64, 0)), tank = b.tank.get(c(0, 65, 0));
        double[] flow = drive(b.net, pump, t -> Math.PI / 3, 60); // 10 rpm: a twelfth of a litre a second
        double pushed = b.net.head(pump);
        assertTrue(pushed > 20e3 && pushed < 50e3, "" + pushed); // a few metres of lift, not a dead end
        assertEquals(1 / 12.0 - pushed / Pumping.STIFFNESS, flow[0], 0.001); // less what slips back at that pressure
        assertEquals(60 * flow[0], b.net.mass(tank), 0.3);
    }

    @Test
    void anOutletWithNothingOnItPoursOutUnlessItsShutIn() {
        // Water at 61.5, pipes up the shaft to a pump at 64 with nothing on its outlet.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 61; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 64, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(5, 80, 5);
        Map<Long, PipeGraph.Well> wells = Map.of(head, new PipeGraph.Well(61.5, null));
        // Open air over it: it pours out all it's set to, against next to no pressure.
        PipeGraph.Built open = PipeGraph.build(Fluid.WATER, pipes, Map.of(), Map.of(), Map.of(), pumps, wells, Map.of(c(0, 61, 0), head), q -> q == c(0, 65, 0), 288);
        int pump = open.pump.get(c(0, 64, 0));
        double[] flow = drive(open.net, pump, t -> Math.min(1, t / 5) * 4 * Math.PI, 30);
        assertEquals(1, flow[0], 0.03);
        assertEquals(flow[0], open.net.flow(open.spills.get(c(0, 65, 0))), 0.01);
        assertTrue(open.net.head(pump) < 60e3, "" + open.net.head(pump));
        // A block over it: sealed, and its pressure climbs.
        PipeGraph.Built shut = PipeGraph.build(Fluid.WATER, pipes, Map.of(), Map.of(), Map.of(), pumps, wells, Map.of(c(0, 61, 0), head), q -> false, 288);
        int sp = shut.pump.get(c(0, 64, 0));
        assertTrue(shut.spills.isEmpty());
        shut.net.displacement(sp, 1, Pumping.STIFFNESS);
        run(shut.net, 5);
        assertTrue(shut.net.head(sp) > 3e6, "" + shut.net.head(sp));
        // With its relief valve it holds that pressure and no more, and so does the pipe past it.
        PipeGraph.Built safe = PipeGraph.build(Fluid.WATER, pipes, Map.of(), Map.of(), Map.of(), pumps, wells, Map.of(c(0, 61, 0), head), q -> false, 288);
        int rp = safe.pump.get(c(0, 64, 0));
        for (int i = 0; i < 20 * 30; i++) {
            safe.net.displacement(rp, 1, Pumping.STIFFNESS, Pumping.RELIEF);
            safe.net.step(0.05);
            assertTrue(safe.net.gauge(safe.net.to(rp)) < Pumping.RELIEF * 1.05, "tick " + i + ": " + safe.net.gauge(safe.net.to(rp)));
        }
        assertEquals(Pumping.RELIEF, safe.net.head(rp), 1);
        assertEquals(0, safe.net.flow(rp), 0.01);
        assertTrue(Pumping.torque(safe.net.head(rp)) < 40);
    }

    @Test
    void aChannelFillsToItsBrimAndSpillsTheRest() {
        // Water at 61.5, pipes up the shaft to a pump at 64, a pipe at 65 and beside it a run of ten channel
        // blocks: a wide shallow trough (0.2 m² and 50 kg a block), its water standing 0.4 m up its blocks.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 61; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        pipes.put(c(0, 65, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 64, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(5, 80, 5), run = c(1, 65, 0);
        Map<Long, Long> cells = new HashMap<>();
        for (int x = 1; x <= 10; x++) cells.put(c(x, 65, 0), run);
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, Map.of(run, new PipeGraph.Tank(65.4, 0.25, 0, 288, null, 2)), cells, Map.of(), pumps,
                Map.of(head, new PipeGraph.Well(61.5, null)), Map.of(c(0, 61, 0), head), q -> false, 288);
        int pump = b.pump.get(c(0, 64, 0)), trough = b.tank.get(run);
        drive(b.net, pump, t -> Math.min(1, t / 5) * 4 * Math.PI, 600); // 1 kg/s for ten minutes: more than its 500 kg
        assertEquals(1, b.net.flow(pump), 0.05);
        assertEquals(500, b.net.mass(trough), 1); // full to its brim
        assertTrue(b.net.spilled(trough) > 80, "" + b.net.spilled(trough));
        // What plots take leaves room, and it fills again.
        b.net.mass(trough, 100);
        drive(b.net, pump, t -> 4 * Math.PI, 20);
        assertEquals(120, b.net.mass(trough), 3);
    }

    @Test
    void nearItsLiftLimitItRunsSteadilyAtPartOfItsFlow() {
        for (double bore : new double[]{0.05, 0.025}) {
            // Water 7 m under the pump's inlet: about half its flow, less for the friction, and steady.
            PipeGraph.Built b = lift(1, 57.5, bore);
            int pump = b.pump.get(c(0, 64, 0));
            double[] flow = drive(b.net, pump, t -> Math.min(1, t / 5) * 4 * Math.PI, 60);
            assertTrue(flow[0] > 0.2 && flow[1] < 0.55, "bore " + bore + ": " + flow[0] + " to " + flow[1]);
            assertTrue(flow[1] - flow[0] < 0.005, "bore " + bore + ": " + flow[0] + " to " + flow[1]);
            // Past 8 m it gets nothing.
            PipeGraph.Built deep = lift(1, 55.5, bore);
            int dp = deep.pump.get(c(0, 64, 0));
            assertEquals(0, drive(deep.net, dp, t -> 4 * Math.PI, 20)[1], 0.01);
        }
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

    /** Water at 61.5; pipes at 61 to 63 in the shaft, the head at 64 (a riser), the pump on it at 65, an end at 66 spilling up. */
    private static PipeGraph.Built spilling() {
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 61; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.05, 1));
        pipes.put(c(0, 64, 0), new PipeGraph.Cell(0.05, 1, true));
        pipes.put(c(1, 64, 0), new PipeGraph.Cell(0.05, 1)); // beside the head: a riser doesn't join sideways
        pipes.put(c(0, 66, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, 65, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(0, 64, 0);
        Map<Long, PipeGraph.Well> wells = Map.of(head, new PipeGraph.Well(61.5, null));
        return PipeGraph.build(Fluid.WATER, pipes, Map.of(), Map.of(), Map.of(), pumps, wells, Map.of(c(0, 61, 0), head),
                q -> q == c(0, 67, 0) || q == c(2, 64, 0), 288);
    }

    /** A well whose ground resists (water at 61), pipes from 55 up to a pump at `at`, an open end over it. */
    private static PipeGraph.Built seeping(double resistance, int at) {
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 55; y < at; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(0.1, 1));
        pipes.put(c(0, at + 1, 0), new PipeGraph.Cell(0.1, 1));
        Map<Long, PipeGraph.Pump> pumps = Map.of(c(0, at, 0), new PipeGraph.Pump(new int[]{0, -1, 0}, new int[]{0, 1, 0}, 0.05));
        long head = c(5, 80, 5);
        return PipeGraph.build(Fluid.WATER, pipes, Map.of(), Map.of(), Map.of(), pumps, Map.of(head, new PipeGraph.Well(61, null, resistance)),
                Map.of(c(0, 55, 0), head), q -> q == c(0, at + 2, 0), 288);
    }

    @Test
    void aWellDrawnHardStandsLowerThanTheWaterAroundIt() {
        // 2 kg/s a metre: drawing 4 kg/s pulls the well's own water 2 m under the ground's.
        long head = c(5, 80, 5);
        double r = 1000 * Fluid.G / 2;
        PipeGraph.Built b = seeping(r, 62);
        int pump = b.pump.get(c(0, 62, 0));
        drive(b.net, pump, t -> 0, 5);
        assertEquals(0, b.net.gauge(b.wellBore.get(head)), 100); // at rest it stands with the ground's water
        double[] flow = drive(b.net, pump, t -> Math.min(1, t / 5) * 16 * Math.PI, 40); // 480 rpm: 4 kg/s
        assertEquals(4, flow[0], 0.1);
        assertTrue(flow[1] - flow[0] < 0.01, flow[0] + " to " + flow[1]);
        assertEquals(flow[0], b.net.flow(b.seep.get(head)), 0.01); // what's drawn seeps in
        assertEquals(-2 * 1000 * Fluid.G * flow[0] / 4, b.net.gauge(b.wellBore.get(head)), 300);
        // And the pump feels it as lift: 1.5 m to the water at rest, 2 m more drawn so hard.
        PipeGraph.Built free = seeping(0, 62);
        int fp = free.pump.get(c(0, 62, 0));
        drive(free.net, fp, t -> Math.min(1, t / 5) * 16 * Math.PI, 40);
        assertEquals(2 * 1000 * Fluid.G, free.net.gauge(free.net.from(fp)) - b.net.gauge(b.net.from(pump)), 1500);
    }

    @Test
    void anEmptyingAquiferGivesLessUntilItGivesWhatRefillsIt() {
        Aquifer.Site site = new Aquifer.Site(3, 0.3);
        assertEquals(1 + 6 * 0.3, Aquifer.given(site, 0), 1e-9);
        assertEquals((1 + 6 * 0.3) / 2, Aquifer.given(site, Aquifer.STORAGE / 2), 1e-9);
        assertEquals(0, Aquifer.given(site, Aquifer.STORAGE), 1e-9);
        assertEquals(1000 * Fluid.G / 2.8, Aquifer.seep(site, 0, 1000), 1e-6);
        assertEquals(Aquifer.SEALED, Aquifer.seep(site, Aquifer.STORAGE, 1000), 1e-6);
        // Two wells on the one chunk share it: each gives half for a metre of its drawdown, the two no more than one would.
        assertEquals(1000 * Fluid.G / 1.4, Aquifer.seep(site, 0, 1000, 2), 1e-6);
        assertEquals(Aquifer.seep(site, 0, 1000), Aquifer.seep(site, 0, 1000, 1), 1e-9);
        assertEquals(Aquifer.SEALED, Aquifer.seep(site, Aquifer.STORAGE, 1000, 2), 1e-6);
        // A pump set 5 m under the water (so suction never limits it) at 8 kg/s, on a store all but empty:
        // however deep it sits, it gets about what the ground refills, and the store never quite runs out.
        long head = c(5, 80, 5);
        double start = 0.99 * Aquifer.STORAGE, deficit = start;
        PipeGraph.Built b = seeping(Aquifer.seep(site, deficit, 1000), 56);
        int pump = b.pump.get(c(0, 56, 0)), seep = b.seep.get(head);
        double felt = Double.NaN, drawn = 0, lastMinute = 0;
        int seconds = 600;
        for (int i = 0; i < seconds * 20; i++) {
            felt = Pumping.felt(felt, b.net.gauge(b.net.from(pump)), 0.05);
            b.net.displacement(pump, 8 * Pumping.suction(felt, 1000), Pumping.STIFFNESS);
            b.net.step(0.05);
            drawn += b.net.flow(seep) * 0.05;
            if (i >= (seconds - 60) * 20) lastMinute += b.net.flow(seep) * 0.05;
            if (i % 20 == 19) { // once a second, as the game does: the store, where its water stands, how it resists
                deficit = Aquifer.step(deficit, drawn, site.recharge(), 1);
                drawn = 0;
                b.net.gauge(b.well.get(head), 1000 * Fluid.G * (Aquifer.drop(start) - Aquifer.drop(deficit)));
                b.net.resistance(seep, Aquifer.seep(site, deficit, 1000));
            }
        }
        double rate = lastMinute / 60;
        assertTrue(rate > 0.2 && rate < 0.4, "" + rate);
        assertTrue(deficit < Aquifer.STORAGE, "" + deficit);
        // With its store full the same pump gets all it asks for.
        PipeGraph.Built full = seeping(Aquifer.seep(site, 0, 1000), 56);
        int fp = full.pump.get(c(0, 56, 0));
        assertEquals(8, drive(full.net, fp, t -> Math.min(1, t / 5) * 32 * Math.PI, 30)[0], 0.2);
    }

    @Test
    void aPumpOnAWellHeadDrawsUpThroughItAndSpills() {
        PipeGraph.Built b = spilling();
        int pump = b.pump.get(c(0, 65, 0));
        b.net.displacement(pump, 1, Pumping.STIFFNESS);
        run(b.net, 20);
        assertEquals(1, b.net.flow(pump), 0.03);
        assertEquals(1, b.net.flow(b.spills.get(c(0, 67, 0))), 0.03);
        for (List<Long> path : b.path.values()) for (long q : path) assertTrue(q > 0, "a stand-in in a drawn path");
    }
}
