package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FluidNetworkTest {
    private static final double G = Fluid.G;

    @Test
    void aTanksFloorFeelsTheWeightOfItsWater() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int tank = w.tank(1, 0, 5);
        w.mass(tank, 2000); // 2 m deep
        assertEquals(2, w.level(tank), 1e-9);
        assertEquals(1000 * G * 2, w.gauge(tank), 1e-6);
    }

    @Test
    void twoTanksLevelOutAndKeepTheirWater() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int a = w.tank(2, 0, 5), b = w.tank(2, 0, 5);
        w.mass(a, 6000);
        w.pipe(a, b, 10, 0.1);
        for (int i = 0; i < 20 * 600; i++) w.step(0.05);
        assertEquals(1.5, w.level(a), 0.01);
        assertEquals(1.5, w.level(b), 0.01);
        assertEquals(6000, w.mass(a) + w.mass(b), 1e-6);
    }

    @Test
    void waterFindsTheSameSurfaceHeightNotTheSameDepth() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int high = w.tank(1, 4, 6), low = w.tank(1, 0, 10);
        w.mass(high, 3000);
        w.mass(low, 1000);
        w.pipe(high, low, 8, 0.1);
        for (int i = 0; i < 20 * 600; i++) w.step(0.05);
        // 4000 kg in two 1 m² tanks, floors 4 m apart: surfaces meet at 4 m, so 0 m and 4 m deep.
        assertEquals(4 + w.level(high), w.level(low), 0.02);
        assertEquals(4000, w.mass(high) + w.mass(low), 1e-6);
    }

    /** A pipe from a reservoir falling 10 m: its steady flow loses the whole head to friction, as Darcy–Weisbach says. */
    @Test
    void aFallingPipesSteadyFlowSpendsItsHeadOnFriction() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int top = w.fixed(10, 0), bottom = w.open(0);
        int pipe = w.pipe(top, bottom, 100, 0.05);
        for (int i = 0; i < 20 * 120; i++) w.step(0.05);
        double flow = w.flow(pipe);
        assertTrue(flow > 0);
        assertEquals(1000 * G * 10, w.loss(pipe), 1000 * G * 10 * 0.005);
        // Darcy–Weisbach directly at that flow.
        double area = Math.PI * 0.05 * 0.05 / 4, v = flow / (1000 * area), re = 1000 * v * 0.05 / 1e-3;
        double f = Friction.factor(re, 4.5e-5 / 0.05);
        assertTrue(re > Friction.TURBULENT);
        assertEquals(f * 100 / 0.05 * 1000 * v * v / 2, 1000 * G * 10, 1000 * G * 10 * 0.01);
    }

    @Test
    void turbulentFlowGrowsAboutWithTheRootOfTheHead() {
        double[] flows = new double[2];
        for (int k = 0; k < 2; k++) {
            FluidNetwork w = new FluidNetwork(Fluid.WATER);
            int pipe = w.pipe(w.fixed(10 * (k + 1), 0), w.open(0), 100, 0.05);
            for (int i = 0; i < 20 * 120; i++) w.step(0.05);
            flows[k] = w.flow(pipe);
        }
        double ratio = flows[1] / flows[0];
        assertTrue(ratio > 1.38 && ratio < 1.46, "doubling the head gave " + ratio);
    }

    @Test
    void waterInALongPipeTakesTimeToGetGoing() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int pipe = w.pipe(w.fixed(10, 0), w.open(0), 500, 0.1);
        w.step(0.05);
        double first = w.flow(pipe);
        double last = first;
        boolean rising = true;
        for (int i = 0; i < 20 * 200; i++) {
            w.step(0.05);
            rising &= w.flow(pipe) >= last - 1e-9;
            last = w.flow(pipe);
        }
        assertTrue(rising);
        assertTrue(first < 0.05 * last, "first step " + first + " of " + last);
    }

    @Test
    void shuttingAValveOnRunningWaterKicksThePressureUp() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int top = w.fixed(10, 0);
        int joint = w.junction(0.01, 0);
        w.pipe(top, joint, 200, 0.1);
        int valve = w.pipe(joint, w.open(0), 1, 0.1);
        for (int i = 0; i < 20 * 300; i++) w.step(0.05);
        double running = w.gauge(joint);
        w.valve(valve, 0);
        double peak = 0;
        for (int i = 0; i < 40; i++) {
            w.step(0.05);
            peak = Math.max(peak, w.gauge(joint));
        }
        double still = 1000 * G * 10;
        assertTrue(running < still);
        assertTrue(peak > 2 * still, "peak " + peak + " against the still head " + still);
        for (int i = 0; i < 20 * 600; i++) w.step(0.05);
        assertEquals(still, w.gauge(joint), still * 0.01); // and settles to the still head
    }

    @Test
    void aPumpLiftsWaterAndTheWorkIsPressureTimesFlow() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int lake = w.open(0), tank = w.tank(1, 10, 20);
        int pipe = w.pipe(lake, tank, 15, 0.05);
        w.boost(pipe, 150_000); // 15 m of head against a 10 m lift
        for (int i = 0; i < 20 * 30; i++) w.step(0.05);
        assertTrue(w.level(tank) > 0.1);
        assertEquals(150_000 * w.flow(pipe) / 1000, w.pumpPower(pipe), 1e-9);
        w.boost(pipe, 0);
        for (int i = 0; i < 20 * 120; i++) w.step(0.05);
        assertEquals(0, w.level(tank), 0.01); // no pump: it drains back down
    }

    @Test
    void aTankSpillsWhatDoesntFit() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int tank = w.tank(1, 0, 1);
        w.source(tank, 10, Fluid.AMBIENT, 0);
        for (int i = 0; i < 20 * 200; i++) w.step(0.05);
        assertEquals(1, w.level(tank), 1e-9);
        assertEquals(2000 - 1000, w.spilled(tank), 1e-6);
    }

    @Test
    void gasInTwoVesselsEvensOutAndKeepsItsMass() {
        FluidNetwork a = new FluidNetwork(Fluid.AIR);
        int x = a.junction(1, 0), y = a.junction(2, 0);
        a.mass(x, a.mass(x) * 3);
        double total = a.mass(x) + a.mass(y);
        a.pipe(x, y, 2, 0.05);
        for (int i = 0; i < 20 * 300; i++) a.step(0.05);
        assertEquals(a.pressure(x), a.pressure(y), 1);
        assertEquals(total, a.mass(x) + a.mass(y), 1e-9);
    }

    /** A firebox held hot with a chimney: air in at the grate, up the stack, the whole draught spent on friction. */
    private static double[] draught(double fireKelvin, double chimney) {
        FluidNetwork f = new FluidNetwork(Fluid.AIR);
        int grate = f.open(0), top = f.open(chimney);
        int fire = f.junction(1, 0);
        f.holdTemperature(fire, fireKelvin);
        int in = f.pipe(grate, fire, 1, 0.2);
        int stack = f.pipe(fire, top, chimney, 0.3);
        for (int i = 0; i < 20 * 120; i++) f.step(0.05);
        double hot = f.density(fire), cold = Fluid.ATMOSPHERE / (Fluid.AIR_R * Fluid.AMBIENT);
        return new double[]{f.flow(in), f.flow(stack), (cold - hot) * Fluid.G * chimney, f.loss(in) + f.loss(stack)};
    }

    @Test
    void aHotChimneyDrawsAirThroughTheFire() {
        double[] d = draught(600, 10);
        assertTrue(d[0] > 0 && d[1] > 0);
        assertEquals(d[0], d[1], 1e-6 + 1e-3 * d[0]); // steady: what comes in goes up
        assertEquals(d[2], d[3], d[2] * 0.05); // the draught is what friction takes
    }

    @Test
    void aColdChimneyDoesntDrawAndAColderFireDrawsDown() {
        assertEquals(0, draught(Fluid.AMBIENT, 10)[1], 1e-4);
        assertTrue(draught(250, 10)[1] < 0);
    }

    @Test
    void aTallerChimneyDrawsMoreAndHotterOnlyUpToAPoint() {
        assertTrue(draught(600, 20)[1] > draught(600, 10)[1]);
        assertTrue(draught(450, 10)[1] > draught(350, 10)[1]);
        // Past about twice the outside temperature the gas is so thin its friction outweighs the
        // extra lift: a real chimney's mass flow peaks there.
        assertTrue(draught(900, 10)[1] < draught(600, 10)[1]);
    }

    @Test
    void smokeIsCarriedAlongAndNoneIsLost() {
        FluidNetwork f = new FluidNetwork(Fluid.FLUE);
        int a = f.junction(1, 0), b = f.junction(1, 0);
        f.pipe(a, b, 2, 0.1);
        f.mass(a, f.mass(a) * 2);
        double smokeIn = 0;
        f.source(a, 0.01, 600, 0.2);
        for (int i = 0; i < 20 * 10; i++) {
            f.step(0.05);
            smokeIn += 0.01 * 0.05 * 0.2;
        }
        f.source(a, 0, 0, 0);
        for (int i = 0; i < 20 * 60; i++) f.step(0.05);
        double smoke = f.mass(a) * f.smoke(a) + f.mass(b) * f.smoke(b);
        assertEquals(smokeIn, smoke, smokeIn * 1e-9);
        assertTrue(f.smoke(b) > 0); // carried by the flow, not spread by diffusion: still gas stays where it is
    }

    @Test
    void hugeStepsStayFinite() {
        FluidNetwork w = new FluidNetwork(Fluid.WATER);
        int top = w.fixed(10, 0), joint = w.junction(0.001, 0);
        w.pipe(top, joint, 50, 0.05);
        w.pipe(joint, w.open(0), 50, 0.05);
        for (int i = 0; i < 50; i++) w.step(10);
        assertTrue(Double.isFinite(w.pressure(joint)) && Math.abs(w.gauge(joint)) < 1e6);
    }

    @Test
    void warmingGasPushesOnInsteadOfBuildingPressure() {
        // A held fire warming steadily, its flue gas following: the flue should stay under the
        // outside's pressure, as it does held steady (the gas it displaces leaves in the same step).
        FluidNetwork f = new FluidNetwork(Fluid.AIR);
        int grate = f.open(0), top = f.open(5);
        int fire = f.junction(0.2, 0), base = f.junction(0.3, 0), up = f.junction(0.3, 4.5);
        f.pipe(grate, fire, 0.5, 0.15);
        f.pipe(fire, base, 1, 0.4);
        f.pipe(base, up, 4.5, 0.4);
        f.pipe(up, top, 0.5, 0.4);
        double t = 400;
        for (int s = 0; s < 120; s++) {
            t += 1;
            f.holdTemperature(fire, t);
            for (int i = 0; i < 4; i++) f.step(0.25);
        }
        assertTrue(f.gauge(base) < 0 && f.gauge(up) < 0, f.gauge(base) + ", " + f.gauge(up));
    }

    @Test
    void carriedSharesMixByMass() {
        // Seawater and fresh water at the same head, through equal pipes into a junction and out: half and half.
        FluidNetwork f = new FluidNetwork(Fluid.WATER);
        int salt = Fluid.WATER.share("salt");
        int sea = f.fixed(0, 20_000), fresh = f.fixed(0, 20_000), out = f.fixed(0, 0);
        f.shares(sea, new double[]{0.035});
        int mix = f.junction(0.01, 0);
        f.pipe(sea, mix, 5, 0.05);
        f.pipe(fresh, mix, 5, 0.05);
        f.pipe(mix, out, 5, 0.05);
        for (int i = 0; i < 20 * 60; i++) f.step(0.05);
        assertEquals(0.0175, f.share(mix, salt), 1e-4);
    }

    @Test
    void aOneWayPipeNeverRunsBackwards() {
        // A spilling end: pressure behind it pushes water out; with suction behind it nothing comes in.
        FluidNetwork f = new FluidNetwork(Fluid.WATER);
        int high = f.fixed(0, 10_000), low = f.fixed(0, -10_000), end = f.fixed(0, 0);
        int j = f.junction(0.01, 0);
        int feed = f.pipe(high, j, 2, 0.05), spill = f.pipe(j, end, 1, 0.05);
        f.oneWay(spill, true);
        for (int i = 0; i < 20 * 30; i++) f.step(0.05);
        assertTrue(f.flow(spill) > 0);
        FluidNetwork g = new FluidNetwork(Fluid.WATER);
        int low2 = g.fixed(0, -10_000), end2 = g.fixed(0, 0);
        int j2 = g.junction(0.01, 0);
        g.pipe(low2, j2, 2, 0.05);
        int spill2 = g.pipe(j2, end2, 1, 0.05);
        g.oneWay(spill2, true);
        for (int i = 0; i < 20 * 30; i++) g.step(0.05);
        assertEquals(0, g.flow(spill2), 1e-12);
        assertEquals(-10_000, g.gauge(j2), 50); // and what's behind it is at the suction's pressure, as behind a shut valve
    }

    @Test
    void aOneWayPipeHeldShutLeavesItsNodeAlone() {
        // A full tank 10 m up behind a one-way pipe that only lets flow up into it; below, a junction
        // level with the water in a second tank. Nothing should move, and the junction should sit at
        // the outside's pressure: the pipe is shut, so the tank above isn't there.
        FluidNetwork f = new FluidNetwork(Fluid.WATER);
        int above = f.tank(1, 80, 4), j = f.junction(0.002, 70.5), beside = f.tank(1, 70, 4);
        f.mass(above, 2000);
        f.mass(beside, 500);
        int up = f.pipe(j, above, 10, 0.05), across = f.pipe(j, beside, 1, 0.05);
        f.oneWay(up, true);
        for (int i = 0; i < 20 * 20; i++) {
            f.step(0.05);
            assertEquals(0, f.gauge(j), 100, "after " + i + " ticks");
            assertEquals(0, f.flow(across), 1e-3, "after " + i + " ticks");
        }
        assertEquals(0, f.flow(up), 1e-12);
        assertEquals(2000, f.mass(above), 1e-6);
        assertEquals(500, f.mass(beside), 1e-3);
    }

    @Test
    void aOneWayPipeOpensAgainWhenThePressureTurns() {
        // Suction behind a spilling end, then pressure: it runs once it's pushed.
        FluidNetwork f = new FluidNetwork(Fluid.WATER);
        int side = f.fixed(0, -10_000), end = f.fixed(0, 0), j = f.junction(0.01, 0);
        f.pipe(side, j, 2, 0.05);
        int spill = f.pipe(j, end, 1, 0.05);
        f.oneWay(spill, true);
        for (int i = 0; i < 100; i++) f.step(0.05);
        assertEquals(0, f.flow(spill), 1e-12);
        f.gauge(side, 10_000);
        for (int i = 0; i < 20 * 30; i++) f.step(0.05);
        assertTrue(f.flow(spill) > 0.5, "" + f.flow(spill));
    }

    @Test
    void aJunctionRebuiltSmallerKeepsItsPressureNotItsMass() {
        // A pipe fed from a tank 3 m up, stepped until it settles, as the game runs it.
        FluidNetwork a = new FluidNetwork(Fluid.WATER);
        int tank = a.tank(1, 3, 5), j = a.junction(8 * 0.002, 0);
        a.mass(tank, 2000);
        a.pipe(tank, j, 4, 0.05);
        for (int i = 0; i < 20 * 60; i++) a.step(0.05);
        double held = a.pressure(j);
        // A pipe broken nearby: the same cell is rebuilt as a junction of a shorter run.
        FluidNetwork b = new FluidNetwork(Fluid.WATER);
        int k = b.junction(5 * 0.002, 0);
        b.pressure(k, held);
        assertEquals(held, b.pressure(k), 1e-3);
        assertTrue(b.gauge(k) < 1e5, "a rebuild mustn't burst it: " + b.gauge(k));
    }

    @Test
    void anEmptyJunctionRebuiltStaysEmpty() {
        FluidNetwork b = new FluidNetwork(Fluid.WATER);
        int k = b.junction(0.01, 0);
        b.pressure(k, -1e12);
        assertEquals(0, b.mass(k), 1e-12);
    }
}
