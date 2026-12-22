package dev.concord.room;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Splits a room's cells into a few boxes that cover them exactly, so the default working
 * space (the whole room) can be edited like any other boxes. Greedy: grow along x, then z,
 * then y. A plain rectangular room becomes one box. Plain Java, unit tested.
 */
public final class RoomBoxes {
    private RoomBoxes() {
    }

    public static List<Box> decompose(Set<Long> cells) {
        List<long[]> sorted = new ArrayList<>();
        for (long p : cells) {
            sorted.add(new long[]{RoomScanner.unpackY(p), RoomScanner.unpackZ(p), RoomScanner.unpackX(p)});
        }
        // Lowest y, then z, then x first, so each box starts at its minimum corner.
        sorted.sort((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0])
                : a[1] != b[1] ? Long.compare(a[1], b[1]) : Long.compare(a[2], b[2]));

        Set<Long> used = new HashSet<>();
        List<Box> boxes = new ArrayList<>();
        for (long[] c : sorted) {
            int x0 = (int) c[2], y0 = (int) c[0], z0 = (int) c[1];
            if (used.contains(RoomScanner.pack(x0, y0, z0))) continue;

            int x1 = x0;
            while (free(cells, used, x1 + 1, x1 + 1, y0, y0, z0, z0)) x1++;
            int z1 = z0;
            while (free(cells, used, x0, x1, y0, y0, z1 + 1, z1 + 1)) z1++;
            int y1 = y0;
            while (free(cells, used, x0, x1, y1 + 1, y1 + 1, z0, z1)) y1++;

            for (int x = x0; x <= x1; x++)
                for (int y = y0; y <= y1; y++)
                    for (int z = z0; z <= z1; z++)
                        used.add(RoomScanner.pack(x, y, z));
            boxes.add(new Box(x0, y0, z0, x1, y1, z1));
        }
        return boxes;
    }

    private static boolean free(Set<Long> cells, Set<Long> used, int xa, int xb, int ya, int yb, int za, int zb) {
        for (int x = xa; x <= xb; x++)
            for (int y = ya; y <= yb; y++)
                for (int z = za; z <= zb; z++) {
                    long p = RoomScanner.pack(x, y, z);
                    if (!cells.contains(p) || used.contains(p)) return false;
                }
        return true;
    }

    /** The room cells covered by at least one box: the working space. */
    public static Set<Long> clip(Set<Long> room, List<Box> boxes) {
        Set<Long> out = new HashSet<>();
        for (long p : room) {
            int x = RoomScanner.unpackX(p), y = RoomScanner.unpackY(p), z = RoomScanner.unpackZ(p);
            for (Box b : boxes) {
                if (b.contains(x, y, z)) {
                    out.add(p);
                    break;
                }
            }
        }
        return out;
    }

    /**
     * Positions that share a face with one of the cells but aren't cells themselves: the solid
     * blocks lining a space, which is where containers and other accessories sit.
     */
    public static Set<Long> lining(Set<Long> cells) {
        Set<Long> out = new HashSet<>();
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (long p : cells) {
            int x = RoomScanner.unpackX(p), y = RoomScanner.unpackY(p), z = RoomScanner.unpackZ(p);
            for (int[] d : dirs) {
                long n = RoomScanner.pack(x + d[0], y + d[1], z + d[2]);
                if (!cells.contains(n)) out.add(n);
            }
        }
        return out;
    }

    /** The room minus cells already covered by other structures' boxes. */
    public static Set<Long> unclaimed(Set<Long> room, List<Box> others) {
        Set<Long> out = new HashSet<>(room);
        out.removeAll(clip(room, others));
        return out;
    }

    /**
     * Floor cells: space you can stand in, with something solid below and room for your head
     * above. Counts walkable floor area in blocks (1 block = 1 m²).
     */
    public static int floorArea(Set<Long> cells) {
        int n = 0;
        for (long p : cells) if (isFloor(cells, p)) n++;
        return n;
    }

    /** Whether one of the cells is floor. */
    public static boolean isFloor(Set<Long> cells, long p) {
        int x = RoomScanner.unpackX(p), y = RoomScanner.unpackY(p), z = RoomScanner.unpackZ(p);
        return !cells.contains(RoomScanner.pack(x, y - 1, z)) && cells.contains(RoomScanner.pack(x, y + 1, z));
    }
}
