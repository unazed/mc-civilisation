package dev.concord.sim.flows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tank blocks grouped into vessels (the owner's ask, 2026-12-06). Tank blocks joined face to face that
 * fill a box exactly (no more than WIDEST across either way) are one vessel: one water level, one floor
 * of w × d m². Any other group falls back to columns, each stack of tanks one vessel a square metre
 * across, as before. Cells as Cells packs them. Pure.
 */
public final class Vessels {
    private Vessels() {
    }

    /** The widest a box can be either way (blocks). */
    public static final int WIDEST = 16;

    /**
     * One vessel: its key (its lowest, then most westerly and northerly cell: a column's floor), its
     * floor's height, how many cells tall, its floor's area (m²), and its cells bottom up.
     */
    public record Vessel(long key, int floorY, int height, int area, List<Long> cells) {
        public int volume() {
            return cells.size();
        }
    }

    /** Each tank cell's vessel. */
    public static Map<Long, Vessel> of(Set<Long> tanks) {
        Map<Long, Vessel> out = new HashMap<>();
        Set<Long> seen = new HashSet<>();
        for (long start : tanks) {
            if (!seen.add(start)) continue;
            List<Long> group = new ArrayList<>();
            ArrayDeque<Long> queue = new ArrayDeque<>();
            queue.add(start);
            while (!queue.isEmpty()) {
                long c = queue.poll();
                group.add(c);
                for (int[] d : Cells.DIRS) {
                    long q = Cells.step(c, d[0], d[1], d[2]);
                    if (tanks.contains(q) && seen.add(q)) queue.add(q);
                }
            }
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (long c : group) {
                x0 = Math.min(x0, Cells.x(c));
                y0 = Math.min(y0, Cells.y(c));
                z0 = Math.min(z0, Cells.z(c));
                x1 = Math.max(x1, Cells.x(c));
                y1 = Math.max(y1, Cells.y(c));
                z1 = Math.max(z1, Cells.z(c));
            }
            int w = x1 - x0 + 1, h = y1 - y0 + 1, d = z1 - z0 + 1;
            if ((long) w * h * d == group.size() && w <= WIDEST && d <= WIDEST) {
                put(out, new Vessel(Cells.pack(x0, y0, z0), y0, h, w * d, bottomUp(group)));
                continue;
            }
            // Not a box: each stack of tanks its own column.
            Map<Long, List<Long>> byColumn = new HashMap<>();
            for (long c : group) byColumn.computeIfAbsent(Cells.pack(Cells.x(c), 0, Cells.z(c)), k -> new ArrayList<>()).add(c);
            for (List<Long> col : byColumn.values()) {
                col.sort(Comparator.comparingInt(Cells::y));
                List<Long> run = new ArrayList<>();
                for (long c : col) {
                    if (!run.isEmpty() && Cells.y(c) != Cells.y(run.get(run.size() - 1)) + 1) {
                        put(out, column(run));
                        run = new ArrayList<>();
                    }
                    run.add(c);
                }
                put(out, column(run));
            }
        }
        return out;
    }

    private static Vessel column(List<Long> run) {
        long floor = run.get(0);
        return new Vessel(floor, Cells.y(floor), run.size(), 1, List.copyOf(run));
    }

    private static List<Long> bottomUp(List<Long> cells) {
        List<Long> out = new ArrayList<>(cells);
        out.sort(Comparator.comparingInt(Cells::y).thenComparingInt(Cells::x).thenComparingInt(Cells::z));
        return List.copyOf(out);
    }

    private static void put(Map<Long, Vessel> out, Vessel v) {
        for (long c : v.cells()) out.put(c, v);
    }

    /** The sides (Cells' bits) a tank cell's vessel carries on through: its neighbours in the same vessel. */
    public static int joined(Map<Long, Vessel> vessels, long cell) {
        Vessel v = vessels.get(cell);
        if (v == null) return 0;
        int bits = 0;
        for (int s = 0; s < 6; s++) {
            int[] d = Cells.DIRS[s];
            if (vessels.get(Cells.step(cell, d[0], d[1], d[2])) == v) bits |= 1 << s;
        }
        return bits;
    }

    /**
     * What each of a vessel's cells holds, filled bottom up a layer at a time, a layer's cells alike
     * (kg; each holds at most full).
     */
    public static double[] fill(List<Long> bottomUp, double mass, double full) {
        double[] out = new double[bottomUp.size()];
        double left = Math.max(0, mass);
        int i = 0;
        while (i < out.length) {
            int y = Cells.y(bottomUp.get(i)), j = i;
            while (j < out.length && Cells.y(bottomUp.get(j)) == y) j++;
            double each = Math.min(full, left / (j - i));
            for (int k = i; k < j; k++) out[k] = each;
            left -= each * (j - i);
            i = j;
        }
        return out;
    }
}
