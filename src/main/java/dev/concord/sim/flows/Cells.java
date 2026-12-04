package dev.concord.sim.flows;

/**
 * Cells as the networks name them: a block's place packed into a long, the same layout as vanilla's
 * BlockPos.asLong (x 26 bits at 38, z 26 bits at 12, y 12 bits at 0), so the game can use
 * BlockPos.of and asLong on them. Sides are bits in Direction.ordinal order: down 1, up 2, north 4,
 * south 8, west 16, east 32. Pure.
 */
public final class Cells {
    private Cells() {
    }

    /** Every side open; and sides worked out from what's around the cell (a port, a riser). */
    public static final int ALL = 63, AUTO = -1;

    /** The six steps to the cells beside one, in side order. */
    public static final int[][] DIRS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int x(long p) {
        return (int) (p >> 38);
    }

    public static int y(long p) {
        return (int) (p << 52 >> 52);
    }

    public static int z(long p) {
        return (int) (p << 26 >> 38);
    }

    /** The cell so far from p. */
    public static long step(long p, int dx, int dy, int dz) {
        return pack(x(p) + dx, y(p) + dy, z(p) + dz);
    }

    /** The cell beside p on a side (0 to 5). */
    public static long side(long p, int side) {
        int[] d = DIRS[side];
        return step(p, d[0], d[1], d[2]);
    }

    /** The cell a step (dx, dy, dz as an array) from p. */
    public static long step(long p, int[] d) {
        return step(p, d[0], d[1], d[2]);
    }

    /** Whether sides has that side open (AUTO counts as open to anything). */
    public static boolean open(int sides, int side) {
        return sides == AUTO || (sides >> side & 1) != 0;
    }

    /** Whether two cells side by side join: each open toward the other (side is from a's to b's). */
    public static boolean meet(int a, int b, int side) {
        return open(a, side) && open(b, side ^ 1);
    }

    /**
     * A worked-out cell's open sides (AUTO): open to what joins it, and with one thing only on it, on
     * the far side from that too (an end).
     */
    public static int resolve(int joined, int count) {
        return count == 1 && joined != 0 ? joined | 1 << (Integer.numberOfTrailingZeros(joined) ^ 1) : joined;
    }
}
