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
    void aChimneyDrawsATenthOfAKiloASecond() {
        // A square metre of grate: the flue's bore holds it back, a third of a good chimney's 0.3 kg/s.
        double a = air(5, 0.2, 1, 900, false);
        System.out.println("5 m of 0.2 m at 900 K: " + a * 1000 + " g/s");
        assertTrue(a > 0.08 && a < 0.16, "" + a);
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
    void aBlowerBlowsMoreAndANarrowFlueHoldsItBack() {
        double still = air(5, 0.2, 1, 900, false), blown = air(5, 0.2, 1, 900, false, 120);
        System.out.println("blown 120 Pa: " + blown * 1000 + " g/s (still " + still * 1000 + "); 0.1 m: "
                + air(5, 0.1, 1, 900, false, 120) * 1000 + ", 0.4 m: " + air(5, 0.4, 1, 900, false, 120) * 1000);
        assertTrue(blown > 1.5 * still);
        assertTrue(air(5, 0.1, 1, 900, false, 120) < air(5, 0.4, 1, 900, false, 120));
    }

    /** A chimney over the firebox, cold, as the game builds it. */
    private static FlueGraph.Built chimney(int height, double bore) {
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        for (int i = 1; i <= height; i++) cells.put(FlueGraph.pack(0, 64 + i, 0), new FlueGraph.Cell(bore, 1));
        return FlueGraph.build(cells, Set.of(FIRE), p -> true, Fluid.AMBIENT);
    }

    /** A second as the game steps it (Flues.stepNets): the fire and its fuel, the walls' loss to the outside, four steps. What the walls took (J). */
    private static double second(FlueGraph.Built b, double fireK, double fuel) {
        b.fire(FIRE, fireK, fuel);
        double walls = 0;
        for (double w : b.walls(2, node -> Fluid.AMBIENT).values()) walls += w;
        for (int i = 0; i < 4; i++) b.step(0.25);
        return walls;
    }

    @Test
    void aColdChimneyDrawsNothing() {
        // No fire: the flue is full of air as cold as the air outside, and nothing moves in it.
        FlueGraph.Built b = chimney(10, 0.2);
        for (int i = 0; i < 4 * 300; i++) b.step(0.25);
        assertEquals(0, b.net.flow(b.grate.get(FIRE)), 1e-6);
        assertEquals(0, b.net.gauge(b.firebox.get(FIRE)), 1e-3);
    }

    @Test
    void aColdChimneyWarmsUpAndItsDraughtBuilds() {
        // Nothing held but the fire, which warms over a minute as a lit firebox does: the flue's gas starts
        // at the outside's temperature and is warmed only by what the fire sends up, less what its walls
        // lose. At a square metre of grate's flow the gas fills the chimney in about a second, so its
        // draught follows the fire.
        FlueGraph.Built b = chimney(12, 0.2);
        int fire = b.firebox.get(FIRE), top = b.at.get(FlueGraph.pack(0, 76, 0))[0];
        assertEquals(Fluid.AMBIENT, b.net.temperature(top), 1e-9);
        double firstAir = 0, early = 0, firstTop = 0;
        for (int s = 1; s <= 180; s++) {
            double fireK = Fluid.AMBIENT + (900 - Fluid.AMBIENT) * Math.min(1, s / 60.0);
            second(b, fireK, 0.01);
            if (s == 5) {
                firstAir = b.net.flow(b.grate.get(FIRE));
                early = -b.net.gauge(fire);
                firstTop = b.net.temperature(top);
            }
        }
        double air = b.net.flow(b.grate.get(FIRE)), draught = -b.net.gauge(fire);
        System.out.println("cold start: " + firstAir * 1000 + " g/s, " + early + " Pa and the top at " + firstTop + " K after 5 s; warm: "
                + air * 1000 + " g/s, " + draught + " Pa, the top at " + b.net.temperature(top) + " K");
        assertTrue(firstTop < 400, "" + firstTop); // the fire's barely warm yet
        assertTrue(firstAir < 0.5 * air, firstAir + " -> " + air); // a cold chimney hardly draws
        assertTrue(draught > 2 * early && draught > 15, early + " -> " + draught);
        assertTrue(air > 0.08 && air < 0.25, "" + air);
        // Warm, but cooler than the fire: its walls take their share on the way up.
        assertTrue(b.net.temperature(top) > 500 && b.net.temperature(top) < 880, "" + b.net.temperature(top));
        for (int n : b.cellOf.keySet()) assertTrue(b.net.temperature(n) <= 900 + 1e-6 && b.net.temperature(n) >= Fluid.AMBIENT - 1e-6, "" + b.net.temperature(n));
    }

    @Test
    void heatStillAddsUpWhenItsStepsAreSplit() {
        // As the game steps it (Flues: a quarter second at a time), with a narrow flue and a blown grate,
        // so the gas leaves a cell faster than a quarter second holds and the steps are split.
        FlueGraph.Built b = chimney(3, 0.1);
        b.net.boost(b.grate.get(FIRE), 400);
        int[] ends = {b.vents.values().iterator().next(), b.mouth.get(FIRE), b.grate.get(FIRE)};
        double given = 0, walls = 0, left = 0, start = held(b);
        boolean split = false;
        for (int s = 0; s < 120; s++) {
            walls += second(b, 900 + 2 * s, 0.02);
            for (int p : ends) left += b.carried(p);
            given += b.given(FIRE);
            split |= b.net.turnover() * 0.25 > 1;
        }
        double gained = held(b) - start;
        System.out.println("split: fire gave " + given + " J: walls " + walls + ", left " + left + ", held " + gained);
        assertTrue(split, "never fast enough to split");
        assertEquals(given, walls + left + gained, 1e-6 * given);
    }

    /** Heat the gas in the network holds above the outside's temperature (J). */
    private static double held(FlueGraph.Built b) {
        double j = 0;
        for (int n : b.cellOf.keySet()) j += b.net.mass(n) * (b.net.temperature(n) - Fluid.AMBIENT);
        return j * b.net.fluid().specificHeat();
    }

    @Test
    void theFireGivesExactlyWhatItsGasCarriesOffAndHolds() {
        // From cold: what the fire gave = what the walls took + what left by the vent, the grate and
        // the door's gaps + what the gas still holds. The grate's air alone comes well short of it.
        FlueGraph.Built b = chimney(12, 0.2);
        double cp = b.net.fluid().specificHeat(), fuel = 0.01; // about what its air burns: 15 kg of air a kg
        int fire = b.firebox.get(FIRE);
        int[] ends = {b.vents.values().iterator().next(), b.mouth.get(FIRE), b.grate.get(FIRE)};
        double given = 0, walls = 0, left = 0, grateOnly = 0, start = held(b);
        double through = 0, smoked = 0, massAtStart = 0;
        for (int n : b.cellOf.keySet()) massAtStart += b.net.mass(n);
        for (int s = 0; s < 240; s++) {
            double fireK = 600 + s; // a fire coming up to heat
            b.fire(FIRE, fireK, fuel);
            for (double w : b.walls(2, node -> Fluid.AMBIENT).values()) walls += w;
            for (int i = 0; i < 4; i++) {
                b.step(0.25);
                for (int p : ends) left += b.carried(p); // nothing, when it's the outside's air coming in
                // What passed each end, counted the same way: in by the grate, out by the vent and the door's gaps.
                through += b.passed(ends[2], true)[0] - b.passed(ends[2], false)[0];
                for (int p : new int[]{ends[0], ends[1]}) {
                    double[] out = b.passed(p, true);
                    through -= out[0] - b.passed(p, false)[0];
                    smoked += out[1];
                }
                grateOnly += Math.max(0, b.net.flow(b.grate.get(FIRE))) * 0.25 * cp * (fireK - Fluid.AMBIENT);
            }
            given += b.given(FIRE);
        }
        double gained = held(b) - start, mass = -massAtStart;
        for (int n : b.cellOf.keySet()) mass += b.net.mass(n);
        // The gas adds up too: what came in and burnt = what's held more than at the start; and the smoke let out is at most the fuel's.
        assertEquals(mass, through + fuel * 240, 1e-6 * fuel * 240);
        assertTrue(smoked > 0.9 * fuel * 240 && smoked <= fuel * 240, "" + smoked);
        System.out.println("fire gave " + given + " J: walls " + walls + ", left " + left + ", held " + gained + "; the grate's air alone " + grateOnly);
        assertTrue(given > 1e5, "" + given);
        assertEquals(given, walls + left + gained, 1e-6 * given);
        assertTrue(given > 1.04 * grateOnly, given + " against " + grateOnly); // the fuel's own mass is gas too
        assertEquals(0, b.given(FIRE), 0); // asked, it starts again
    }

    // Sides as bits: down 1, up 2, north 4, south 8, west 16, east 32.

    /** A chimney of three flues over the firebox with these sides, and the air it draws at 900 K. */
    private static FlueGraph.Built sided(int... sides) {
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        for (int i = 0; i < sides.length; i++) cells.put(FlueGraph.pack(0, 65 + i, 0), new FlueGraph.Cell(0.2, 1, sides[i]));
        return FlueGraph.build(cells, Set.of(FIRE), p -> true, Fluid.AMBIENT);
    }

    @Test
    void aFlueVentsOnlyThroughASideLeftOpen() {
        // The top one shut above: no vent, and nothing drawn.
        FlueGraph.Built capped = sided(1 | 2, 1 | 2, 1);
        assertTrue(capped.vents.isEmpty());
        // Open above: it vents there.
        FlueGraph.Built open = sided(1 | 2, 1 | 2, 1 | 2);
        assertEquals(Set.of(FlueGraph.pack(0, 68, 0)), open.vents.keySet());
        for (int i = 0; i < 60; i++) second(open, 900, 0);
        assertTrue(open.net.flow(open.grate.get(FIRE)) > 0.005, "" + open.net.flow(open.grate.get(FIRE)));
    }

    @Test
    void aSideOpenedPartWayUpVentsThereAsWell() {
        FlueGraph.Built b = sided(1 | 2 | 32, 1 | 2, 1 | 2);
        assertEquals(Set.of(FlueGraph.pack(1, 65, 0), FlueGraph.pack(0, 68, 0)), b.vents.keySet());
    }
}
