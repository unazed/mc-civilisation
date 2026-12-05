package dev.concord.sim.flows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongFunction;

/**
 * Which blocks make a boiler (steam, the owner's design: a small controller, the shape the player's,
 * a vessel that has to be whole). The shell is the front and every block of boiler plate joined to
 * it face to face (plain plate, feed valves, steam valves, safety valves), within REACH of the front
 * on each axis. The drum is the hollow the shell seals: every space beside the shell whose flood
 * through anything but plate never gets out past the shell's bounds. No sealed hollow (a hole
 * anywhere in it, or none at all) is no boiler, nor is one with something solid inside, one of more
 * than MOST m³, or a shell joined to another front. Pure, tested; the game says what stands where.
 */
public final class BoilerShape {
    private BoilerShape() {
    }

    /** The most a boiler holds (m³ of hollow), how far from its front its plate can be on any axis, and the most plate looked at. */
    public static final int MOST = 32, REACH = 8, MOST_PLATE = 200;

    /** What stands at a place: nothing (air, or only a fluid), a boiler part, or anything else solid. */
    public enum Part { NONE, FRONT, SHELL, FEED, STEAM, SAFETY, OTHER }

    /**
     * What a boiler's made of (cells as {@link Cells#pack}): its shell, the hollow it seals, its
     * valves; and what's wrong with it, worst first (fatal ones first: then it isn't a boiler).
     */
    public record Found(Set<Long> shell, Set<Long> inside, List<Long> feeds, List<Long> steam, List<Long> safety, List<String> problems) {
        public boolean formed() {
            return problems.stream().noneMatch(BoilerShape::fatal);
        }

        /** How many cells of its hollow are in each layer, from the lowest up (for {@link Boiler#level}). */
        public int[] layers() {
            if (inside.isEmpty()) return new int[0];
            int low = lowest(), high = Integer.MIN_VALUE;
            for (long c : inside) high = Math.max(high, Cells.y(c));
            int[] out = new int[high - low + 1];
            for (long c : inside) out[Cells.y(c) - low]++;
            return out;
        }

        /** The y of its hollow's lowest layer (where its water's level is measured from). */
        public int lowest() {
            int low = Integer.MAX_VALUE;
            for (long c : inside) low = Math.min(low, Cells.y(c));
            return inside.isEmpty() ? 0 : low;
        }
    }

    /** Problems that stop it being a boiler at all; the rest are warnings. */
    public static boolean fatal(String problem) {
        return problem.startsWith("too_big") || problem.equals("shared") || problem.equals("not_sealed") || problem.equals("filled")
                || problem.equals("too_much_plate");
    }

    /** Floods out from a front. */
    public static Found find(long front, LongFunction<Part> at) {
        Set<Long> shell = new TreeSet<>();
        List<Long> feeds = new ArrayList<>(), steam = new ArrayList<>(), safety = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        ArrayDeque<Long> todo = new ArrayDeque<>();
        shell.add(front);
        todo.add(front);
        boolean shared = false;
        while (!todo.isEmpty() && shell.size() <= MOST_PLATE) {
            long c = todo.poll();
            for (int i = 0; i < 6; i++) {
                long q = Cells.side(c, i);
                if (shell.contains(q) || !nearFront(front, q)) continue;
                Part p = at.apply(q);
                if (p == Part.FRONT) {
                    shared = true;
                    continue;
                }
                if (!plate(p)) continue;
                shell.add(q);
                switch (p) {
                    case FEED -> feeds.add(q);
                    case STEAM -> steam.add(q);
                    case SAFETY -> safety.add(q);
                    default -> {
                    }
                }
                todo.add(q);
            }
        }
        // The hollow: each space beside the shell floods through anything but plate; a flood that
        // reaches the shell's bounds has got out, one that doesn't is sealed in.
        int[] box = bounds(shell);
        Set<Long> inside = new TreeSet<>(), outside = new HashSet<>();
        boolean filled = false;
        for (long c : shell) {
            for (int i = 0; i < 6; i++) {
                long start = Cells.side(c, i);
                if (shell.contains(start) || inside.contains(start) || outside.contains(start)) continue;
                Set<Long> pocket = new HashSet<>();
                boolean out = false, solid = false;
                ArrayDeque<Long> flood = new ArrayDeque<>();
                pocket.add(start);
                flood.add(start);
                while (!flood.isEmpty()) {
                    long q = flood.poll();
                    if (outside.contains(q) || onEdge(box, q)) {
                        out = true;
                        break;
                    }
                    Part p = at.apply(q);
                    if (p == Part.OTHER || p == Part.FRONT) solid = true;
                    for (int j = 0; j < 6; j++) {
                        long n = Cells.side(q, j);
                        if (shell.contains(n) || pocket.contains(n)) continue;
                        pocket.add(n);
                        flood.add(n);
                    }
                }
                if (out) {
                    outside.addAll(pocket);
                } else {
                    inside.addAll(pocket);
                    filled |= solid;
                }
            }
        }
        if (shared) problems.add("shared");
        if (shell.size() > MOST_PLATE) problems.add("too_much_plate");
        if (inside.isEmpty()) problems.add("not_sealed");
        else if (inside.size() > MOST) problems.add("too_big:" + inside.size());
        if (filled) problems.add("filled");
        if (feeds.isEmpty()) problems.add("no_feed");
        if (steam.isEmpty()) problems.add("no_steam");
        if (safety.isEmpty()) problems.add("no_safety");
        return new Found(shell, inside, feeds, steam, safety, problems);
    }

    private static boolean plate(Part p) {
        return p == Part.SHELL || p == Part.FEED || p == Part.STEAM || p == Part.SAFETY;
    }

    private static boolean nearFront(long front, long q) {
        return Math.abs(Cells.x(q) - Cells.x(front)) <= REACH && Math.abs(Cells.y(q) - Cells.y(front)) <= REACH
                && Math.abs(Cells.z(q) - Cells.z(front)) <= REACH;
    }

    /** The shell's bounds: least and most x, y, z. */
    private static int[] bounds(Set<Long> shell) {
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (long c : shell) {
            b[0] = Math.min(b[0], Cells.x(c));
            b[1] = Math.min(b[1], Cells.y(c));
            b[2] = Math.min(b[2], Cells.z(c));
            b[3] = Math.max(b[3], Cells.x(c));
            b[4] = Math.max(b[4], Cells.y(c));
            b[5] = Math.max(b[5], Cells.z(c));
        }
        return b;
    }

    /** On or past the shell's bounds: a space there is open to the outside. */
    private static boolean onEdge(int[] b, long q) {
        int x = Cells.x(q), y = Cells.y(q), z = Cells.z(q);
        return x <= b[0] || y <= b[1] || z <= b[2] || x >= b[3] || y >= b[4] || z >= b[5];
    }
}
