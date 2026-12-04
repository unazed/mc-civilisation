package dev.concord.sim.kinetics;

import java.util.HashMap;
import java.util.Map;

/**
 * One connected set of parts, reduced to its root's speed w: every part turns at k·w. Reflected
 * to the root, the parts' torques sum to A − B·w − C·sign(w) and their inertias to I, so a tick is
 * one scalar step whatever the size: I·dw/dt = A − B·w − C·sign(w), the drag implicit so stiff
 * networks stay stable. Friction can stop a network but never turn it back; a network at rest
 * stays there while |A| is no more than C. A jammed network (a loop whose ratios disagree) can't
 * turn at all, so its sources stall and push their full stall torque into the parts between them
 * and the jam, which holds like an anchor.
 *
 * <p>The torque a part carries comes from the spanning tree: everything on the far side of it,
 * reflected to its speed. At rest, friction holds against the drives in proportion to what each part
 * can hold, so what a part carries doesn't depend on which end the tree grew from. Loop links (that agree) are taken to carry nothing: slightly wrong for
 * real gears, which share load by flexing, but never more forgiving than the truth on the tree.
 */
public final class Network {
    private final Kinetics.Part[] parts;
    private final double[] k;
    private final int[] parent;
    private final Kinetics.Link jam;
    private final Map<Long, Integer> index = new HashMap<>();
    /** In a jam, the parts from the jam's end up to the root. */
    private final java.util.Set<Integer> towardJam = new java.util.HashSet<>();
    private double a, b, c, inertia;
    /** Subtree sums for every part, refreshed when a part changes (dirty). */
    private double[] sa, sb, sc, si;
    /** Torques put on parts from outside the network (a slipping clutch), N·m at each part's own speed. */
    private final double[] ext;
    private boolean dirty = true;
    private double w, alpha;

    private final java.util.List<Kinetics.Link> links;

    Network(Kinetics.Part[] parts, double[] k, int[] parent, Kinetics.Link jam, java.util.List<Kinetics.Link> links) {
        this.links = java.util.List.copyOf(links);
        this.parts = parts.clone();
        for (int i = 0; i < parts.length; i++) index.put(parts[i].id(), i);
        this.k = k;
        this.parent = parent;
        this.jam = jam;
        this.ext = new double[parts.length];
        if (jam != null) {
            // The jam holds still like an anchor: a part carries what drives the side away from it.
            for (int i = index.get(jam.a()); i >= 0; i = parent[i]) towardJam.add(i);
        }
        sums();
    }

    private void sums() {
        a = b = c = inertia = 0;
        for (int i = 0; i < parts.length; i++) {
            Kinetics.Part p = parts[i];
            a += k[i] * p.drive();
            b += k[i] * k[i] * p.drag();
            c += Math.abs(k[i]) * p.friction();
            inertia += k[i] * k[i] * p.inertia();
        }
    }

    public long root() {
        return parts[0].id();
    }

    public int size() {
        return parts.length;
    }

    public boolean contains(long id) {
        return index.containsKey(id);
    }

    public Iterable<Long> ids() {
        return index.keySet();
    }

    /** Every link joining its parts. */
    public java.util.List<Kinetics.Link> links() {
        return links;
    }

    /** The link that closes a loop against the others, or null. */
    public Kinetics.Link jam() {
        return jam;
    }

    public boolean jammed() {
        return jam != null;
    }

    /** A part's rating (N·m; infinite when it can't break). */
    public double rating(long id) {
        return parts[index.get(id)].rating();
    }

    /** The part's speed as a multiple of the root's. */
    public double factor(long id) {
        return k[index.get(id)];
    }

    /** The root's speed (rad/s). */
    public double speed() {
        return w;
    }

    /** A part's speed (rad/s). */
    public double speed(long id) {
        return k[index.get(id)] * w;
    }

    /** Sets the network turning so that this part has this speed (keeping a speed across a rebuild). */
    public void seed(long id, double partSpeed) {
        if (jammed()) return;
        w = partSpeed / k[index.get(id)];
    }

    /**
     * Sets it turning as networks joined in an instant would (a clutch engaging, a gear dropped in
     * between): each part's momentum, reflected to the root, kept. Parts not in the map were still.
     */
    public void join(Map<Long, Double> partSpeeds) {
        if (jammed()) return;
        double m = 0;
        for (Map.Entry<Long, Double> e : partSpeeds.entrySet()) {
            Integer i = index.get(e.getKey());
            if (i != null) m += parts[i].inertia() * k[i] * e.getValue();
        }
        w = inertia > 0 ? m / inertia : 0;
    }

    /** At rest, how much of its friction every part is using to hold the drives (0 to 1); 0 while turning. */
    public double restShare() {
        if (w != 0 || !(c > 0)) return 0;
        return Math.min(1, Math.abs(a) / c);
    }

    /** Where the network settles: the speed (root) at which the torques balance, 0 when friction holds it. */
    public double settled() {
        return settled(a);
    }

    /** Where it would settle with this much drive (root units). Without drag nothing limits it: infinite. */
    private double settled(double a) {
        if (jammed() || Math.abs(a) <= c) return 0;
        if (!(b > 0)) return Double.POSITIVE_INFINITY * Math.signum(a);
        return (a - c * Math.signum(a)) / b;
    }

    /** A part's drive, drag or friction has changed (water on a wheel, a machine starting). */
    public void update(Kinetics.Part p) {
        Integer i = index.get(p.id());
        if (i == null) return;
        Kinetics.Part old = parts[i];
        a += k[i] * (p.drive() - old.drive());
        b += k[i] * k[i] * (p.drag() - old.drag());
        c += Math.abs(k[i]) * (p.friction() - old.friction());
        inertia += k[i] * k[i] * (p.inertia() - old.inertia());
        parts[i] = p;
        dirty = true;
    }

    /** Sets the torque put on a part from outside (N·m at its own speed), replacing what was put on it before. */
    public void external(long id, double torque) {
        Integer i = index.get(id);
        if (i == null) return;
        a += k[i] * (torque - ext[i]);
        ext[i] = torque;
        dirty = true;
    }

    /**
     * The torque the side beyond `other` puts on `part` across the link between them (N·m at part's
     * own speed, positive along its positive turn), what's needed to keep that side turning with
     * this one at the network's speed and acceleration. NaN when the link isn't on the tree (a loop
     * closer carries nothing here) or the network is jammed.
     */
    public double across(long part, long other) {
        Integer ip = index.get(part), io = index.get(other);
        if (ip == null || io == null || jammed()) return Double.NaN;
        refresh();
        double x;
        if (parent[io] == ip) x = beyond(io);
        else if (parent[ip] == io) x = -beyond(ip);
        else return Double.NaN;
        return x / k[ip];
    }

    /**
     * At rest and held there by friction: the least torque the link between two parts must carry for
     * both sides to stay still (N·m at part's own speed, never negative): what either side's drives
     * come to over what its own friction holds. Friction at rest can share a load any way that holds,
     * so this is what a clutch must be good for; {@link #across} shares it in proportion, which is one
     * way of many and can ask more of the link than it need carry. NaN when turning, about to turn,
     * jammed, or the link isn't on the tree.
     */
    public double least(long part, long other) {
        Integer ip = index.get(part), io = index.get(other);
        if (ip == null || io == null || jammed() || w != 0 || Math.abs(a) > c) return Double.NaN;
        refresh();
        int i;
        if (parent[io] == ip) i = io;
        else if (parent[ip] == io) i = ip;
        else return Double.NaN;
        double beyond = Math.abs(sa[i]) - sc[i], rest = Math.abs(a - sa[i]) - (c - sc[i]);
        return Math.max(0, Math.max(beyond, rest)) / Math.abs(k[ip]);
    }

    /** A subtree's net push on its parent (root units): its torques less what turning it at the network's acceleration takes. */
    private double beyond(int i) {
        double f = w != 0 ? Math.signum(w) : c > 0 ? Math.max(-1, Math.min(1, a / c)) : 0;
        double al = w != 0 ? alpha : 0;
        return sa[i] - sb[i] * w - si[i] * al - sc[i] * f;
    }

    /** Moves the network on by dt seconds. */
    public void step(double dt) {
        double before = w;
        w = after(a, dt);
        // At rest nothing is accelerating: friction or the jam holds, and the torques balance.
        alpha = w != 0 && dt > 0 ? (w - before) / dt : 0;
    }

    /**
     * A part's speed a step from now if the outside put this torque on it (N·m at its own speed) in
     * place of what it puts there now. Nothing moves: for working out what a clutch should push with.
     */
    public double ahead(long id, double torque, double dt) {
        int i = index.get(id);
        return k[i] * after(a + k[i] * (torque - ext[i]), dt);
    }

    /** The root's speed dt seconds on with drives summing to this (root units). Always finite. */
    private double after(double a, double dt) {
        if (jammed()) return 0;
        double next;
        if (!(inertia > 0)) {
            next = settled(a);
        } else {
            double s = Math.signum(w);
            if (s == 0) {
                if (Math.abs(a) <= c) return 0;
                s = Math.signum(a);
            }
            next = (inertia * w + dt * (a - c * s)) / (inertia + dt * b);
            if (Math.signum(next) != s) {
                // Friction stops it; it never turns it the other way.
                if (Math.abs(a) <= c) return 0;
                // A drive that beats friction takes it through nought: the rest of the step from
                // there, friction now against the new turn.
                double rest = dt * next / (next - w);
                next = rest * (a + c * s) / (inertia + rest * b);
            }
        }
        // A massless network with no drag has nowhere to settle, and a number gone wrong must not spread.
        return Double.isFinite(next) ? next : 0;
    }

    /** The torque a part carries right now (N·m, at its own speed): what the parts beyond it on the tree need. */
    public double torque(long id) {
        refresh();
        int i = index.get(id);
        if (jammed()) {
            // Nothing turns, so only the drives push, against the jam: the side of this part's link away from it.
            if (i == 0) return 0;
            double x = towardJam.contains(i) ? a - sa[i] : sa[i];
            return Math.abs(x / k[i]);
        }
        if (i == 0) return 0; // the root passes nothing on: everything is beyond it (see carried)
        // Turning, friction pushes against the turn at its full size. At rest it holds: every part's
        // friction takes its share of the drives (in proportion to what it can hold), so the parts
        // between a stalled wheel and what holds it carry the wheel's torque, whichever end is the root.
        double f = w != 0 ? Math.signum(w) : c > 0 ? Math.max(-1, Math.min(1, a / c)) : 0;
        double al = w != 0 ? alpha : 0;
        double x = sa[i] - sb[i] * w - si[i] * al - sc[i] * f;
        return Math.abs(x / k[i]);
    }

    /** The part carrying the most torque for its rating, as torque over rating; null with nothing rated. */
    public Strain worst() {
        refresh();
        Strain out = null;
        for (int i = 1; i < parts.length; i++) {
            double t = torque(parts[i].id());
            double r = parts[i].rating();
            if (r > 0 && !Double.isInfinite(r) && (out == null || t / r > out.load())) out = new Strain(parts[i].id(), t, r);
            // The part on the parent side of the link carries it at its own speed too, rated or not
            // this one is (an unrated engine in front of a rated part once hid the part's strain).
            int p = parent[i];
            double tp = t * Math.abs(k[i] / k[p]);
            double rp = parts[p].rating();
            if (rp > 0 && !Double.isInfinite(rp) && (out == null || tp / rp > out.load())) out = new Strain(parts[p].id(), tp, rp);
        }
        return out;
    }

    /**
     * Every part's load (torque over rating) at once, for the stress view: the worst of the links it
     * carries, each at its own speed (its link to its parent, and each child's). 0 for an unrated part.
     */
    public Map<Long, Double> loads() {
        int n = parts.length;
        double[] carried = carried();
        Map<Long, Double> out = new HashMap<>();
        for (int i = 0; i < n; i++) {
            double r = parts[i].rating();
            out.put(parts[i].id(), r > 0 && !Double.isInfinite(r) ? carried[i] / r : 0);
        }
        return out;
    }

    /** The most torque each part carries (N·m at its own speed): the worst of its link to its parent and each child's. */
    private double[] carried() {
        refresh();
        int n = parts.length;
        double[] carried = new double[n];
        for (int i = 1; i < n; i++) {
            double t = torque(parts[i].id());
            carried[i] = Math.max(carried[i], t);
            int p = parent[i];
            carried[p] = Math.max(carried[p], t * Math.abs(k[i] / k[p]));
        }
        return carried;
    }

    /**
     * The most torque a part carries across any of its links (N·m at its own speed), rated or not.
     * Unlike {@link #torque}, the root has one: what its children take from it. It walks the
     * network, so it's for a reading, not a tick.
     */
    public double carried(long id) {
        return carried()[index.get(id)];
    }

    /** A part's torque against its rating; past 1 it breaks. */
    public record Strain(long part, double torque, double rating) {
        public double load() {
            return torque / rating;
        }

        public boolean breaks() {
            return torque > rating;
        }
    }

    private void refresh() {
        if (!dirty && sa != null) return;
        int n = parts.length;
        sa = new double[n];
        sb = new double[n];
        sc = new double[n];
        si = new double[n];
        // Parts come in breadth-first order, so children always follow their parents: sum backwards.
        for (int i = n - 1; i >= 0; i--) {
            Kinetics.Part p = parts[i];
            sa[i] += k[i] * (p.drive() + ext[i]);
            sb[i] += k[i] * k[i] * p.drag();
            sc[i] += Math.abs(k[i]) * p.friction();
            si[i] += k[i] * k[i] * p.inertia();
            if (parent[i] >= 0) {
                sa[parent[i]] += sa[i];
                sb[parent[i]] += sb[i];
                sc[parent[i]] += sc[i];
                si[parent[i]] += si[i];
            }
        }
        dirty = false;
    }
}
