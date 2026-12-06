package dev.concord.sim.flows;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Headings (the owner's design, 2026-12-05; after Well Sinking): tunnels dug out sideways from the foot
 * of a well's shaft, as the chalk waterworks drove them. Where a heading runs under another chunk's
 * water it reaches that chunk's ground too, so the one well draws on several chunks' stores. Each
 * metre of heading is a column of the tunnel; a column under a chunk's water is wet, and 16 wet metres
 * into a chunk reach all of its ground. The well's own chunk is always reached in full. Pure.
 */
public final class Headings {
    private Headings() {
    }

    /** How far out from the shaft a heading counts (blocks, along the ground either way). */
    public static final int REACH = 48;
    /** Wet metres into a chunk that reach all its ground. */
    public static final int FULL = 16;
    /** The most cells a scan looks at. */
    private static final int MOST = 4096;

    /** Whether a cell is open (dug out), or null when it can't be known now (not loaded). */
    public interface Open {
        Boolean at(int x, int y, int z);
    }

    /** A chunk's key, as Minecraft's ChunkPos.asLong. */
    public static long chunk(int blockX, int blockZ) {
        return ((long) (blockX >> 4) & 0xFFFFFFFFL) | (((long) (blockZ >> 4) & 0xFFFFFFFFL) << 32);
    }

    /**
     * The headings out of a shaft at (x, z) whose lowest open cell is at bottom: open cells joined to the
     * shaft's foot, from a block under it to two over (a tunnel two high, dug level or near it), out to
     * REACH. By chunk, the floor (lowest y) of each column of heading, the shaft's own column left out.
     * Null if a cell it needed couldn't be known (keep what was found before).
     */
    public static Map<Long, int[]> scan(int x, int z, int bottom, Open open) {
        int lo = bottom - 1, hi = bottom + 2;
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        Map<Long, Integer> floor = new HashMap<>();
        for (int y = bottom; y <= hi; y++) {
            Boolean o = open.at(x, y, z);
            if (o == null) return null;
            if (!o && y > bottom) break;
            queue.add(new int[]{x, y, z});
            seen.add(key(x, y, z));
        }
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
        while (!queue.isEmpty() && seen.size() < MOST) {
            int[] c = queue.poll();
            for (int[] s : steps) {
                int nx = c[0] + s[0], ny = c[1] + s[1], nz = c[2] + s[2];
                if (ny < lo || ny > hi || Math.abs(nx - x) + Math.abs(nz - z) > REACH) continue;
                if (nx == x && nz == z && ny < bottom) continue; // under the shaft is ground, not heading
                if (!seen.add(key(nx, ny, nz))) continue;
                Boolean o = open.at(nx, ny, nz);
                if (o == null) return null;
                if (!o) continue;
                queue.add(new int[]{nx, ny, nz});
                if (nx != x || nz != z) floor.merge(column(nx, nz), ny, Math::min);
            }
        }
        Map<Long, List<Integer>> byChunk = new HashMap<>();
        floor.forEach((col, y) -> byChunk.computeIfAbsent(chunk((int) (col >> 32), (int) (long) col), k -> new java.util.ArrayList<>()).add(y));
        Map<Long, int[]> out = new HashMap<>();
        byChunk.forEach((k, ys) -> out.put(k, ys.stream().mapToInt(Integer::intValue).sorted().toArray()));
        return out;
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    private static long column(int x, int z) {
        return (long) x << 32 | ((long) z & 0xFFFFFFFFL);
    }

    /** Metres of heading under the water (its floor under the water's height, y). */
    public static int wet(int[] floors, double water) {
        int n = 0;
        for (int f : floors) if (f < water) n++;
        return n;
    }

    /** How much of a chunk's ground so many wet metres reach (0 to 1). */
    public static double contact(int wet) {
        return Math.max(0, Math.min(1, wet / (double) FULL));
    }

    /**
     * One chunk a well draws on: its site, what's missing from its store (kg), how much of its ground
     * the well reaches (0 to 1; its own chunk 1), and how many wells draw on it (sharing what it gives).
     */
    public record Part(Aquifer.Site site, double deficit, double contact, int sharing, double scale) {
        public Part(Aquifer.Site site, double deficit, double contact, int sharing) {
            this(site, deficit, contact, sharing, 1);
        }

        /** What it gives the well for each metre its water is drawn down (kg/s a m), each metre counting as scale (Aquifer.scale). */
        public double given() {
            return Aquifer.given(site, deficit) * contact * Math.max(1, scale) / Math.max(1, sharing);
        }
    }

    /** What the well gets from all of them for each metre it's drawn down (kg/s a m). */
    public static double given(List<Part> parts) {
        double y = 0;
        for (Part p : parts) y += p.given();
        return y;
    }

    /** The same as a resistance between the ground's water and the well's (Pa a kg/s), for a liquid this dense. */
    public static double seep(List<Part> parts, double density) {
        double y = given(parts);
        return y <= 0 ? Aquifer.SEALED : Math.min(Aquifer.SEALED, density * Fluid.G / y);
    }

    /** What the well drew (kg) out of each chunk's store: in step with what each gives (all from the first if none does). */
    public static double[] split(List<Part> parts, double kg) {
        double[] out = new double[parts.size()];
        if (parts.isEmpty()) return out;
        double y = given(parts);
        if (!(y > 0)) {
            out[0] = kg;
            return out;
        }
        for (int i = 0; i < parts.size(); i++) out[i] = kg * parts.get(i).given() / y;
        return out;
    }
}
