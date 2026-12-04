package dev.concord.sim.flows;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * What one flue network takes in, flooding out from a firebox: the flues beside it (on any face but
 * the one in front of its mouth), the flues joined to those face to face, and every other firebox
 * one of them touches (again not at its mouth), going on through that firebox's other faces. So a
 * firebox is in one network only: a flue that nothing but a second firebox touches is still the
 * first one's network. Pure: the game says what stands at each cell.
 */
public final class FlueFlood {
    private FlueFlood() {
    }

    /**
     * What stands at a cell: a flue and the sides it's open on (bits: down, up, north, south, west,
     * east; set with the wrench), or a firebox with the cell in front of its mouth. A flue joins what's
     * on an open side of it; two flues only where both are open to each other.
     */
    public record At(boolean firebox, long front, int sides) {
        /** A flue open all round (a port). */
        public static final At FLUE = new At(false, 0, Cells.ALL);

        public static At firebox(long front) {
            return new At(true, front, Cells.ALL);
        }

        public static At flue(int sides) {
            return new At(false, 0, sides);
        }

        boolean open(int side) {
            return (sides >> side & 1) != 0;
        }
    }

    /** What stands at each cell; null where there's neither a flue nor a firebox (or the cell isn't loaded). */
    public interface World {
        At at(long cell);
    }

    /** The flues a flood took, in the order met, and its fireboxes with the cell in front of each one's mouth. */
    public record Found(Set<Long> flues, Map<Long, Long> fires) {
    }

    private static final int[][] DIRS = Cells.DIRS;

    private static long step(long c, int[] d) {
        return Cells.step(c, d);
    }

    /** The flues beside a firebox that join it and no earlier flood took: queued, and marked seen. */
    private static void beside(long firebox, At fire, World world, Set<Long> seen, ArrayDeque<Long> queue) {
        for (int i = 0; i < 6; i++) {
            long q = step(firebox, DIRS[i]);
            if (q == fire.front) continue;
            At o = world.at(q);
            if (o != null && !o.firebox && o.open(i ^ 1) && seen.add(q)) queue.add(q);
        }
    }

    /**
     * Floods from a firebox. seen holds every flue an earlier flood took and gets this one's added;
     * it stops at max flues. Nothing found (no flues): the firebox has no flue of its own left to it.
     */
    public static Found from(long firebox, World world, Set<Long> seen, int max) {
        Set<Long> flues = new LinkedHashSet<>();
        Map<Long, Long> fires = new LinkedHashMap<>();
        At start = world.at(firebox);
        ArrayDeque<Long> queue = new ArrayDeque<>();
        if (start != null && start.firebox) beside(firebox, start, world, seen, queue);
        while (!queue.isEmpty() && flues.size() < max) {
            long p = queue.poll();
            flues.add(p);
            At at = world.at(p);
            for (int i = 0; i < 6; i++) {
                if (at != null && !at.open(i)) continue;
                long q = step(p, DIRS[i]);
                At o = world.at(q);
                if (o == null || !o.firebox && !o.open(i ^ 1)) continue;
                if (o.firebox) {
                    // Joined anywhere but at its mouth; and on through its other faces.
                    if (o.front != p && fires.putIfAbsent(q, o.front) == null) beside(q, o, world, seen, queue);
                } else if (seen.add(q)) {
                    queue.add(q);
                }
            }
        }
        return new Found(flues, fires);
    }

    /**
     * Every flue and firebox joined to any of some seeds: what the floods from fireboxes among them
     * could reach (they never leave it, and no flood from outside comes in), so the networks there
     * can be found again on their own. Seeds with nothing on them are passed over. Null if it's more
     * than max cells.
     */
    public static Set<Long> reach(Iterable<Long> seeds, World world, int max) {
        Map<Long, At> known = new java.util.HashMap<>();
        Set<Long> out = new LinkedHashSet<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        java.util.function.LongFunction<At> w = c -> {
            if (known.containsKey(c)) return known.get(c);
            At a = world.at(c);
            known.put(c, a);
            return a;
        };
        for (long s : seeds) if (!out.contains(s) && w.apply(s) != null) {
            out.add(s);
            queue.add(s);
        }
        while (!queue.isEmpty()) {
            if (out.size() > max) return null;
            long p = queue.poll();
            At at = w.apply(p);
            for (int i = 0; i < 6; i++) {
                long q = Cells.side(p, i);
                if (out.contains(q)) continue;
                At o = w.apply(q);
                if (o == null || at.firebox && o.firebox) continue;
                // A flue and a firebox join where the flue's open toward it and it isn't the firebox's mouth;
                // two flues where both are open to each other.
                boolean joined = at.firebox ? o.open(i ^ 1) && at.front != q
                        : o.firebox ? at.open(i) && o.front != p
                        : at.open(i) && o.open(i ^ 1);
                if (joined) {
                    out.add(q);
                    queue.add(q);
                }
            }
        }
        return out;
    }
}
