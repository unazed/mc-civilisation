package dev.concord.sim.flows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * Flues as a gas network (slice 3 of heat, gas and liquids). Flue cells join face to face (any
 * sizes), a firebox joins the cell above it (its outlet), and a cell with a single neighbour vents
 * through the face opposite it if that face is open. Straight runs collapse into one pipe between
 * key cells (ends, branches, a change of bore, a cell over a firebox, and every cell whose
 * x + y + z is a multiple of 8, so a tall chimney still cools along its height). A firebox is a
 * junction fed through its grate from the air around it: what comes through the grate is the fire's
 * air. Pure: the game hands it cells, it hands back the network and where everything is in it.
 */
public final class FlueGraph {
    /** A grate: a short wide opening with a loss that grows as ash chokes it (the game scales it). */
    public static final double GRATE_BORE = 0.15, GRATE_LOSS = 650;
    /** The gaps round a firebox's door: under pressure it leaks smoke out, under suction a little air in. */
    public static final double MOUTH_BORE = 0.03, MOUTH_LOSS = 30;
    private static final int SPACING = 8;

    /**
     * A damper plate's loss coefficient at an opening (0 to 1): about 0.5 wide open, climbing steeply
     * as it closes (½ open about 200, ¼ about 1800, so a fire on it gets roughly 87% and 50% of its
     * air); infinite shut.
     */
    public static double damper(double open) {
        if (open >= 1) return 0;
        if (open <= 0) return Double.POSITIVE_INFINITY;
        double r = (1 - open) / open;
        return 0.5 + 200 * r * r;
    }

    /** A flue cell: its bore (m) and how far its damper is open (0 to 1). */
    public record Cell(double bore, double open) {
    }

    /** One pipe as built: its ends (cells; a firebox's cell for its outlet), length (m), bore, its dampers' loss, and the cells inside it. */
    private record Run(long a, long b, int length, double bore, double loss, List<Long> inner) {
    }

    /** The network and where everything is in it. */
    public static final class Built {
        public final FluidNetwork net;
        /** A firebox's node and grate pipe, by its cell. */
        public final Map<Long, Integer> firebox = new HashMap<>(), grate = new HashMap<>();
        /** A firebox's mouth leak pipe (flow out positive), by its cell. */
        public final Map<Long, Integer> mouth = new HashMap<>();
        /** Every flue cell: the node it reads as, and the pipe it's in (or one leaving it; −1 if none). */
        public final Map<Long, int[]> at = new HashMap<>();
        /** A vent: the cell it breathes into, and its pipe (flow out positive). */
        public final Map<Long, Integer> vents = new HashMap<>();
        /** Each node's cell, and the outside of its pipes' walls (m²: half of each pipe it ends). */
        public final Map<Integer, Long> cellOf = new HashMap<>();
        public final Map<Integer, Double> wall = new HashMap<>();
        /** Each pipe's cells in order from its first end to its second (a firebox's or a vent's cell at its end). */
        public final Map<Integer, List<Long>> path = new HashMap<>();

        Built(FluidNetwork net) {
            this.net = net;
        }
    }

    private FlueGraph() {
    }

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int x(long p) {
        return (int) (p >> 38);
    }

    public static int y(long p) {
        return (int) (p << 52 >> 52);
    }

    public static int z(long p) {
        return (int) (p << 26 >> 38);
    }

    private static final int[][] DIRS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    private static long step(long p, int dx, int dy, int dz) {
        return pack(x(p) + dx, y(p) + dy, z(p) + dz);
    }

    /** As below, with fireboxes that take a flue on every face. */
    public static Built build(Map<Long, Cell> cells, Set<Long> fireboxes, LongPredicate open, double ambient) {
        Map<Long, Long> fronts = new HashMap<>();
        for (long f : fireboxes) fronts.put(f, Long.MIN_VALUE);
        return build(cells, fronts, open, ambient);
    }

    /**
     * Builds the network. cells: the flue cells; fronts: each firebox's cell and the cell in front of
     * its mouth (a flue there doesn't join it; it takes one on any other face, as many as it has);
     * open: whether the cell a vent would breathe into is open; ambient: the outside air (K).
     */
    public static Built build(Map<Long, Cell> cells, Map<Long, Long> fronts, LongPredicate open, double ambient) {
        Set<Long> fireboxes = fronts.keySet();
        Map<Long, List<Long>> links = new HashMap<>();
        for (long c : cells.keySet()) {
            List<Long> ns = new ArrayList<>();
            for (int[] d : DIRS) {
                long q = step(c, d[0], d[1], d[2]);
                if (cells.containsKey(q) || (fireboxes.contains(q) && fronts.get(q) != c)) ns.add(q);
            }
            links.put(c, ns);
        }
        Set<Long> keys = new HashSet<>();
        for (long c : cells.keySet()) {
            List<Long> ns = links.get(c);
            boolean key = ns.size() != 2 || Math.floorMod(x(c) + y(c) + z(c), SPACING) == 0;
            for (long q : ns) {
                if (fireboxes.contains(q) || (cells.containsKey(q) && cells.get(q).bore() != cells.get(c).bore())) key = true;
            }
            if (key) keys.add(c);
        }
        List<Run> runs;
        while (true) {
            runs = runs(cells, fireboxes, links, keys, open);
            Set<Long> covered = new HashSet<>(keys);
            for (Run r : runs) covered.addAll(r.inner());
            Long stray = null;
            for (long c : cells.keySet()) if (!covered.contains(c)) {
                stray = c;
                break;
            }
            if (stray == null) break;
            keys.add(stray); // a ring with no key cell
        }
        // Vents: an end cell breathes through the face opposite its only neighbour (its own damper goes there).
        Map<Long, Long> vent = new HashMap<>();
        Map<Long, Double> ventLoss = new HashMap<>();
        for (long c : keys) {
            List<Long> ns = links.get(c);
            if (ns.size() != 1) continue;
            long o = ns.get(0);
            long face = step(c, x(c) - x(o), y(c) - y(o), z(c) - z(o));
            if (open.test(face)) {
                vent.put(c, face);
                ventLoss.put(c, damper(cells.get(c).open()));
            }
        }
        Map<Long, Double> volume = new HashMap<>(), wall = new HashMap<>();
        for (Run r : runs) {
            double area = Math.PI * r.bore() * r.bore() / 4, half = r.length() / 2.0;
            for (long end : new long[]{r.a(), r.b()}) {
                volume.merge(end, area * half, Double::sum);
                wall.merge(end, Math.PI * r.bore() * half, Double::sum);
            }
        }
        FluidNetwork net = new FluidNetwork(Fluid.AIR);
        net.ambient(ambient);
        Built out = new Built(net);
        Map<Long, Integer> node = new HashMap<>();
        for (long f : fireboxes) {
            int n = net.junction(0.125 + volume.getOrDefault(f, 0.0), y(f) + 0.5);
            node.put(f, n);
            out.firebox.put(f, n);
            out.cellOf.put(n, f);
            int air = net.open(y(f) + 0.5);
            int g = net.pipe(air, n, 0.3, GRATE_BORE);
            net.minorLoss(g, GRATE_LOSS);
            out.grate.put(f, g);
            int leak = net.pipe(n, net.open(y(f) + 0.5), 0.1, MOUTH_BORE);
            net.minorLoss(leak, MOUTH_LOSS);
            out.mouth.put(f, leak);
            if (fronts.get(f) != Long.MIN_VALUE) out.path.put(leak, List.of(f, fronts.get(f)));
        }
        for (long k : keys) {
            int n = net.junction(Math.max(1e-3, volume.getOrDefault(k, 0.0)), y(k) + 0.5);
            node.put(k, n);
            out.cellOf.put(n, k);
            out.wall.put(n, wall.getOrDefault(k, 0.0));
            out.at.put(k, new int[]{n, -1});
        }
        for (Run r : runs) {
            int p = net.pipe(node.get(r.a()), node.get(r.b()), r.length(), r.bore());
            net.roughness(p, 2.6e-4); // cast iron
            shut(net, p, r.loss(), 0);
            for (long c : r.inner()) out.at.put(c, new int[]{node.get(r.a()), p});
            List<Long> cellsOf = new ArrayList<>();
            cellsOf.add(r.a());
            cellsOf.addAll(r.inner());
            cellsOf.add(r.b());
            out.path.put(p, cellsOf);
            for (long end : new long[]{r.a(), r.b()}) {
                int[] a = out.at.get(end);
                if (a != null && a[1] < 0) a[1] = p;
            }
        }
        for (var e : vent.entrySet()) {
            long c = e.getKey();
            double bore = cells.get(c).bore();
            int v = net.open(y(c) + 0.5 + 0.5 * (y(e.getValue()) - y(c)));
            int p = net.pipe(node.get(c), v, 0.5, bore);
            shut(net, p, ventLoss.getOrDefault(c, 0.0), 1); // 1: what leaves a pipe's end
            out.vents.put(e.getValue(), p);
            out.path.put(p, List.of(c, e.getValue()));
            out.wall.merge(node.get(c), Math.PI * bore * 0.25, Double::sum);
            int[] a = out.at.get(c);
            if (a[1] < 0) a[1] = p;
        }
        return out;
    }

    /** A pipe's minor losses: its own plus its dampers'; shut by a damper, closed. */
    private static void shut(FluidNetwork net, int p, double dampers, double own) {
        if (Double.isInfinite(dampers)) net.valve(p, 0);
        else net.minorLoss(p, own + dampers);
    }

    /** Whether a key cell would vent (its damper then belongs to the vent). */
    private static boolean vents(long c, Map<Long, List<Long>> links, LongPredicate open) {
        List<Long> ns = links.get(c);
        if (ns.size() != 1) return false;
        long o = ns.get(0);
        return open.test(step(c, x(c) - x(o), y(c) - y(o), z(c) - z(o)));
    }

    private static List<Run> runs(Map<Long, Cell> cells, Set<Long> fireboxes, Map<Long, List<Long>> links, Set<Long> keys, LongPredicate vent) {
        List<Run> runs = new ArrayList<>();
        Set<String> done = new HashSet<>();
        // Each damper counts once: a key cell's in the first pipe leaving it, unless it vents.
        Set<Long> counted = new HashSet<>();
        for (long k : keys) if (vents(k, links, vent)) counted.add(k);
        for (long k : keys) {
            for (long first : links.get(k)) {
                if (fireboxes.contains(first)) {
                    runs.add(new Run(first, k, 1, cells.get(k).bore(), counted.add(k) ? damper(cells.get(k).open()) : 0, List.of()));
                    continue;
                }
                if (done.contains(k + ">" + first)) continue;
                List<Long> inner = new ArrayList<>();
                long prev = k, cur = first;
                double loss = counted.add(k) ? damper(cells.get(k).open()) : 0;
                int length = 1;
                while (!keys.contains(cur)) {
                    inner.add(cur);
                    loss += damper(cells.get(cur).open());
                    long next = cur;
                    for (long q : links.get(cur)) if (q != prev) next = q;
                    prev = cur;
                    cur = next;
                    length++;
                }
                done.add(k + ">" + first);
                done.add(cur + ">" + prev);
                if (counted.add(cur)) loss += damper(cells.get(cur).open());
                runs.add(new Run(k, cur, length, cells.get(k).bore(), loss, inner));
            }
        }
        return runs;
    }
}
