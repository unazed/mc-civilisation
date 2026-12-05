package dev.concord.sim.flows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongFunction;

/**
 * Which blocks make a boiler (steam slice 2, the owner's design: a small controller, the shape the
 * player's): from its front, every shell block joined face to face (plain plate, feed valves, steam
 * valves, safety valves), within REACH of the front on each axis. Up to MOST blocks, the front among
 * them; past that it isn't a boiler until some come off. A shell joined to another front belongs to
 * neither. Pure, tested; the game says what stands where.
 */
public final class BoilerShape {
    private BoilerShape() {
    }

    /** The most blocks a boiler's shell is (the front among them), and how far from its front one can be on any axis. */
    public static final int MOST = 32, REACH = 8;

    public enum Part { NONE, FRONT, SHELL, FEED, STEAM, SAFETY }

    /** What a boiler's made of (cells as {@link Cells#pack}), and what's wrong with it, worst first (empty: it's whole). */
    public record Found(Set<Long> shell, List<Long> feeds, List<Long> steam, List<Long> safety, List<String> problems) {
        public boolean formed() {
            return problems.stream().noneMatch(BoilerShape::fatal);
        }

        /** How many shell blocks are in each layer, from the lowest up (for {@link Boiler#level}), and the lowest layer's y. */
        public int[] layers() {
            int low = lowest(), high = Integer.MIN_VALUE;
            for (long c : shell) high = Math.max(high, Cells.y(c));
            int[] out = new int[shell.isEmpty() ? 0 : high - low + 1];
            for (long c : shell) out[Cells.y(c) - low]++;
            return out;
        }

        public int lowest() {
            int low = Integer.MAX_VALUE;
            for (long c : shell) low = Math.min(low, Cells.y(c));
            return shell.isEmpty() ? 0 : low;
        }
    }

    /** Problems that stop it being a boiler at all; the rest are warnings. */
    public static boolean fatal(String problem) {
        return problem.startsWith("too_big") || problem.equals("shared");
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
        int counted = 1;
        while (!todo.isEmpty()) {
            long c = todo.poll();
            for (int i = 0; i < 6; i++) {
                long q = Cells.side(c, i);
                if (shell.contains(q) || Math.abs(Cells.x(q) - Cells.x(front)) > REACH || Math.abs(Cells.y(q) - Cells.y(front)) > REACH
                        || Math.abs(Cells.z(q) - Cells.z(front)) > REACH) continue;
                Part p = at.apply(q);
                if (p == null || p == Part.NONE) continue;
                if (p == Part.FRONT) {
                    shared = true;
                    continue;
                }
                shell.add(q);
                counted++;
                switch (p) {
                    case FEED -> feeds.add(q);
                    case STEAM -> steam.add(q);
                    case SAFETY -> safety.add(q);
                    default -> {
                    }
                }
                // Past the most, keep counting a little so the screen can say by how much, then stop.
                if (counted <= MOST * 2) todo.add(q);
            }
        }
        if (shared) problems.add("shared");
        if (shell.size() > MOST) problems.add("too_big:" + shell.size());
        if (feeds.isEmpty()) problems.add("no_feed");
        if (steam.isEmpty()) problems.add("no_steam");
        if (safety.isEmpty()) problems.add("no_safety");
        return new Found(shell, feeds, steam, safety, problems);
    }
}
