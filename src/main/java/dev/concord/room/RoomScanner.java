package dev.concord.room;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * Checks whether a space is an enclosed, mob-proof room with a door.
 * Pure Java with no Minecraft types, so it can be unit tested on its own.
 */
public final class RoomScanner {

    public enum Cell {
        /** Something a mob could stand in or move through. */
        OPEN,
        /** Blocks movement. */
        WALL,
        /** Blocks movement and counts as the room's door. */
        DOOR,
        /** Outside the world's build height: reaching it means the room leaks. */
        VOID,
        /** Open air under the open sky: reaching it means the room is open to the outdoors. */
        SKY
    }

    @FunctionalInterface
    public interface CellQuery {
        Cell at(int x, int y, int z);
    }

    /** TOO_BIG: the fill hit the size limit before finding walls all round (say, a cave). */
    /** OUTSIDE_CLAIM: enclosed, but the room or its walls reach past the claim its controller is in (set by RoomCheck, not the scan). */
    public enum Outcome { ENCLOSED, LEAKS, TOO_BIG, NO_DOOR, NO_SPACE, OUTSIDE_CLAIM }

    /** cells holds the room's open cells (packed with {@link #pack}) when the outcome is ENCLOSED, NO_DOOR or OUTSIDE_CLAIM, else is empty. */
    public record Result(Outcome outcome, int volume, int doors, Set<Long> cells) {
        public Result(Outcome outcome, int volume, int doors) {
            this(outcome, volume, doors, Set.of());
        }

        public boolean ok() {
            return outcome == Outcome.ENCLOSED;
        }
    }

    private static final int[][] DIRS = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private RoomScanner() {
    }

    /**
     * Flood-fills open cells from (x, y, z). The room is too big if the fill exceeds
     * maxVolume, and leaks if it reaches VOID. Doors are counted as walls that touch the room.
     */
    public static Result scan(CellQuery query, int x, int y, int z, int maxVolume) {
        if (query.at(x, y, z) != Cell.OPEN) {
            return new Result(Outcome.NO_SPACE, 0, 0);
        }
        Set<Long> seen = new HashSet<>();
        Set<Long> doors = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{x, y, z});
        seen.add(pack(x, y, z));

        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] d : DIRS) {
                int nx = c[0] + d[0], ny = c[1] + d[1], nz = c[2] + d[2];
                long key = pack(nx, ny, nz);
                if (seen.contains(key) || doors.contains(key)) {
                    continue;
                }
                switch (query.at(nx, ny, nz)) {
                    case OPEN -> {
                        if (seen.size() >= maxVolume) {
                            return new Result(Outcome.TOO_BIG, seen.size(), doors.size());
                        }
                        seen.add(key);
                        queue.add(new int[]{nx, ny, nz});
                    }
                    case DOOR -> doors.add(key);
                    case VOID, SKY -> {
                        return new Result(Outcome.LEAKS, seen.size(), doors.size());
                    }
                    case WALL -> {
                    }
                }
            }
        }
        if (doors.isEmpty()) {
            return new Result(Outcome.NO_DOOR, seen.size(), 0, seen); // its cells too: heat and smoke don't need a door
        }
        return new Result(Outcome.ENCLOSED, seen.size(), doors.size(), seen);
    }

    /** Packs coordinates into one long: 26 bits for x and z, 12 bits for y. */
    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int unpackX(long p) {
        return (int) (p >> 38);
    }

    public static int unpackY(long p) {
        return (int) ((p << 52) >> 52);
    }

    public static int unpackZ(long p) {
        return (int) ((p << 26) >> 38);
    }
}
