package dev.concord.sim.flows;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * What one liquid network takes in, flooding out from an anchor (a tank, an intake, a pump, a well
 * head) through whatever joins what:
 * <ul>
 * <li>a pipe joins pipes, tanks, intakes and channels on any face of its own that's open (its sides
 * are set with the wrench; a port's are all open), a well head above or below it, and a pump whose
 * inlet or outlet faces it; two pipes join only where both are open to each other;</li>
 * <li>a tank joins pipes and tanks on any face (Vessels makes them columns, or one box); an intake joins
 * pipes only;</li>
 * <li>a channel joins pipes on any face and the channels beside it it's open to, and they to it (one run);</li>
 * <li>a pump joins on its inlet and outlet only: a pipe, a tank, an intake or a channel set against
 * it, or a well head over or under it;</li>
 * <li>a well head joins above and below only: a pipe, or a pump facing it;</li>
 * <li>a creative source or sink also joins a tank, an intake or a boiler's valve against any of its
 * faces (a boiler's valves don't join each other: a feed valve beside a steam valve is two networks).</li>
 * </ul>
 * One fluid a network: the first a tank met holds (none: the game says water). A tank holding
 * another isn't taken, nor walked through: it's left unseen, to anchor a network of its own, and
 * the pipes beyond it are reached only if something else joins them. Pure: the game says what
 * stands at each cell.
 */
public final class PipeFlood {
    private PipeFlood() {
    }

    public enum Kind { PIPE, TANK, INTAKE, CHANNEL, PUMP, WELL }

    /**
     * What stands at a cell: its kind; a tank's fluid ("" for an empty one); a pump's steps to the
     * cells on its inlet and outlet faces.
     */
    public record At(Kind kind, String fluid, int[] in, int[] out, int sides, boolean direct) {
        public At(Kind kind, String fluid, int[] in, int[] out, int sides) {
            this(kind, fluid, in, out, sides, false);
        }

        /** A feed of a fluid, or one taking any (""): joined as an intake is (a boiler's valves). */
        public static At feed(String fluid) {
            return feed(fluid, Cells.ALL);
        }

        /** As above, joined on these sides only (a steam trap: never on the side it drains). */
        public static At feed(String fluid, int sides) {
            return new At(Kind.INTAKE, fluid == null ? "" : fluid, null, null, sides);
        }

        /** A creative source of a fluid, or a sink (""): a feed that also joins a tank, an intake or a feed against it. */
        public static At source(String fluid) {
            return new At(Kind.INTAKE, fluid == null ? "" : fluid, null, null, Cells.ALL, true);
        }

        public static final At PIPE = new At(Kind.PIPE, "", null, null, Cells.ALL), INTAKE = new At(Kind.INTAKE, "", null, null, Cells.ALL),
                CHANNEL = new At(Kind.CHANNEL, "", null, null, Cells.ALL), WELL = new At(Kind.WELL, "", null, null, Cells.ALL);

        public static At tank(String fluid) {
            return new At(Kind.TANK, fluid == null ? "" : fluid, null, null, Cells.ALL);
        }

        public static At pump(int[] in, int[] out) {
            return new At(Kind.PUMP, "", in, out, Cells.ALL);
        }

        /** A pipe open on these sides only (bits: down, up, north, south, west, east). */
        public static At pipe(int sides) {
            return new At(Kind.PIPE, "", null, null, sides);
        }

        /** A channel open to the channels on these sides only (pipes it takes anywhere). */
        public static At channel(int sides) {
            return new At(Kind.CHANNEL, "", null, null, sides);
        }

        boolean open(int side) {
            return (sides >> side & 1) != 0;
        }
    }

    /** What stands at each cell; null where there's nothing a liquid goes through (or the cell isn't loaded). */
    public interface World {
        At at(long cell);
    }

    /** What a flood took, each in the order it was met; its fluid (null: no tank in it holds any); and what it met of another fluid and left out, each with its fluid. */
    public record Found(Set<Long> pipes, Set<Long> tanks, Set<Long> intakes, Set<Long> channels, Set<Long> pumps, Set<Long> wells, String fluid,
                        Map<Long, String> refused) {
        public int size() {
            return pipes.size() + tanks.size() + intakes.size() + channels.size() + pumps.size() + wells.size();
        }
    }

    private static final int[][] DIRS = Cells.DIRS;

    private static long step(long c, int[] d) {
        return Cells.step(c, d);
    }

    /** Whether the pump standing at q has its inlet or its outlet on the face toward p. */
    private static boolean faces(At pump, long q, long p) {
        return pump != null && pump.kind == Kind.PUMP && (step(q, pump.in) == p || step(q, pump.out) == p);
    }

    /**
     * Floods from an anchor. seen holds every cell an earlier flood took and gets this one's added
     * (so networks never share a cell); it stops taking pipes, well heads and tanks at max of them.
     */
    public static Found from(long anchor, World world, Set<Long> seen, int max) {
        Set<Long> pipes = new LinkedHashSet<>(), tanks = new LinkedHashSet<>(), intakes = new LinkedHashSet<>(),
                channels = new LinkedHashSet<>(), pumps = new LinkedHashSet<>(), wells = new LinkedHashSet<>();
        Map<Long, At> known = new HashMap<>();
        World w = c -> known.containsKey(c) ? known.get(c) : remember(known, c, world.at(c));
        String fluid = null;
        // What it met holding another fluid, and that fluid: left out (two fluids don't mix), and said so on the gauge.
        Map<Long, String> refused = new HashMap<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        queue.add(anchor);
        seen.add(anchor);
        while (!queue.isEmpty() && pipes.size() + wells.size() + tanks.size() < max) {
            long p = queue.poll();
            At at = w.at(p);
            if (at == null) continue;
            switch (at.kind) {
                case TANK -> {
                    if (!at.fluid.isEmpty()) {
                        if (fluid == null) fluid = at.fluid;
                        else if (!at.fluid.equals(fluid)) {
                            seen.remove(p); // another fluid's: a network of its own
                            refused.put(p, at.fluid);
                            continue;
                        }
                    }
                    tanks.add(p);
                }
                case INTAKE -> {
                    // A creative source says its fluid, as a tank does (an intake and a sink say none).
                    if (!at.fluid.isEmpty()) {
                        if (fluid == null) fluid = at.fluid;
                        else if (!at.fluid.equals(fluid)) {
                            seen.remove(p);
                            refused.put(p, at.fluid);
                            continue;
                        }
                    }
                    intakes.add(p);
                }
                case PIPE -> pipes.add(p);
                case CHANNEL -> channels.add(p);
                case PUMP -> pumps.add(p);
                case WELL -> wells.add(p);
            }
            for (int i = 0; i < 6; i++) {
                long q = step(p, DIRS[i]);
                if (seen.contains(q)) continue;
                if (link(at, p, w.at(q), q, i) && seen.add(q)) queue.add(q);
            }
        }
        return new Found(pipes, tanks, intakes, channels, pumps, wells, fluid, refused);
    }

    /**
     * Every cell joined to any of some seeds, whatever it holds: what the floods from anchors among
     * them could reach, across a tank of another fluid too, so the networks there can be found again
     * on their own (the floods never leave it, and no flood from outside comes in). Seeds with
     * nothing on them are passed over. Null if it's more than max cells.
     */
    public static Set<Long> reach(Iterable<Long> seeds, World world, int max) {
        Map<Long, At> known = new HashMap<>();
        World w = c -> known.containsKey(c) ? known.get(c) : remember(known, c, world.at(c));
        Set<Long> out = new LinkedHashSet<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        for (long s : seeds) if (!out.contains(s) && w.at(s) != null) {
            out.add(s);
            queue.add(s);
        }
        while (!queue.isEmpty()) {
            if (out.size() > max) return null;
            long p = queue.poll();
            At at = w.at(p);
            for (int i = 0; i < 6; i++) {
                long q = Cells.side(p, i);
                if (out.contains(q)) continue;
                At o = w.at(q);
                // Either way round, to be sure of a superset.
                if (link(at, p, o, q, i) || link(o, q, at, p, i ^ 1)) {
                    out.add(q);
                    queue.add(q);
                }
            }
        }
        return out;
    }

    /** Whether what stands at p takes in what stands at q, on p's side i. */
    private static boolean link(At at, long p, At o, long q, int i) {
        if (at == null || o == null) return false;
        // A pipe's shut side joins nothing; a channel's, no channel.
        if (at.kind == Kind.PIPE && !at.open(i) || o.kind == Kind.PIPE && !o.open(i ^ 1)) return false;
        if (at.kind == Kind.INTAKE && !at.open(i) || o.kind == Kind.INTAKE && !o.open(i ^ 1)) return false;
        if (at.kind == Kind.CHANNEL && o.kind == Kind.CHANNEL && !(at.open(i) && o.open(i ^ 1))) return false;
        return joins(at, p, o, q, DIRS[i][1] != 0);
    }

    private static At remember(Map<Long, At> known, long c, At at) {
        known.put(c, at);
        return at;
    }

    /** Whether what stands at p takes in what stands at q beside it (vertical: q is over or under p). */
    private static boolean joins(At at, long p, At o, long q, boolean vertical) {
        Kind k = at.kind, n = o.kind;
        if (k == Kind.PUMP) {
            if (step(p, at.in) != q && step(p, at.out) != q) return false;
            return n == Kind.PIPE || n == Kind.WELL && vertical || n == Kind.TANK || n == Kind.INTAKE || n == Kind.CHANNEL;
        }
        if (k == Kind.WELL) return vertical && (n == Kind.PIPE || faces(o, q, p));
        // A creative source or sink takes a tank, an intake or a feed against it, and they it.
        if (at.direct && (n == Kind.TANK || n == Kind.INTAKE) || o.direct && (k == Kind.TANK || k == Kind.INTAKE)) return true;
        if (faces(o, q, p)) return true;
        if (n == Kind.PUMP) return false;
        if (k == Kind.PIPE && n == Kind.WELL) return vertical;
        if (k == Kind.CHANNEL) return n == Kind.PIPE || n == Kind.CHANNEL && !vertical;
        return switch (n) {
            case PIPE -> true;
            case TANK -> k == Kind.PIPE || k == Kind.TANK; // tanks beside one another: one vessel if they make a box (Vessels)
            case INTAKE, CHANNEL -> k == Kind.PIPE;
            default -> false;
        };
    }
}
