package dev.concord.room;

import java.util.Optional;
import java.util.Set;

/** Finds somewhere a player can stand inside a room. Plain Java, unit tested. */
public final class StandSpot {
    private StandSpot() {
    }

    /**
     * The room cell nearest (x, y, z) with headroom above it (also a room cell) and something
     * solid below it (not a room cell). Returned packed with {@link RoomScanner#pack}.
     */
    public static Optional<Long> nearest(Set<Long> room, int x, int y, int z) {
        long best = 0;
        long bestDist = Long.MAX_VALUE;
        for (long p : room) {
            int cx = RoomScanner.unpackX(p), cy = RoomScanner.unpackY(p), cz = RoomScanner.unpackZ(p);
            if (!room.contains(RoomScanner.pack(cx, cy + 1, cz)) || room.contains(RoomScanner.pack(cx, cy - 1, cz))) {
                continue;
            }
            long dx = cx - x, dy = cy - y, dz = cz - z;
            // Height counts extra, so the floor beside the hall beats standing on top of it.
            long d = dx * dx + 4 * dy * dy + dz * dz;
            // Ties go to the lowest packed value, so the result doesn't depend on set order.
            if (d < bestDist || (d == bestDist && p < best)) {
                bestDist = d;
                best = p;
            }
        }
        return bestDist == Long.MAX_VALUE ? Optional.empty() : Optional.of(best);
    }
}
