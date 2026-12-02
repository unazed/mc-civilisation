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
        return place(sites, List.of(), size);
    }

    /** Sites placed together: a group's members in a column of cells one under the next, in its order, at their mean position. */
    private record Unit(String id, List<String> members, int x, int z) {
    }

    /**
     * groups: sites that are to sit together (controllers sharing a room), each placed as one block
     * of cells stacked in a column, in the order given. A site in no group (or alone in one) is placed by itself.
     */
    public static Map<String, Cell> place(List<Site> sites, List<List<String>> groups, int size) {
        int s = Math.max(1, size);
        Map<String, Site> byId = new HashMap<>();
        for (Site site : sites) byId.put(site.id(), site);
        List<Unit> units = new ArrayList<>();
        java.util.Set<String> grouped = new java.util.HashSet<>();
        for (List<String> g : groups) {
            List<String> members = new ArrayList<>();
            for (String id : g) if (byId.containsKey(id) && !grouped.contains(id)) members.add(id);
            if (members.size() < 2) continue;
            grouped.addAll(members);
            long x = 0, z = 0;
            for (String id : members) {
                x += byId.get(id).x();
                z += byId.get(id).z();
            }
            units.add(new Unit(members.get(0), members, (int) Math.round((double) x / members.size()), (int) Math.round((double) z / members.size())));
        }
        for (Site site : sites) if (!grouped.contains(site.id())) units.add(new Unit(site.id(), List.of(site.id()), site.x(), site.z()));
        // The unit nearest a cell's middle keeps it; ties go by id so the outcome never depends on the list's order.
        units.sort(Comparator.<Unit>comparingLong(u -> offCentre(u.x(), u.z(), s)).thenComparing(Unit::id));
        Map<Long, String> taken = new HashMap<>();
        Map<String, int[]> at = new HashMap<>();
        for (Unit u : units) {
            int[] cell = free(taken, u.x(), u.z(), s, u.members().size());
            for (int k = 0; k < u.members().size(); k++) {
                taken.put(key(cell[0], cell[1] + k), u.members().get(k));
                at.put(u.members().get(k), new int[]{cell[0], cell[1] + k});
            }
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

    private static long offCentre(int x, int z, int size) {
        long dx = x - (long) home(x, size) * size, dz = z - (long) home(z, size) * size;
        return dx * dx + dz * dz;
    }

    private static long key(int col, int row) {
        return ((long) col << 32) ^ (row & 0xFFFFFFFFL);
    }

    /** The unit's own cell, else the free cell nearest its real position in the closest ring that has one (with height cells free from it down). */
    private static int[] free(Map<Long, String> taken, int x, int z, int size, int height) {
        int c0 = home(x, size), r0 = home(z, size);
        for (int ring = 0; ; ring++) {
            int[] best = null;
            long bestD = Long.MAX_VALUE;
            for (int dr = -ring; dr <= ring; dr++) {
                for (int dc = -ring; dc <= ring; dc++) {
                    if (Math.max(Math.abs(dc), Math.abs(dr)) != ring) continue;
                    boolean clear = true;
                    for (int k = 0; k < height && clear; k++) clear = !taken.containsKey(key(c0 + dc, r0 + dr + k));
                    if (!clear) continue;
                    long dx = x - (long) (c0 + dc) * size, dz = z - (long) (r0 + dr) * size;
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
