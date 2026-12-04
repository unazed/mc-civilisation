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

    /** Every side open; and sides worked out from what's around the cell (see {@link Cell}). */
    public static final int ALL = 63, AUTO = -1;

    /**
     * A pipe cell: its bore (m), how far its valve is open (0 to 1), whether it joins only above and
     * below (a well head's riser), and the sides it's open on (bits: down, up, north, south, west,
     * east; set with the wrench). It joins what's on an open side (two pipes only where both are open
     * to each other), and an open side with nothing on it is an open end: it spills there. AUTO (a
     * port, a riser): open to whatever joins it, and with one thing only on it, on the far side from that.
     */
    public record Cell(double bore, double open, boolean vertical, int sides) {
        public Cell(double bore, double open) {
            this(bore, open, false, AUTO);
        }

        public Cell(double bore, double open, boolean vertical) {
            this(bore, open, vertical, AUTO);
        }

        public Cell(double bore, double open, int sides) {
            this(bore, open, false, sides);
        }
    }

    /**
     * A column of tank cells: its floor cell's height, how many cells tall, and what it holds now (kg, K,
     * shares); and whether a pipe meets it at the pipe's own height (a tank's wall: one over the water
     * pours in and draws nothing) or at its floor wherever it touches (a shallow trough).
     */
    public record Tank(double floorY, double height, double mass, double kelvin, double[] shares, double area, boolean ports, boolean overflows) {
        public Tank(double floorY, double height, double mass, double kelvin, double[] shares, double area, boolean ports) {
            this(floorY, height, mass, kelvin, shares, area, ports, !ports);
        }

        /** A column of tank blocks: a square metre across, pipes meeting it where they touch; its float valve shuts it full. */
        public Tank(double floorY, double height, double mass, double kelvin, double[] shares) {
            this(floorY, height, mass, kelvin, shares, 1, true);
        }

        /** A trough so wide: pipes meet it at its floor, and full it runs over. */
        public Tank(double floorY, double height, double mass, double kelvin, double[] shares, double area) {
            this(floorY, height, mass, kelvin, shares, area, false);
        }

        /** The same, set to run over when full (no float valve) or not. */
        public Tank overflowing(boolean on) {
            return new Tank(floorY, height, mass, kelvin, shares, area, ports, on);
        }
    }

    /**
     * How far over its tank's floor a pipe (or a pump's stub) at `from` meets the tank cell `at` (m):
     * the foot of the cell from the side or below (so a pipe on a tank's lowest block drains all of
     * it, softened from the pipe's middle), its top from above. 0 for a trough.
     */
    private static double port(Map<Long, Tank> tanks, Map<Long, Long> tankCells, long from, long at) {
        Tank t = tanks.get(tankCells.get(at));
        if (t == null || !t.ports()) return 0;
        double y = y(at) + (y(from) > y(at) ? 1 : 0);
        return Math.max(0, y - t.floorY());
    }

    /** An intake: the head of water over it (Pa), what that water carries, and its temperature (K). */
    public record Intake(double pascals, double[] shares, double kelvin) {
    }

    /** A pump: the steps from its cell to the pipe on its inlet face and to the one on its outlet face, and its bore (m). */
    public record Pump(int[] in, int[] out, double bore) {
    }

    /**
     * A well's water: the height of its surface (m), what it carries, and how the ground resists giving
     * it (Pa a kg/s; 0: it gives whatever's asked). With a resistance the pipes draw from the well's
     * own water, which the ground's water seeps into: drawn hard it stands lower than the water around it.
     */
    public record Well(double level, double[] shares, double resistance) {
        public Well(double level, double[] shares) {
            this(level, shares, 0);
        }
    }

    /** The water standing in a well's shaft, as a volume (m³). */
    private static final double BORE = 0.05;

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
        /** A pump's pipe (inlet to outlet), and a well's fixed node, by their cells. */
        public final Map<Long, Integer> pump = new HashMap<>(), well = new HashMap<>();
        /** A well with a resistance: its own water's node and the pipe the ground's water seeps in by (flow in positive), by its cell. */
        public final Map<Long, Integer> wellBore = new HashMap<>(), seep = new HashMap<>();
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
        return build(fluid, pipes, tanks, tankCells, intakes, Map.of(), Map.of(), Map.of(), open, ambient);
    }

    /**
     * As above, with pumps (by cell) and wells (by their head's cell): wellPipes maps each pipe cell
     * standing in a well's water to that well. A pipe on a pump's inlet or outlet face joins it there
     * (a pump is two small volumes with the pump between them), and so does a tank or an intake set
     * straight against one; an outlet with nothing on it and its face open spills, as a pipe's open end
     * does (shut in by a block it's sealed, and the pump pushes against that); a pipe in a well's water
     * draws from it.
     */
    public static Built build(Fluid fluid, Map<Long, Cell> pipes, Map<Long, Tank> tanks, Map<Long, Long> tankCells,
                              Map<Long, Intake> intakes, Map<Long, Pump> pumps, Map<Long, Well> wells, Map<Long, Long> wellPipes,
                              LongPredicate open, double ambient) {
        // A pump's faces and every well join pipes through stand-ins: keys no cell packs to.
        Map<Long, Long> inKey = new HashMap<>(), outKey = new HashMap<>(), wellKey = new HashMap<>(), real = new HashMap<>();
        long next = Long.MIN_VALUE;
        for (long c : pumps.keySet()) {
            inKey.put(c, next);
            real.put(next++, c);
            outKey.put(c, next);
            real.put(next++, c);
        }
        for (long w : wells.keySet()) wellKey.put(w, next++);
        // What each pipe cell joins: pipes, and the tanks and intakes beside it (by a stand-in cell: the tank's floor, the intake).
        Map<Long, List<Long>> links = new HashMap<>();
        Map<Long, Long> endOf = new HashMap<>(); // a link's far end for joins into tanks and intakes
        Map<Long, List<Long>> ends = new HashMap<>(); // each cell's open sides with nothing on them: the cells they'd spill into
        for (long c : pipes.keySet()) {
            List<Long> ns = new ArrayList<>();
            int sides = pipes.get(c).sides(), joined = 0;
            for (int i = 0; i < 6; i++) {
                int[] d = DIRS[i];
                if (sides != AUTO && (sides >> i & 1) == 0) continue;
                long q = step(c, d[0], d[1], d[2]);
                if (d[1] == 0 && (pipes.get(c).vertical() || pipes.containsKey(q) && pipes.get(q).vertical())) continue;
                int before = ns.size();
                if (pipes.containsKey(q)) {
                    int other = pipes.get(q).sides();
                    if (other == AUTO || (other >> (i ^ 1) & 1) != 0) ns.add(q);
                } else if (intakes.containsKey(q)) ns.add(q);
                else if (tankCells.containsKey(q)) {
                    ns.add(q);
                    endOf.put(q, tankCells.get(q));
                } else if (pumps.containsKey(q)) {
                    Pump pm = pumps.get(q);
                    if (step(q, pm.in()[0], pm.in()[1], pm.in()[2]) == c) ns.add(inKey.get(q));
                    else if (step(q, pm.out()[0], pm.out()[1], pm.out()[2]) == c) ns.add(outKey.get(q));
                }
                if (ns.size() > before) joined |= 1 << i;
            }
            Long w = wellPipes.get(c);
            boolean wet = w != null && wellKey.containsKey(w);
            if (wet) ns.add(wellKey.get(w));
            links.put(c, ns);
            // Worked out: an end (one thing on it) is open on the far side from that.
            if (sides == AUTO) sides = ns.size() == 1 && joined != 0 ? joined | 1 << (Integer.numberOfTrailingZeros(joined) ^ 1) : joined;
            if (wet) continue; // standing in a well's water it draws from it, and spills nowhere
            for (int i = 0; i < 6; i++) {
                if ((sides >> i & 1) == 0 || (joined >> i & 1) != 0) continue;
                long q = step(c, DIRS[i][0], DIRS[i][1], DIRS[i][2]);
                if (pipes.containsKey(q) || tankCells.containsKey(q) || intakes.containsKey(q) || pumps.containsKey(q)) continue;
                ends.computeIfAbsent(c, k -> new ArrayList<>()).add(q);
            }
        }
        Set<Long> keys = new HashSet<>();
        for (long c : pipes.keySet()) {
            List<Long> ns = links.get(c);
            boolean key = ns.size() != 2 || ends.containsKey(c) || Math.floorMod(FlueGraph.x(c) + y(c) + FlueGraph.z(c), SPACING) == 0;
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
            int n = net.tank(t.area(), t.floorY(), t.height());
            if (!t.overflows()) net.floatValve(n); // a tank, unless it's set to run over (a channel run always does)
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
        for (var e : pumps.entrySet()) {
            long c = e.getKey();
            int a = net.junction(1e-3, y(c) + 0.5), b = net.junction(1e-3, y(c) + 0.5);
            node.put(inKey.get(c), a);
            node.put(outKey.get(c), b);
            out.cellOf.put(a, c);
            out.cellOf.put(b, c);
            int p = net.pipe(a, b, 1, e.getValue().bore());
            net.oneWay(p, true);
            out.pump.put(c, p);
            out.at.put(c, new int[]{b, p});
        }
        for (var e : wells.entrySet()) {
            Well w = e.getValue();
            int n = net.open(w.level());
            if (w.shares() != null) net.shares(n, w.shares());
            out.well.put(e.getKey(), n);
            out.cellOf.put(n, e.getKey());
            if (w.resistance() > 0) {
                int bore = net.junction(BORE, w.level());
                if (w.shares() != null) net.shares(bore, w.shares());
                int seep = net.pipe(n, bore, 1, 1);
                net.resistance(seep, w.resistance());
                out.wellBore.put(e.getKey(), bore);
                out.seep.put(e.getKey(), seep);
                out.cellOf.put(bore, e.getKey());
                n = bore;
            }
            node.put(wellKey.get(e.getKey()), n);
        }
        // A tank or an intake straight against a pump's inlet or outlet: joined by the pump's own stub.
        for (var e : pumps.entrySet()) {
            long c = e.getKey();
            Pump pm = e.getValue();
            for (boolean inlet : new boolean[]{true, false}) {
                int[] d = inlet ? pm.in() : pm.out();
                long q = step(c, d[0], d[1], d[2]);
                Integer other = tankCells.containsKey(q) ? node.get(tankCells.get(q)) : intakes.containsKey(q) ? node.get(q) : null;
                int mine = node.get(inlet ? inKey.get(c) : outKey.get(c));
                if (other == null) {
                    // Nothing on it: an open outlet pours out (an open inlet only finds air, and gets nothing).
                    if (inlet || pipes.containsKey(q) || !open.test(q)) continue;
                    int air = net.open(y(c) + 0.5 + 0.5 * (y(q) - y(c)));
                    int spill = net.pipe(mine, air, 0.5, pm.bore());
                    net.minorLoss(spill, 1);
                    net.oneWay(spill, true);
                    out.spills.put(q, spill);
                    out.bore.put(spill, pm.bore());
                    out.path.put(spill, List.of(c, q));
                    continue;
                }
                int p = inlet ? net.pipe(other, mine, 0.5, pm.bore()) : net.pipe(mine, other, 0.5, pm.bore());
                if (tankCells.containsKey(q)) net.port(p, other, port(tanks, tankCells, c, q));
                out.bore.put(p, pm.bore());
                out.path.put(p, inlet ? List.of(q, c) : List.of(c, q));
            }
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
            // Into a tank: at the height the pipe meets it, not its floor.
            if (tankCells.containsKey(r.b()) && endOf.containsKey(r.b())) net.port(p, node.get(b), port(tanks, tankCells, r.a(), r.b()));
            if (r.open() < 1) net.valve(p, r.open());
            out.bore.put(p, r.bore());
            List<Long> cells = new ArrayList<>();
            cells.add(r.a());
            cells.addAll(r.inner());
            // A stand-in has no place: a pump's face is drawn to the pump, a well's water not at all.
            if (real.containsKey(r.b())) cells.add(real.get(r.b()));
            else if (!wellKey.containsValue(r.b())) cells.add(r.b());
            out.path.put(p, cells);
            for (long c : r.inner()) out.at.put(c, new int[]{node.get(r.a()), p});
            for (long end : new long[]{r.a(), r.b()}) {
                int[] at = out.at.get(end);
                if (at != null && at[1] < 0) at[1] = p;
            }
        }
        // Spilling ends: a cell's open side with nothing on it, the cell beyond it open.
        for (long c : new java.util.TreeSet<>(ends.keySet())) for (long face : ends.get(c)) {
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
