package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A gas main as a by-product oven's is: a gas cooler's outlet opening at its shell's 5 kPa into a
 * cold main with three heating walls on it, each taking a little. Stepped as the game steps it.
 */
class GasMainTest {
    private static long c(int x, int y, int z) {
        return FlueGraph.pack(x, y, z);
    }

    /** The most any part of the main read over the outside's (Pa), the outlet opening five seconds in with gas so warm (K). */
    private static double worst(double bore, double kelvin) {
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int y = 61; y <= 63; y++) pipes.put(c(0, y, 0), new PipeGraph.Cell(bore, 1));
        for (int x = 1; x <= 3; x++) pipes.put(c(x, 61, 0), new PipeGraph.Cell(bore, 1));
        Map<Long, Feed> feeds = new HashMap<>();
        feeds.put(c(0, 64, 0), new Feed(true, 0.2, 0, kelvin, null));
        for (int x = 1; x <= 3; x++) feeds.put(c(x, 60, 0), new Feed(false, 0.002, 0, 288, null));
        PipeGraph.Built b = PipeGraph.build(Fluid.COAL_GAS, pipes, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), feeds, p -> false, 288);
        FluidNetwork net = b.net;
        int[] out = b.feed.get(c(0, 64, 0));
        double worst = 0;
        for (int tick = 0; tick < 400; tick++) {
            boolean has = tick >= 100;
            net.valve(out[1], has ? 1 : 0);
            if (has) {
                net.gauge(net.from(out[1]), 5000);
                net.holdTemperature(net.from(out[1]), kelvin);
                net.displacement(out[1], 0.08, Feed.STIFFNESS, 1e-3);
            }
            for (int x = 1; x <= 3; x++) {
                int[] s = b.feed.get(c(x, 60, 0));
                net.valve(s[1], 1);
                net.displacement(s[1], tick < 160 ? 0.002 : 0.01, Feed.STIFFNESS, 1e-3); // a wall's flame growing with its air
            }
            net.step(0.05);
            for (int i = 0; i < net.nodes(); i++) worst = Math.max(worst, Math.abs(net.gauge(i)));
        }
        double held = 0;
        for (int i = 0; i < net.nodes(); i++) held += net.mass(i) * net.temperature(i);
        // Keeping each node's temperature between what it held and took in made or lost next to nothing (measured: under a part in a million).
        assertTrue(net.trimmed() < held * 1e-5, bore + " m at " + kelvin + " K: " + net.trimmed() + " kg K trimmed of " + held);
        return worst;
    }

    @Test
    void hotGasLetIntoAColdMainNeverReadsMoreThanWhatPushesIt() {
        // Weighed by mass alone, with its warming put in a round late, the 100 mm main read 4 MPa at 941 K
        // and 26 kPa at 466 K, and the game burst it.
        for (double bore : new double[]{0.05, 0.1})
            for (double kelvin : new double[]{300, 466, 941}) {
                double worst = worst(bore, kelvin);
                assertTrue(worst < 5500, bore + " m at " + kelvin + " K: " + worst + " Pa");
            }
    }
}
