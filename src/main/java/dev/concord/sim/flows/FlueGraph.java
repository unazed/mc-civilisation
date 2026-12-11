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
 * sizes) where both are open to each other (a flue's sides are set with the wrench), a firebox joins
 * a flue open to it on any face but its mouth, and a flue's open side with nothing on it vents if
 * the cell beyond is open. Straight runs collapse into one pipe between
 * key cells (ends, branches, a change of bore, a cell over a firebox, and every cell whose
 * x + y + z is a multiple of 8, so a tall chimney still cools along its height). A firebox is a
 * junction fed through its grate from the air around it: what comes through the grate is the fire's
 * air. The gas is flue gas (Fluid.FLUE); the air outside it, which its draught is weighed against, is
 * the network's own (FluidNetwork.atmosphere). Pure: the game hands it cells, it hands back the
 * network and where everything is in it.
 */
public final class FlueGraph {
    /**
     * A grate: a firebox's square metre, about half of it air space (0.8 m across), and the fuel bed on
     * it, whose loss grows as ash chokes it (the game scales it). Set so a good chimney's 100 Pa draws
     * about 0.3 kg/s, some 70 kg of coal an hour: a natural-draught grate's 10 to 20 lb a square foot
     * an hour (Kent's Mechanical Engineers' Handbook). Then the flue's bore is what holds a fire back:
     * 5 m of 0.2 m flue draws about a third of that.
     */
    public static final double GRATE_BORE = 0.8, GRATE_LOSS = 650;
    /** The gaps round a firebox's door (a square metre's): under pressure it leaks smoke out, under suction a little air in. */
    public static final double MOUTH_BORE = 0.1, MOUTH_LOSS = 30;

    /**
     * A damper plate's loss coefficient at an opening (0 to 1): about 0.6 barely closed, climbing
     * steeply as it closes (½ open about 0.85, ¼ about 8, so a fire under 5 m of medium flue gets
     * roughly 87% and 50% of its air: it's set against the grate's and the flue's losses together, and
     * goes with them); infinite shut.
     */
    public static double damper(double open) {
        if (open >= 1) return 0;
        if (open <= 0) return Double.POSITIVE_INFINITY;
        double r = (1 - open) / open;
        return 0.57 + 0.27 * r * r * r;
    }

    /** Every side open; and sides worked out from what's around the cell. */
    public static final int ALL = Cells.ALL, AUTO = Cells.AUTO;

    /**
     * A flue cell: its bore (m), how far its damper is open (0 to 1), and the sides it's open on (bits:
     * down, up, north, south, west, east). AUTO (a port): open to whatever joins it, and with one thing
     * only on it, on the far side from that.
     */
    public record Cell(double bore, double open, int sides) {
        public Cell(double bore, double open) {
            this(bore, open, AUTO);
        }
    }

    /** The network and where everything is in it. */
    public static final class Built {
        public final FluidNetwork net;
        /** A firebox's node and grate pipe, by its cell. */
        public final Map<Long, Integer> firebox = new HashMap<>(), grate = new HashMap<>();
        /** A firebox's mouth leak pipe (flow out positive), by its cell. */
        public final Map<Long, Integer> mouth = new HashMap<>();
        /** A feed's (a creative gas source or sink) volume node and its link (flow positive as it should go), by its cell. */
        public final Map<Long, int[]> feed = new HashMap<>();
        /** Every flue cell: the node it reads as, and the pipe it's in (or one leaving it; −1 if none). */
        public final Map<Long, int[]> at = new HashMap<>();
        /** A vent: the cell it breathes into, and its pipe (flow out positive). */
        public final Map<Long, Integer> vents = new HashMap<>();
        /** Each node's cell, and the outside of its pipes' walls (m²: half of each pipe it ends). */
        public final Map<Integer, Long> cellOf = new HashMap<>();
        public final Map<Integer, Double> wall = new HashMap<>();
        /** Each pipe's cells in order from its first end to its second (a firebox's or a vent's cell at its end). */
        public final Map<Integer, List<Long>> path = new HashMap<>();
        /** Each fire's burnt fuel joining its gas (kg/s), and the heat it has given the gas at its node since last asked (J), by its cell. */
        private final Map<Long, Double> fuel = new HashMap<>(), given = new HashMap<>();

        Built(FluidNetwork net) {
            this.net = net;
        }

        /**
         * A fire for the steps to come: the gas at its node is held at its temperature (K), and its
         * burnt fuel joins it there as smoke (kg/s).
         */
        public void fire(long firebox, double kelvin, double fuelKgPerSecond) {
            int n = this.firebox.get(firebox);
            // What the node holds comes to the fire's temperature with it.
            given.merge(firebox, net.mass(n) * net.fluid().specificHeat() * (kelvin - net.temperature(n)), Double::sum);
            net.holdTemperature(n, kelvin);
            net.source(n, fuelKgPerSecond, kelvin, 1);
            fuel.put(firebox, fuelKgPerSecond);
        }

        /**
         * Steps the network, counting what each fire's held temperature costs it: everything that
         * comes into its node colder than the fire leaves it at the fire's temperature, so the fire
         * gives it the difference. That's the grate's air, the air its door's gaps let in, gas a
         * downdraught pushes back from the flue, and the burnt fuel itself (it went on the grate at
         * the outside's temperature). Counting the grate's air alone let the rest warm up for nothing.
         */
        /**
         * Steps dt, split as finely as the gas needs: a step moving more out of a cell than it holds
         * doesn't carry heat exactly (FluidNetwork.turnover), and a square metre of grate under a good
         * chimney turns a small flue cell over a few times a second. Sized from the part before (the
         * first after a rebuild, which knows none, is an eighth); at most 128 parts.
         */
        public void step(double dt) {
            double left = dt;
            while (left > 1e-12) {
                double t = net.turnover();
                double h = Math.min(left, Math.max(dt / 128, t > 0 ? 0.8 / t : dt / 8));
                if (left - h < dt * 1e-9) h = left;
                part(h);
                left -= h;
            }
        }

        /**
         * Heat carried out through a pipe since this was last asked (J above the outside air, from
         * whichever end the gas left; nothing for outside air coming in): what a vent, a grate drawing
         * down or a door's gaps let out. Counted part by part, so it holds however a step was split.
         */
        public double carried(int pipe) {
            if (carried == null || pipe >= carried.length) return 0;
            double j = carried[pipe];
            carried[pipe] = 0;
            return j;
        }

        /**
         * The gas that went through a pipe since this was last asked, one way (forward: a to b), and
         * the smoke in it: {kg, kg of smoke}. With carried, what a vent or a mouth let out over the
         * whole of a second, not at its last instant.
         */
        public double[] passed(int pipe, boolean forward) {
            if (passed == null || pipe >= carried.length) return new double[2];
            int i = pipe * 4 + (forward ? 0 : 2);
            double[] out = {passed[i], passed[i + 1]};
            passed[i] = passed[i + 1] = 0;
            return out;
        }

        /** By pipe: joules carried out; and four each of kg forward, its smoke, kg back, its smoke. */
        private double[] carried, passed;

        private void part(double dt) {
            double[] before = new double[net.nodes()];
            for (int i = 0; i < before.length; i++) before[i] = net.temperature(i);
            net.step(dt);
            if (carried == null || carried.length != net.pipes()) {
                carried = new double[net.pipes()];
                passed = new double[net.pipes() * 4];
            }
            for (int p = 0; p < net.pipes(); p++) {
                double f = net.flow(p);
                if (f == 0) continue;
                double kg = Math.abs(f) * dt;
                carried[p] += kg * net.fluid().specificHeat() * (net.leftAt(p) - net.ambient());
                int i = p * 4 + (f > 0 ? 0 : 2);
                passed[i] += kg;
                passed[i + 1] += kg * net.smoke(f > 0 ? net.from(p) : net.to(p));
            }
            for (var e : fuel.entrySet()) {
                int n = firebox.get(e.getKey());
                double outside = net.temperature(net.from(grate.get(e.getKey())));
                double kgK = Math.max(0, e.getValue()) * dt * (before[n] - outside);
                for (int p = 0; p < net.pipes(); p++) {
                    double f = net.flow(p);
                    if (f > 0 && net.to(p) == n || f < 0 && net.from(p) == n) kgK += Math.abs(f) * dt * (before[n] - net.leftAt(p));
                }
                given.merge(e.getKey(), kgK * net.fluid().specificHeat(), Double::sum);
            }
        }

        /** The heat a fire has given the gas at its node since this was last asked (J). */
        public double given(long firebox) {
            Double j = given.remove(firebox);
            return j == null ? 0 : j;
        }

        /**
         * Pipe walls for the second to come: each node's gas loses heat through its share of wall
         * (u: W/m²K) to what's around it (around: K, by node), set on the network; what each loses (W).
         * Gas flowing through a stretch of wall cools exponentially towards what's outside it (worked
         * out exactly, so it's stable however short the stretch); still gas only by what it holds.
         */
        public Map<Integer, Double> walls(double u, java.util.function.IntToDoubleFunction around) {
            return walls(node -> u, around);
        }

        /** As above, each node's wall with its own u (W/m²K): a flue against a boiler gives its heat through plate to water. */
        public Map<Integer, Double> walls(java.util.function.IntToDoubleFunction uOf, java.util.function.IntToDoubleFunction around) {
            double cp = net.fluid().specificHeat();
            Map<Integer, Double> through = new HashMap<>();
            for (int i = 0; i < net.pipes(); i++) {
                double f = Math.abs(net.flow(i)) / 2;
                through.merge(net.from(i), f, Double::sum);
                through.merge(net.to(i), f, Double::sum);
            }
            Map<Integer, Double> lost = new HashMap<>();
            wall.forEach((node, area) -> {
                double excess = net.temperature(node) - around.applyAsDouble(node), flow = through.getOrDefault(node, 0.0) * cp;
                double ua = uOf.applyAsDouble(node) * area, held = net.mass(node) * cp;
                // Gas going through, and what the stretch holds: either way never more than it has above its surroundings.
                double w = excess * Math.max(flow > 0 ? flow * (1 - Math.exp(-ua / flow)) : 0, held > 0 ? held * (1 - Math.exp(-ua / held)) : 0);
                net.heat(node, -w);
                lost.put(node, w);
            });
            return lost;
        }
    }

    private FlueGraph() {
    }

    /** As {@link Cells#pack}: kept for the callers that name cells through it. */
    public static long pack(int x, int y, int z) {
        return Cells.pack(x, y, z);
    }

    public static int x(long p) {
        return Cells.x(p);
    }

    public static int y(long p) {
        return Cells.y(p);
    }

    public static int z(long p) {
        return Cells.z(p);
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
        return build(cells, fronts, Map.of(), open, ambient);
    }


    /** As above, with feeds (creative gas sources and sinks, by cell): a flue open toward one joins it, on any face. */
    public static Built build(Map<Long, Cell> cells, Map<Long, Long> fronts, Map<Long, Feed> feeds, LongPredicate open, double ambient) {
        return build(cells, fronts, feeds, open, ambient, Set.of());
    }

    /**
     * As above, keeping some flue cells as nodes of their own whatever runs through them (kept: a flue
     * against a boiler's shell, whose wall gives its heat to the boiler's water rather than the room).
     */
    public static Built build(Map<Long, Cell> cells, Map<Long, Long> fronts, Map<Long, Feed> feeds, LongPredicate open, double ambient,
                              Set<Long> kept) {
        Set<Long> fireboxes = fronts.keySet();
        Map<Long, List<Long>> links = new HashMap<>();
        // Vents: a cell's open sides with nothing on them, where the cell beyond is open (its own damper goes there).
        Map<Long, List<Long>> vent = new java.util.TreeMap<>();
        for (long c : cells.keySet()) {
            List<Long> ns = new ArrayList<>();
            int sides = cells.get(c).sides(), joined = 0;
            for (int i = 0; i < 6; i++) {
                if (!Cells.open(sides, i)) continue;
                long q = Cells.side(c, i);
                boolean joins = fireboxes.contains(q) ? fronts.get(q) != c
                        : feeds.containsKey(q) || cells.containsKey(q) && Cells.meet(sides, cells.get(q).sides(), i);
                if (!joins) continue;
                ns.add(q);
                joined |= 1 << i;
            }
            links.put(c, ns);
            if (sides == AUTO) sides = Cells.resolve(joined, ns.size());
            for (int i = 0; i < 6; i++) {
                if ((sides >> i & 1) == 0 || (joined >> i & 1) != 0) continue;
                long q = Cells.side(c, i);
                if (cells.containsKey(q) || fireboxes.contains(q) || feeds.containsKey(q) || !open.test(q)) continue;
                vent.computeIfAbsent(c, k -> new ArrayList<>()).add(q);
            }
        }
        Map<Long, Double> bores = new HashMap<>();
        cells.forEach((c, cell) -> bores.put(c, cell.bore()));
        // A venting cell's damper belongs to its vents.
        Set<Long> forced = new java.util.HashSet<>(vent.keySet());
        for (long k : kept) if (cells.containsKey(k)) forced.add(k);
        Runs.Collapsed collapsed = Runs.collapse(bores, links, forced, vent.keySet(), c -> damper(cells.get(c).open()));
        Set<Long> keys = collapsed.keys();
        List<Runs.Run> runs = new ArrayList<>();
        // A run into a firebox is built from the firebox: its outlet.
        for (Runs.Run r : collapsed.runs()) runs.add(fireboxes.contains(r.b()) || feeds.containsKey(r.b()) ? new Runs.Run(r.b(), r.a(), r.length(), r.bore(), r.loss(), r.inner()) : r);
        Map<Long, Double> volume = Runs.volumes(runs), wall = new HashMap<>();
        for (Runs.Run r : runs) {
            double half = r.length() / 2.0;
            for (long end : new long[]{r.a(), r.b()}) wall.merge(end, Math.PI * r.bore() * half, Double::sum);
        }
        FluidNetwork net = new FluidNetwork(Fluid.FLUE);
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
        for (var e : feeds.entrySet()) {
            int[] f = e.getValue().build(net, y(e.getKey()) + 0.5, 0.2);
            node.put(e.getKey(), f[0]);
            out.feed.put(e.getKey(), f);
            out.cellOf.put(f[0], e.getKey());
            out.cellOf.put(net.from(f[1]) == f[0] ? net.to(f[1]) : net.from(f[1]), e.getKey());
        }
        for (long k : keys) {
            int n = net.junction(Math.max(1e-3, volume.getOrDefault(k, 0.0)), y(k) + 0.5);
            node.put(k, n);
            out.cellOf.put(n, k);
            out.wall.put(n, wall.getOrDefault(k, 0.0));
            out.at.put(k, new int[]{n, -1});
        }
        for (Runs.Run r : runs) {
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
        for (var e : vent.entrySet()) for (long face : e.getValue()) {
            long c = e.getKey();
            double bore = cells.get(c).bore();
            int v = net.open(y(c) + 0.5 + 0.5 * (y(face) - y(c)));
            int p = net.pipe(node.get(c), v, 0.5, bore);
            shut(net, p, damper(cells.get(c).open()), 1); // 1: what leaves a pipe's end
            out.vents.put(face, p);
            out.path.put(p, List.of(c, face));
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
}
