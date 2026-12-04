package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The creative sources and sinks (Feed), in a liquid network and a flue, stepped as the game steps them. */
class FeedTest {
    private static final double G = 9.80665;

    private static long c(int x, int y, int z) {
        return FlueGraph.pack(x, y, z);
    }

    private static void run(FluidNetwork n, double seconds) {
        for (int i = 0; i < seconds * 20; i++) n.step(0.05);
    }

    /** A feed at x 0, a 50 mm pipe along x 1 to 3, and a 4-tall tank at x 4 holding so much (kg). */
    private static PipeGraph.Built line(Feed feed, double tankKg) {
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int x = 1; x <= 3; x++) pipes.put(c(x, 64, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(4, 64, 0), new PipeGraph.Tank(64, 4, tankKg, 288, null));
        Map<Long, Long> cells = new HashMap<>();
        for (int y = 64; y < 68; y++) cells.put(c(4, y, 0), c(4, 64, 0));
        return PipeGraph.build(Fluid.WATER, pipes, tanks, cells, Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of(c(0, 64, 0), feed), p -> false, 288);
    }

    @Test
    void aFlowSourceFillsATankAtItsRate() {
        PipeGraph.Built b = line(new Feed(true, 0.5, 1e6, 300, null), 0);
        int t = b.tank.get(c(4, 64, 0)), link = b.feed.get(c(0, 64, 0))[1];
        run(b.net, 100);
        assertEquals(0.5, b.net.flow(link), 0.01);
        assertEquals(50, b.net.mass(t), 2);
        assertEquals(300, b.net.temperature(t), 3); // its water comes in at its temperature (less the pipes' own 288 K water it pushed ahead)
    }

    @Test
    void aPressureSourceFillsATankToItsHeadAndNoFurther() {
        // 2 m of head and all the flow it likes: the tank fills to about 2.5 m (the source sits half a block over the tank's floor), then stops.
        PipeGraph.Built b = line(new Feed(true, 100, 2 * 1000 * G, 288, null), 0);
        int t = b.tank.get(c(4, 64, 0));
        run(b.net, 900);
        assertTrue(b.net.level(t) > 2.2 && b.net.level(t) < 2.8, "" + b.net.level(t));
        double was = b.net.mass(t);
        run(b.net, 60);
        assertEquals(was, b.net.mass(t), 1);
    }

    @Test
    void bothSetItMovesItsFlowUntilThatTakesMoreThanItsPressure() {
        // 2 kg/s up to 2 m of head: the flow while the tank's low (a 1 m² tank, so about 20 minutes), then the pressure holds it.
        PipeGraph.Built b = line(new Feed(true, 2, 2 * 1000 * G, 288, null), 0);
        int t = b.tank.get(c(4, 64, 0)), link = b.feed.get(c(0, 64, 0))[1];
        run(b.net, 60);
        assertEquals(2, b.net.flow(link), 0.02); // flow-limited
        run(b.net, 3000);
        assertTrue(b.net.level(t) > 2.2 && b.net.level(t) < 2.8, "" + b.net.level(t));
        assertTrue(b.net.flow(link) < 0.05, "" + b.net.flow(link)); // pressure-limited
    }

    @Test
    void aFlowSinkDrainsATankAtItsRateAndStopsWhenItsDry() {
        PipeGraph.Built b = line(new Feed(false, 1, 1e6, 288, null), 1000);
        int t = b.tank.get(c(4, 64, 0)), link = b.feed.get(c(0, 64, 0))[1];
        run(b.net, 200);
        assertEquals(1, b.net.flow(link), 0.02);
        assertEquals(800, b.net.mass(t), 5);
        run(b.net, 1200);
        assertTrue(b.net.mass(t) >= 0 && b.net.mass(t) < 5, "" + b.net.mass(t));
        assertTrue(b.net.flow(link) < 0.05, "" + b.net.flow(link)); // dry: it pulls on nothing, as a pump on an empty tank
        assertTrue(Double.isFinite(b.net.pressure(b.feed.get(c(0, 64, 0))[0])));
    }

    @Test
    void aSinkWithNoPressureTakesWhatComesAndNeverGives() {
        // Open to the air at the tank's foot: the tank drains through it, and an empty line gets nothing back.
        PipeGraph.Built b = line(new Feed(false, 100, 0, 288, null), 2000);
        int t = b.tank.get(c(4, 64, 0)), link = b.feed.get(c(0, 64, 0))[1];
        run(b.net, 30);
        assertTrue(b.net.flow(link) > 0.5, "" + b.net.flow(link));
        run(b.net, 1800);
        assertTrue(b.net.level(t) < 0.6, "" + b.net.level(t)); // down to about the sink's height (half a block)
        PipeGraph.Built dry = line(new Feed(false, 100, 0, 288, null), 0);
        run(dry.net, 60);
        assertEquals(0, dry.net.mass(dry.tank.get(c(4, 64, 0))), 1e-3); // the always-full pipes settling, a few grams at most
        assertTrue(dry.net.flow(dry.feed.get(c(0, 64, 0))[1]) >= -1e-9);
    }

    /** A 200 mm flue rising from y 64 to y 68, open at the bottom to a feed at y 63, its top open to the air or shut. */
    private static FlueGraph.Built chimney(Map<Long, Feed> feeds, boolean topOpen) {
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        for (int y = 64; y <= 68; y++) cells.put(c(0, y, 0), new FlueGraph.Cell(0.2, 1, y == 68 && !topOpen ? 0b01 : 0b11));
        return FlueGraph.build(cells, Map.of(), feeds, p -> true, 288);
    }

    @Test
    void aGasSourceVentsThroughAChimneyAtItsRateAndHeat() {
        FlueGraph.Built b = chimney(Map.of(c(0, 63, 0), new Feed(true, 0.01, 5000, 673, new double[]{1})), true);
        run(b.net, 120);
        assertEquals(1, b.vents.size());
        int vent = b.vents.values().iterator().next();
        assertEquals(0.01, b.net.flow(vent), 0.001);
        int top = b.at.get(c(0, 68, 0))[0];
        assertTrue(b.net.temperature(top) > 600, "" + b.net.temperature(top)); // no walls cooling it here
        assertEquals(1, b.net.smoke(top), 0.01);
    }

    @Test
    void aGasSinkTakesWhatASourceGives() {
        // A source at the foot, the flue shut at the top except for a sink beside its top cell.
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        for (int y = 64; y <= 68; y++) cells.put(c(0, y, 0), new FlueGraph.Cell(0.2, 1, y == 68 ? 0b100001 : 0b11));
        Map<Long, Feed> feeds = Map.of(c(0, 63, 0), new Feed(true, 0.02, 5000, 400, null),
                c(1, 68, 0), new Feed(false, 1, 0, 288, null));
        FlueGraph.Built b = FlueGraph.build(cells, Map.of(), feeds, p -> true, 288);
        run(b.net, 120);
        assertTrue(b.vents.isEmpty());
        assertEquals(0.02, b.net.flow(b.feed.get(c(1, 68, 0))[1]), 0.002);
    }
}
