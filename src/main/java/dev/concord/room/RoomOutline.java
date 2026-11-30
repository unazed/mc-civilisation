package dev.concord.room;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Turns a room's cells into the edges of its outer surface, for drawing.
 * An edge is kept only where the surface bends, so flat walls draw as one clean
 * rectangle instead of a grid. Plain Java, unit tested.
 */
public final class RoomOutline {

    /** A unit-length edge starting at (x, y, z) running one block along axis (0 = x, 1 = y, 2 = z). */
    public record Edge(int x, int y, int z, int axis) {
    }

    private RoomOutline() {
    }

    public static List<Edge> edges(Set<Long> cells) {
        Set<Edge> out = new LinkedHashSet<>();
        int[] c = new int[3];
        for (long packed : cells) {
            c[0] = RoomScanner.unpackX(packed);
            c[1] = RoomScanner.unpackY(packed);
            c[2] = RoomScanner.unpackZ(packed);
            for (int a = 0; a < 3; a++) {
                for (int s = -1; s <= 1; s += 2) {
                    if (has(cells, c, a, s)) {
                        continue; // face isn't on the surface
                    }
                    // The face's four edges: each runs along axis e, on side ts of axis t.
                    for (int e = 0; e < 3; e++) {
                        if (e == a) continue;
                        int t = 3 - a - e;
                        for (int ts = -1; ts <= 1; ts += 2) {
                            int[] n = c.clone();
                            n[t] += ts;
                            boolean flat = cells.contains(pack(n)) && !has(cells, n, a, s);
                            if (flat) {
                                continue; // the same wall carries on past this edge
                            }
                            int[] p = c.clone();
                            if (s > 0) p[a] += 1;
                            if (ts > 0) p[t] += 1;
                            out.add(new Edge(p[0], p[1], p[2], e));
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** Whether the neighbour of c one step along axis a (direction s) is in the room. */
    private static boolean has(Set<Long> cells, int[] c, int a, int s) {
        int[] n = c.clone();
        n[a] += s;
        return cells.contains(pack(n));
    }

    private static long pack(int[] p) {
        return RoomScanner.pack(p[0], p[1], p[2]);
    }
}
