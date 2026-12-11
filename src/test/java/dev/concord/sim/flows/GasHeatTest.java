package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A closed gas network's heat: what its nodes hold between them is only moved, whichever way its pipes run. */
class GasHeatTest {
    private static double held(FluidNetwork net) {
        double sum = 0;
        for (int i = 0; i < net.nodes(); i++) sum += net.mass(i) * net.temperature(i);
        return sum;
    }

    @Test
    void gasSloshingBetweenClosedVolumesKeepsItsHeat() {
        // Three volumes in a ring at different temperatures, one warmed and cooled by turns: its gas pushes
        // out and is drawn back, so the pipes' flows turn again and again. What the three hold between them
        // is what they began with and what was put in, to the last part in a thousand million. (A pipe
        // that turns within a step's last solve is taken at its sender's temperature whichever way its
        // weight was chosen: this run doesn't happen to make one, and held as exactly before that was so.)
        FluidNetwork net = new FluidNetwork(Fluid.COAL_GAS);
        int a = net.junction(0.5, 0), b = net.junction(0.2, 0), c = net.junction(1.0, 0);
        int ab = net.pipe(a, b, 4, 0.1), bc = net.pipe(b, c, 6, 0.1), ca = net.pipe(c, a, 3, 0.05);
        net.temperature(a, 900);
        net.temperature(b, 300);
        net.temperature(c, 450);
        double before = held(net), mass = net.mass(a) + net.mass(b) + net.mass(c);
        int turned = 0;
        double[] last = new double[3];
        for (int tick = 0; tick < 2000; tick++) {
            double watts = tick / 3 % 2 == 0 ? 400000 : -400000;
            net.heat(a, watts);
            before += watts * 0.05 / net.fluid().specificHeat();
            net.step(0.05);
            int[] pipes = {ab, bc, ca};
            for (int i = 0; i < 3; i++) {
                double f = net.flow(pipes[i]);
                if (f * last[i] < 0) turned++;
                if (f != 0) last[i] = f;
            }
        }
        assertTrue(turned > 3, "the flows turned " + turned + " times: not the case meant");
        assertEquals(mass, net.mass(a) + net.mass(b) + net.mass(c), mass * 1e-9);
        assertEquals(before, held(net), before * 1e-9);
        assertEquals(0, net.trimmed(), before * 1e-9, "the keeping of temperatures between bounds made or lost heat");
    }
}
