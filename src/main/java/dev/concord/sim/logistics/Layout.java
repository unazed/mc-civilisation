package dev.concord.sim.logistics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Where structures sit on the logistics page: each starts at its real position, snapped to a
 * coarse grid, so no two share a cell and the picture keeps its compass sense. Empty rows and
 * columns are then dropped: the page isn't to scale, and links carry their real path lengths.
 * The same sites always give the same cells; a new one only moves those it lands on.
 */
public final class Layout {
    private Layout() {
    }

    /** A structure at block x, z. */
    public record Site(String id, int x, int z) {
    }

    public record Cell(int col, int row) {
    }

    /** size: blocks to a grid cell. */
    public static Map<String, Cell> place(List<Site> sites, int size) {
        int s = Math.max(1, size);
        List<Site> order = new ArrayList<>(sites);
        // The site nearest a cell's middle keeps it; ties go by id so the outcome never depends on the list's order.
        order.sort(Comparator.<Site>comparingLong(a -> offCentre(a, s)).thenComparing(Site::id));
        Map<Long, String> taken = new HashMap<>();
        Map<String, int[]> at = new HashMap<>();
        for (Site site : order) {
            int[] cell = free(taken, site, s);
            taken.put(key(cell[0], cell[1]), site.id());
            at.put(site.id(), cell);
        }
        TreeSet<Integer> cols = new TreeSet<>(), rows = new TreeSet<>();
        for (int[] c : at.values()) {
            cols.add(c[0]);
            rows.add(c[1]);
        }
        List<Integer> colList = new ArrayList<>(cols), rowList = new ArrayList<>(rows);
        Map<String, Cell> out = new LinkedHashMap<>();
        for (Site site : sites) {
            int[] c = at.get(site.id());
            out.put(site.id(), new Cell(colList.indexOf(c[0]), rowList.indexOf(c[1])));
        }
        return out;
    }

    private static int home(int v, int size) {
        return Math.floorDiv(v + size / 2, size);
    }

    private static long offCentre(Site a, int size) {
        long dx = a.x() - (long) home(a.x(), size) * size, dz = a.z() - (long) home(a.z(), size) * size;
        return dx * dx + dz * dz;
    }

    private static long key(int col, int row) {
        return ((long) col << 32) ^ (row & 0xFFFFFFFFL);
    }

    /** The site's own cell, else the free cell nearest its real position in the closest ring that has one. */
    private static int[] free(Map<Long, String> taken, Site site, int size) {
        int c0 = home(site.x(), size), r0 = home(site.z(), size);
        for (int ring = 0; ; ring++) {
            int[] best = null;
            long bestD = Long.MAX_VALUE;
            for (int dr = -ring; dr <= ring; dr++) {
                for (int dc = -ring; dc <= ring; dc++) {
                    if (Math.max(Math.abs(dc), Math.abs(dr)) != ring || taken.containsKey(key(c0 + dc, r0 + dr))) continue;
                    long dx = site.x() - (long) (c0 + dc) * size, dz = site.z() - (long) (r0 + dr) * size;
                    long d = dx * dx + dz * dz;
                    if (d < bestD) {
                        bestD = d;
                        best = new int[]{c0 + dc, r0 + dr};
                    }
                }
            }
            if (best != null) return best;
        }
    }
}
