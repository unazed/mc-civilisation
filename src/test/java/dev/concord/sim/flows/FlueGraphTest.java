package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlueGraphTest {
    private static final long FIRE = FlueGraph.pack(0, 64, 0);

    /** A firebox at 64 with a chimney of so many cells of a bore over it; the air through its grate (kg/s) after a while held at fireK. */
    static double air(int height, double bore, double open, double fireK, boolean capped) {
        return air(height, bore, open, fireK, capped, 0);
    }

    static double air(int height, double bore, double open, double fireK, boolean capped, double blown) {
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        for (int i = 1; i <= height; i++) cells.put(FlueGraph.pack(0, 64 + i, 0), new FlueGraph.Cell(bore, i == 2 ? open : 1));
        long top = FlueGraph.pack(0, 65 + height, 0);
        FlueGraph.Built b = FlueGraph.build(cells, Set.of(FIRE), p -> !capped || p != top, Fluid.AMBIENT);
        int n = b.firebox.get(FIRE);
        b.net.holdTemperature(n, fireK);
        b.net.boost(b.grate.get(FIRE), blown);
        for (var e : b.net.nodes() > 0 ? b.cellOf.entrySet() : java.util.Set.<Map.Entry<Integer, Long>>of()) {
            if (e.getKey() != n) b.net.holdTemperature(e.getKey(), fireK - 100);
        }
        for (int i = 0; i < 4 * 120; i++) b.net.step(0.25);
        return b.net.flow(b.grate.get(FIRE));
    }

    @Test
    void aChimneyDrawsAFewGramsASecond() {
        double a = air(5, 0.2, 1, 900, false);
        System.out.println("5 m of 0.2 m at 900 K: " + a * 1000 + " g/s");
        assertTrue(a > 0.004 && a < 0.012, "" + a);
    }

    @Test
    void tallerAndWiderDrawMore() {
        assertTrue(air(10, 0.2, 1, 900, false) > air(5, 0.2, 1, 900, false));
        assertTrue(air(5, 0.4, 1, 900, false) > air(5, 0.1, 1, 900, false));
        System.out.println("0.1: " + air(5, 0.1, 1, 900, false) * 1000 + ", 0.4: " + air(5, 0.4, 1, 900, false) * 1000);
    }

    @Test
    void aCappedChimneyOrAShutDamperDrawsNothingAndOnePartOpenDrawsLess() {
        assertEquals(0, air(5, 0.2, 1, 900, true), 1e-5);
        assertEquals(0, air(5, 0.2, 0, 900, false), 1e-5);
        double full = air(5, 0.2, 1, 900, false);
        double half = air(5, 0.2, 0.5, 900, false) / full, quarter = air(5, 0.2, 0.25, 900, false) / full;
        System.out.println("damper half " + half + ", quarter " + quarter);
        assertTrue(half > 0.8 && half < 0.95, "" + half);
        assertTrue(quarter > 0.35 && quarter < 0.65, "" + quarter);
    }

    @Test
    void runsCollapseAndEveryCellIsInOne() {
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        for (int i = 1; i <= 20; i++) cells.put(FlueGraph.pack(0, 64 + i, 0), new FlueGraph.Cell(0.2, 1));
        for (int i = 1; i <= 6; i++) cells.put(FlueGraph.pack(i, 84, 0), new FlueGraph.Cell(0.2, 1)); // a bend at the top, out sideways
        FlueGraph.Built b = FlueGraph.build(cells, Set.of(FIRE), p -> true, Fluid.AMBIENT);
        assertEquals(cells.size(), b.at.size());
        assertTrue(b.net.nodes() < 12, "" + b.net.nodes());
        assertEquals(1, b.vents.size());
        assertTrue(b.vents.containsKey(FlueGraph.pack(7, 84, 0)));
    }

    @Test
    void aRingStillBuilds() {
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        int[][] ring = {{1, 65, 1}, {1, 65, 2}, {2, 65, 2}, {2, 65, 1}}; // x+y+z never a multiple of 8
        for (int[] c : ring) cells.put(FlueGraph.pack(c[0], c[1], c[2]), new FlueGraph.Cell(0.1, 1));
        FlueGraph.Built b = FlueGraph.build(cells, Set.of(), p -> true, Fluid.AMBIENT);
        assertEquals(4, b.at.size());
    }

    @Test
    void aFireboxTakesAFlueOnAnyFaceButItsMouth() {
        // Mouth to the north (z − 1); a chimney up from the back (z + 1), and a pipe stub at the mouth.
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        for (int y = 64; y <= 70; y++) cells.put(FlueGraph.pack(0, y, 1), new FlueGraph.Cell(0.2, 1));
        cells.put(FlueGraph.pack(0, 64, -1), new FlueGraph.Cell(0.2, 1));
        FlueGraph.Built b = FlueGraph.build(cells, Map.of(FIRE, FlueGraph.pack(0, 64, -1)), p -> true, Fluid.AMBIENT);
        int n = b.firebox.get(FIRE);
        b.net.holdTemperature(n, 900);
        for (int i = 0; i < 4 * 120; i++) b.net.step(0.25);
        assertTrue(b.net.flow(b.grate.get(FIRE)) > 0.004, "" + b.net.flow(b.grate.get(FIRE)));
        // The stub at the mouth isn't joined: it stands alone, and still gas.
        int[] stub = b.at.get(FlueGraph.pack(0, 64, -1));
        assertTrue(stub[1] < 0 || Math.abs(b.net.flow(stub[1])) < 1e-6);
    }

    @Test
    void bellowsBlowMoreAndANarrowFlueHoldsThemBack() {
        double still = air(5, 0.2, 1, 900, false), blown = air(5, 0.2, 1, 900, false, 120);
        System.out.println("blown 120 Pa: " + blown * 1000 + " g/s (still " + still * 1000 + "); 0.1 m: "
                + air(5, 0.1, 1, 900, false, 120) * 1000 + ", 0.4 m: " + air(5, 0.4, 1, 900, false, 120) * 1000);
        assertTrue(blown > 1.5 * still);
        assertTrue(air(5, 0.1, 1, 900, false, 120) < air(5, 0.4, 1, 900, false, 120));
    }
}
