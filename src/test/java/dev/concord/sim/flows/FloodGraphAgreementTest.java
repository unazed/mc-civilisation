package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The flood (what a network takes in) and the graph (how it's joined up) each read the joining
 * rules: as the game runs them, one after the other, every pipe the flood took must be joined to
 * its anchor in the graph built from it. If the two ever disagree, a pipe is in a network and
 * carries nothing.
 */
class FloodGraphAgreementTest {
    private static long c(int x, int y, int z) {
        return Cells.pack(x, y, z);
    }

    private static final int W = 16, E = 32, N = 4, S = 8, D = 1, U = 2;

    /** The cells joined to start through the built network's pipes. */
    private static Set<Long> reached(Map<Integer, List<Long>> paths, long start) {
        Map<Long, Set<Long>> adj = new HashMap<>();
        for (List<Long> path : paths.values()) for (int i = 0; i + 1 < path.size(); i++) {
            adj.computeIfAbsent(path.get(i), k -> new HashSet<>()).add(path.get(i + 1));
            adj.computeIfAbsent(path.get(i + 1), k -> new HashSet<>()).add(path.get(i));
        }
        Set<Long> seen = new HashSet<>(Set.of(start));
        ArrayDeque<Long> queue = new ArrayDeque<>(seen);
        while (!queue.isEmpty()) for (long q : adj.getOrDefault(queue.poll(), Set.of())) if (seen.add(q)) queue.add(q);
        return seen;
    }

    @Test
    void everyPipeTheFloodTakesIsJoinedInTheGraph() {
        // A tank at x 0; pipes to a pump at x 4 (inlet west, outlet east); pipes on to a tank at x 8.
        // A port at x 2 (works its sides out); a branch north from x 6 that's shut toward the main run;
        // and a riser of pipes up from x 1, opened up and down.
        Map<Long, PipeFlood.At> world = new HashMap<>();
        Map<Long, PipeGraph.Cell> cells = new HashMap<>();
        world.put(c(0, 0, 0), PipeFlood.At.tank(""));
        world.put(c(8, 0, 0), PipeFlood.At.tank(""));
        world.put(c(4, 0, 0), PipeFlood.At.pump(new int[]{-1, 0, 0}, new int[]{1, 0, 0}));
        int[][] pipes = {{1, 0, 0, W | E | U}, {3, 0, 0, W | E}, {5, 0, 0, W | E}, {6, 0, 0, W | E}, {7, 0, 0, W | E},
                {6, 0, -1, S}, {1, 1, 0, D | U}, {1, 2, 0, D}};
        for (int[] p : pipes) {
            world.put(c(p[0], p[1], p[2]), PipeFlood.At.pipe(p[3]));
            cells.put(c(p[0], p[1], p[2]), new PipeGraph.Cell(0.05, 1, p[3]));
        }
        world.put(c(2, 0, 0), PipeFlood.At.PIPE); // a port
        cells.put(c(2, 0, 0), new PipeGraph.Cell(0.05, 1));

        PipeFlood.Found f = PipeFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 100);
        Map<Long, PipeGraph.Cell> took = new HashMap<>();
        for (long p : f.pipes()) took.put(p, cells.get(p));
        Map<Long, PipeGraph.Tank> tanks = new HashMap<>();
        Map<Long, Long> tankCells = new HashMap<>();
        for (long t : f.tanks()) {
            tanks.put(t, new PipeGraph.Tank(0, 1, 0, 288, null));
            tankCells.put(t, t);
        }
        Map<Long, PipeGraph.Pump> pumps = new HashMap<>();
        for (long pm : f.pumps()) pumps.put(pm, new PipeGraph.Pump(new int[]{-1, 0, 0}, new int[]{1, 0, 0}, 0.05));
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, took, tanks, tankCells, Map.of(), pumps, Map.of(), Map.of(), q -> false, 288);

        assertEquals(Set.of(c(1, 0, 0), c(2, 0, 0), c(3, 0, 0), c(5, 0, 0), c(6, 0, 0), c(7, 0, 0), c(1, 1, 0), c(1, 2, 0)), f.pipes(),
                "the shut-off branch isn't taken");
        Set<Long> joined = reached(b.path, c(0, 0, 0));
        for (long p : f.pipes()) assertEquals(true, joined.contains(p), "pipe at " + Cells.x(p) + "," + Cells.y(p) + "," + Cells.z(p) + " is joined");
        assertEquals(true, joined.contains(c(8, 0, 0)), "through the pump to the far tank");
    }

    @Test
    void everyFlueTheFloodTakesIsJoinedInTheGraph() {
        // A firebox at the origin, mouth to the north; flues up from it, a port in the run, a branch east
        // opened toward it, and a flue in front of its mouth (which doesn't join it).
        Map<Long, FlueFlood.At> world = new HashMap<>();
        Map<Long, FlueGraph.Cell> cells = new HashMap<>();
        world.put(c(0, 0, 0), FlueFlood.At.firebox(c(0, 0, -1)));
        int[][] flues = {{0, 1, 0, D | U}, {0, 3, 0, D | U | E}, {1, 3, 0, W}, {0, 4, 0, D | U}, {0, 0, -1, S | U}};
        for (int[] p : flues) {
            world.put(c(p[0], p[1], p[2]), FlueFlood.At.flue(p[3]));
            cells.put(c(p[0], p[1], p[2]), new FlueGraph.Cell(0.2, 1, p[3]));
        }
        world.put(c(0, 2, 0), FlueFlood.At.FLUE); // a port
        cells.put(c(0, 2, 0), new FlueGraph.Cell(0.2, 1));

        FlueFlood.Found f = FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 100);
        Map<Long, FlueGraph.Cell> took = new HashMap<>();
        for (long p : f.flues()) took.put(p, cells.get(p));
        FlueGraph.Built b = FlueGraph.build(took, Map.of(c(0, 0, 0), c(0, 0, -1)), q -> true, 288);

        assertEquals(Set.of(c(0, 1, 0), c(0, 2, 0), c(0, 3, 0), c(1, 3, 0), c(0, 4, 0)), f.flues(), "not the flue at its mouth");
        Set<Long> joined = reached(b.path, c(0, 0, 0));
        for (long p : f.flues()) assertEquals(true, joined.contains(p), "flue at " + Cells.x(p) + "," + Cells.y(p) + "," + Cells.z(p) + " is joined");
    }
}
