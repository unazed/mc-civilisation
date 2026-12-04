package dev.concord.sim.kinetics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rotational power, physically: parts (shafts, gears, wheels, machines) joined by links, each link
 * fixing one part's speed as a ratio of the other's (1 along a shaft, minus the tooth ratio across a
 * mesh). A connected set of parts is one {@link Network} with a single degree of freedom: every
 * part turns at k times the root's speed, k found along a spanning tree. A link that closes a loop
 * must agree with the tree (within a hair) or the network is jammed. Units are SI: N·m, rad/s,
 * kg·m², seconds.
 */
public final class Kinetics {
    /** How far a loop's ratios may disagree before it jams (relative). */
    public static final double LOOP_TOLERANCE = 1e-6;

    private Kinetics() {
    }

    /**
     * One part. A part's torque at its own speed w is drive − drag·w − friction·sign(w): a source
     * has drive (its stall torque) and drag (stall torque over free speed); a machine has friction
     * (a load against whichever way it turns) and maybe drag; a plain shaft a little friction.
     * rating: the torque it carries before it breaks (infinite for none).
     */
    public record Part(long id, double inertia, double rating, double drive, double drag, double friction) {
        public static Part shaft(long id, double inertia, double rating, double friction) {
            return new Part(id, inertia, rating, 0, 0, friction);
        }

        public Part with(double drive, double drag, double friction) {
            return new Part(id, inertia, rating, drive, drag, friction);
        }
    }

    /** speed(b) = ratio × speed(a). */
    public record Link(long a, long b, double ratio) {
    }

    /**
     * The friction torque a slipping clutch puts on part pa of one network (N·m at pa's own speed);
     * part pb of the other gets −τ/ratio, where locked would mean speed(pb) = ratio × speed(pa). It's
     * what brings the two sides to one speed by the end of this step and no more, up to the clutch's
     * capacity: the full capacity for a whole step would throw a light side past the other, which
     * reads as the speeds having met. Short of capacity (in size), the clutch could hold if locked.
     *
     * <p>Each side's own drives, drag and friction are in it ({@link Network#ahead}), so a side that
     * friction holds still isn't taken for one that will follow. With several clutches on one
     * network each reckons with what the others pushed last step.
     */
    public static double slip(Network na, long pa, Network nb, long pb, double ratio, double capacity, double dt) {
        if (!(capacity > 0)) return 0;
        // The difference in speed after the step, at pa's speed: it only grows with the torque on pa.
        java.util.function.DoubleUnaryOperator apart = t -> na.ahead(pa, t, dt) - nb.ahead(pb, -t / ratio, dt) / ratio;
        double none = apart.applyAsDouble(0);
        if (none == 0) return 0;
        double lo, hi; // apart(lo) is under nought or at it, apart(hi) over or at it
        if (none > 0) {
            if (apart.applyAsDouble(-capacity) > 0) return -capacity;
            lo = -capacity;
            hi = 0;
        } else {
            if (apart.applyAsDouble(capacity) < 0) return capacity;
            lo = 0;
            hi = capacity;
        }
        // Halving finds the least torque that does it (a side held by friction gives a flat stretch).
        for (int i = 0; i < 60 && hi - lo > 1e-9 * capacity; i++) {
            double mid = (lo + hi) / 2;
            double d = apart.applyAsDouble(mid);
            if (none > 0 ? d > 0 : d >= 0) hi = mid;
            else lo = mid;
        }
        return none > 0 ? lo : hi;
    }

    /** Splits parts into networks: one for each connected set, each with its parts' factors and any jam found. */
    public static List<Network> build(Collection<Part> parts, Collection<Link> links) {
        List<Part> sorted = new ArrayList<>(parts);
        sorted.sort(Comparator.comparingLong(Part::id));
        Map<Long, Integer> index = new HashMap<>();
        for (int i = 0; i < sorted.size(); i++) index.put(sorted.get(i).id(), i);
        List<List<int[]>> adj = new ArrayList<>(); // {neighbour, link index, direction (1: as given, -1: reversed)}
        for (int i = 0; i < sorted.size(); i++) adj.add(new ArrayList<>());
        List<Link> ls = new ArrayList<>();
        for (Link l : links) {
            Integer a = index.get(l.a()), b = index.get(l.b());
            if (a == null || b == null || a.equals(b) || !(l.ratio() != 0) || !Double.isFinite(l.ratio())) continue;
            adj.get(a).add(new int[]{b, ls.size(), 1});
            adj.get(b).add(new int[]{a, ls.size(), -1});
            ls.add(l);
        }
        int[] seen = new int[sorted.size()];
        java.util.Arrays.fill(seen, -1);
        List<Network> out = new ArrayList<>();
        for (int start = 0; start < sorted.size(); start++) {
            if (seen[start] >= 0) continue;
            // Breadth first from the lowest id: tree order, factors and each part's parent.
            List<Integer> order = new ArrayList<>();
            Map<Integer, Integer> local = new HashMap<>();
            List<Double> k = new ArrayList<>();
            List<Integer> parent = new ArrayList<>();
            List<Integer> treeLink = new ArrayList<>();
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            queue.add(start);
            seen[start] = out.size();
            local.put(start, 0);
            order.add(start);
            k.add(1.0);
            parent.add(-1);
            treeLink.add(-1);
            while (!queue.isEmpty()) {
                int p = queue.poll();
                int lp = local.get(p);
                for (int[] e : adj.get(p)) {
                    if (seen[e[0]] >= 0) continue;
                    seen[e[0]] = out.size();
                    Link l = ls.get(e[1]);
                    double r = e[2] == 1 ? l.ratio() : 1 / l.ratio();
                    local.put(e[0], order.size());
                    order.add(e[0]);
                    k.add(k.get(lp) * r);
                    parent.add(lp);
                    treeLink.add(e[1]);
                    queue.add(e[0]);
                }
            }
            // Every link not in the tree closes a loop: it must agree with the factors.
            java.util.Set<Integer> tree = new java.util.HashSet<>(treeLink);
            Link jam = null;
            for (int p : order) {
                for (int[] e : adj.get(p)) {
                    if (e[2] != 1 || tree.contains(e[1])) continue;
                    Link l = ls.get(e[1]);
                    double ka = k.get(local.get(p)), kb = k.get(local.get(e[0]));
                    if (Math.abs(kb - l.ratio() * ka) > LOOP_TOLERANCE * Math.max(Math.abs(kb), Math.abs(l.ratio() * ka))) {
                        if (jam == null) jam = l;
                    }
                }
            }
            List<Link> own = new ArrayList<>();
            for (int p : order) for (int[] e : adj.get(p)) if (e[2] == 1) own.add(ls.get(e[1]));
            Part[] ps = new Part[order.size()];
            double[] ks = new double[order.size()];
            int[] par = new int[order.size()];
            for (int i = 0; i < order.size(); i++) {
                ps[i] = sorted.get(order.get(i));
                ks[i] = k.get(i);
                par[i] = parent.get(i);
            }
            out.add(new Network(ps, ks, par, jam, own));
        }
        return out;
    }
}
