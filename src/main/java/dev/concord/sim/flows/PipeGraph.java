package dev.concord.sim.flows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * Liquid pipes as a network (slice 4 of heat, gas and liquids), the liquid side of FlueGraph. Pipe
 * cells join face to face, any bores; a tank (a column of stacked tank cells) is an open-topped tank
 * node joined by every pipe touching any of its cells; an intake is a fixed node at the depth of the
 * water over it; a pipe end whose far face is open spills (one way: an end in the air can't draw).
 * Straight runs collapse into one pipe between key cells, as for flues. Pure: the game hands it
 * cells, it hands back the network and where everything is in it.
 */
public final class PipeGraph {
    private static final int SPACING = 8;

    /** A pipe cell: its bore (m) and how far its valve is open (0 to 1). */
    public record Cell(double bore, double open) {
    }

    /** A column of tank cells: its floor cell's height, how many cells tall, and what it holds now (kg, K, shares). */
    public record Tank(int floorY, int height, double mass, double kelvin, double[] shares) {
    }

    /** An intake: the head of water over it (Pa), what that water carries, and its temperature (K). */
    public record Intake(double pascals, double[] shares, double kelvin) {
    }

    private record Run(long a, long b, int length, double bore, double open, List<Long> inner) {
    }

    public static final class Built {
        public final FluidNetwork net;
        /** Every pipe cell: the node it reads as, and its pipe (−1 if none). */
        public final Map<Long, int[]> at = new HashMap<>();
        /** A tank's node by any of its cells, and by its floor cell. */
        public final Map<Long, Integer> tankAt = new HashMap<>(), tank = new HashMap<>();
        /** An intake's fixed node, by its cell. */
        public final Map<Long, Integer> intake = new HashMap<>();
        /** A spilling end: the open cell it spills into, and its pipe (flow out positive). */
        public final Map<Long, Integer> spills = new HashMap<>();
        /** Each pipe's cells in order from its first end to its second, and each pipe's bore. */
        public final Map<Integer, List<Long>> path = new HashMap<>();
        public final Map<Integer, Double> bore = new HashMap<>();
        public final Map<Integer, Long> cellOf = new HashMap<>();

        Built(FluidNetwork net) {
            this.net = net;
        }
    }

    private PipeGraph() {
    }

    private static final int[][] DIRS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    private static long step(long p, int dx, int dy, int dz) {
        return FlueGraph.pack(FlueGraph.x(p) + dx, FlueGraph.y(p) + dy, FlueGraph.z(p) + dz);
    }

    private static int y(long p) {
        return FlueGraph.y(p);
    }

    /**
     * Builds the network of one fluid. pipes: the pipe cells; tanks: each tank column by its floor
     * cell, with tankCells mapping every tank cell to its floor cell; intakes: by cell; open: whether a
     * cell an end would spill into is open.
     */
    public static Built build(Fluid fluid, Map<Long, Cell> pipes, Map<Long, Tank> tanks, Map<Long, Long> tankCells,
                              Map<Long, Intake> intakes, LongPredicate open, double ambient) {
        // What each pipe cell joins: pipes, and the tanks and intakes beside it (by a stand-in cell: the tank's floor, the intake).
        Map<Long, List<Long>> links = new HashMap<>();
        Map<Long, Long> endOf = new HashMap<>(); // a link's far end for joins into tanks and intakes
        for (long c : pipes.keySet()) {
            List<Long> ns = new ArrayList<>();
            for (int[] d : DIRS) {
                long q = step(c, d[0], d[1], d[2]);
                if (pipes.containsKey(q) || intakes.containsKey(q)) ns.add(q);
                else if (tankCells.containsKey(q)) {
                    ns.add(q);
                    endOf.put(q, tankCells.get(q));
                }
            }
            links.put(c, ns);
        }
        Set<Long> keys = new HashSet<>();
        for (long c : pipes.keySet()) {
            List<Long> ns = links.get(c);
            boolean key = ns.size() != 2 || Math.floorMod(FlueGraph.x(c) + y(c) + FlueGraph.z(c), SPACING) == 0;
            for (long q : ns) {
                if (!pipes.containsKey(q) || pipes.get(q).bore() != pipes.get(c).bore()) key = true;
            }
            if (key) keys.add(c);
        }
        List<Run> runs;
        while (true) {
            runs = runs(pipes, links, keys);
            Set<Long> covered = new HashSet<>(keys);
            for (Run r : runs) covered.addAll(r.inner());
            Long stray = null;
            for (long c : pipes.keySet()) if (!covered.contains(c)) {
                stray = c;
                break;
            }
            if (stray == null) break;
            keys.add(stray);
        }
        Map<Long, Double> volume = new HashMap<>();
        for (Run r : runs) {
            double half = Math.PI * r.bore() * r.bore() / 4 * r.length() / 2;
            volume.merge(r.a(), half, Double::sum);
            volume.merge(r.b(), half, Double::sum);
        }
        FluidNetwork net = new FluidNetwork(fluid);
        net.ambient(ambient);
        Built out = new Built(net);
        Map<Long, Integer> node = new HashMap<>();
        for (var e : tanks.entrySet()) {
            Tank t = e.getValue();
            int n = net.tank(1, t.floorY(), t.height());
            net.mass(n, t.mass());
            net.temperature(n, t.kelvin());
            if (t.shares() != null) net.shares(n, t.shares());
            node.put(e.getKey(), n);
            out.tank.put(e.getKey(), n);
            out.cellOf.put(n, e.getKey());
        }
        for (var e : tankCells.entrySet()) out.tankAt.put(e.getKey(), node.get(e.getValue()));
        for (var e : intakes.entrySet()) {
            Intake in = e.getValue();
            int n = net.fixed(y(e.getKey()) + 0.5, in.pascals());
            if (in.shares() != null) net.shares(n, in.shares());
            node.put(e.getKey(), n);
            out.intake.put(e.getKey(), n);
            out.cellOf.put(n, e.getKey());
        }
        for (long k : keys) {
            int n = net.junction(Math.max(1e-4, volume.getOrDefault(k, 0.0)), y(k) + 0.5);
            node.put(k, n);
            out.cellOf.put(n, k);
            out.at.put(k, new int[]{n, -1});
        }
        for (Run r : runs) {
            long a = endOf.getOrDefault(r.a(), r.a()), b = endOf.getOrDefault(r.b(), r.b());
            int p = net.pipe(node.get(a), node.get(b), r.length(), r.bore());
            net.roughness(p, 2.6e-4); // cast iron
            if (r.open() < 1) net.valve(p, r.open());
            out.bore.put(p, r.bore());
            List<Long> cells = new ArrayList<>();
            cells.add(r.a());
            cells.addAll(r.inner());
            cells.add(r.b());
            out.path.put(p, cells);
            for (long c : r.inner()) out.at.put(c, new int[]{node.get(r.a()), p});
            for (long end : new long[]{r.a(), r.b()}) {
                int[] at = out.at.get(end);
                if (at != null && at[1] < 0) at[1] = p;
            }
        }
        // Spilling ends: a key cell with one neighbour, the face opposite it open.
        for (long c : keys) {
            List<Long> ns = links.get(c);
            if (ns.size() != 1) continue;
            long o = ns.get(0);
            long face = step(c, FlueGraph.x(c) - FlueGraph.x(o), y(c) - y(o), FlueGraph.z(c) - FlueGraph.z(o));
            if (!open.test(face)) continue;
            double bore = pipes.get(c).bore();
            int v = net.open(y(c) + 0.5 + 0.5 * (y(face) - y(c)));
            int p = net.pipe(node.get(c), v, 0.5, bore);
            net.minorLoss(p, 1);
            net.oneWay(p, true);
            if (pipes.get(c).open() < 1) net.valve(p, pipes.get(c).open());
            out.spills.put(face, p);
            out.bore.put(p, bore);
            out.path.put(p, List.of(c, face));
            int[] at = out.at.get(c);
            if (at[1] < 0) at[1] = p;
        }
        return out;
    }

    private static List<Run> runs(Map<Long, Cell> pipes, Map<Long, List<Long>> links, Set<Long> keys) {
        List<Run> runs = new ArrayList<>();
        Set<String> done = new HashSet<>();
        for (long k : keys) {
            for (long first : links.get(k)) {
                if (!pipes.containsKey(first)) {
                    // Into a tank or an intake: one step, through this cell's valve.
                    if (done.add(k + ">" + first)) runs.add(new Run(k, first, 1, pipes.get(k).bore(), pipes.get(k).open(), List.of()));
                    continue;
                }
                if (done.contains(k + ">" + first)) continue;
                List<Long> inner = new ArrayList<>();
                long prev = k, cur = first;
                double open = Math.min(pipes.get(k).open(), pipes.get(cur).open());
                int length = 1;
                while (!keys.contains(cur)) {
                    inner.add(cur);
                    long next = cur;
                    for (long q : links.get(cur)) if (q != prev) next = q;
                    prev = cur;
                    cur = next;
                    open = Math.min(open, pipes.get(cur).open());
                    length++;
                }
                done.add(k + ">" + first);
                done.add(cur + ">" + prev);
                runs.add(new Run(k, cur, length, pipes.get(k).bore(), open, inner));
            }
        }
        return runs;
    }
}
