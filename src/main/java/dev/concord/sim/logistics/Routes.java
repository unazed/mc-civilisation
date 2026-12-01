package dev.concord.sim.logistics;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lines for the logistics page's links, at right angles and never through a structure. Routes are
 * in half cells: a structure's middle is (2·col + 1, 2·row + 1), and the streets between rows and
 * columns run along the even numbers. A link goes straight where the way is clear, round one
 * corner through empty cells where it can, and along the streets otherwise. Lines that would lie
 * on top of each other get lanes: 0 is the middle, then 1, −1, 2, −2 beside it.
 */
public final class Routes {
    private Routes() {
    }

    public record Link(String from, String to) {
    }

    /** Corners from one structure's middle to the other's, and the lane of each stretch between them. */
    public record Route(int[] xs, int[] ys, int[] lanes) {
    }

    private record Laid(boolean across, int fixed, int lo, int hi, int lane) {
    }

    /** One route per link, in the links' order; null where an end has no cell or both ends are the same. */
    public static List<Route> route(Map<String, Layout.Cell> cells, List<Link> links) {
        Set<Long> full = new HashSet<>();
        for (Layout.Cell c : cells.values()) full.add(key(c.col(), c.row()));
        List<Laid> laid = new ArrayList<>();
        List<Route> out = new ArrayList<>();
        for (Link l : links) {
            Layout.Cell a = cells.get(l.from()), b = cells.get(l.to());
            if (a == null || b == null || a.equals(b)) {
                out.add(null);
                continue;
            }
            int[][] p = corners(full, a, b);
            int[] lanes = new int[p[0].length - 1];
            for (int i = 0; i < lanes.length; i++) {
                boolean across = p[1][i] == p[1][i + 1];
                int fixed = across ? p[1][i] : p[0][i];
                int lo = across ? Math.min(p[0][i], p[0][i + 1]) : Math.min(p[1][i], p[1][i + 1]);
                int hi = across ? Math.max(p[0][i], p[0][i + 1]) : Math.max(p[1][i], p[1][i + 1]);
                lanes[i] = lane(laid, across, fixed, lo, hi);
                laid.add(new Laid(across, fixed, lo, hi, lanes[i]));
            }
            out.add(new Route(p[0], p[1], lanes));
        }
        return out;
    }

    private static long key(int col, int row) {
        return ((long) col << 32) ^ (row & 0xFFFFFFFFL);
    }

    /** The first lane no line already laid along the same stretch is using. */
    private static int lane(List<Laid> laid, boolean across, int fixed, int lo, int hi) {
        Set<Integer> used = new HashSet<>();
        for (Laid s : laid) {
            if (s.across() == across && s.fixed() == fixed && Math.min(hi, s.hi()) > Math.max(lo, s.lo())) used.add(s.lane());
        }
        for (int n = 0; ; n++) {
            int lane = n == 0 ? 0 : (n % 2 == 1 ? (n + 1) / 2 : -n / 2);
            if (!used.contains(lane)) return lane;
        }
    }

    private static boolean rowClear(Set<Long> full, int row, int c1, int c2) {
        for (int c = Math.min(c1, c2) + 1; c < Math.max(c1, c2); c++) if (full.contains(key(c, row))) return false;
        return true;
    }

    private static boolean colClear(Set<Long> full, int col, int r1, int r2) {
        for (int r = Math.min(r1, r2) + 1; r < Math.max(r1, r2); r++) if (full.contains(key(col, r))) return false;
        return true;
    }

    private static int[][] corners(Set<Long> full, Layout.Cell a, Layout.Cell b) {
        int ax = 2 * a.col() + 1, ay = 2 * a.row() + 1, bx = 2 * b.col() + 1, by = 2 * b.row() + 1;
        if (a.row() == b.row()) {
            if (rowClear(full, a.row(), a.col(), b.col())) return new int[][]{{ax, bx}, {ay, by}};
            return new int[][]{{ax, ax, bx, bx}, {ay, ay - 1, ay - 1, by}};
        }
        if (a.col() == b.col()) {
            if (colClear(full, a.col(), a.row(), b.row())) return new int[][]{{ax, bx}, {ay, by}};
            return new int[][]{{ax, ax + 1, ax + 1, bx}, {ay, ay, by, by}};
        }
        // One corner, through b's column on a's row or a's column on b's row, when the corner and both arms are empty.
        if (!full.contains(key(b.col(), a.row())) && rowClear(full, a.row(), a.col(), b.col()) && colClear(full, b.col(), a.row(), b.row())) {
            return new int[][]{{ax, bx, bx}, {ay, ay, by}};
        }
        if (!full.contains(key(a.col(), b.row())) && colClear(full, a.col(), a.row(), b.row()) && rowClear(full, b.row(), a.col(), b.col())) {
            return new int[][]{{ax, ax, bx}, {ay, by, by}};
        }
        int sx = ax + Integer.signum(bx - ax), sy = by - Integer.signum(by - ay);
        return new int[][]{{ax, sx, sx, bx, bx}, {ay, ay, sy, sy, by}};
    }
}
