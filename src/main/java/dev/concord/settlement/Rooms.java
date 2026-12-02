package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.ControllerBlock;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Controllers sharing a room (the owner's design): a stop at another controller in the room a
 * worker's own structure stands in is done in place, with no walk, while the worker is inside it
 * (a body) or at all (without one, whose walk would cost nothing). Room cells are kept a few
 * seconds per controller, so asking on every step doesn't flood-fill every time.
 */
public final class Rooms {
    private static final long FRESH = 100;

    private record Key(String dim, long pos) {
    }

    private record Entry(Set<Long> cells, long at) {
    }

    private static final Map<Key, Entry> CACHE = new HashMap<>();

    private Rooms() {
    }

    /** The open cells of a controller's room, or none when it isn't enclosed. */
    public static Set<Long> of(ServerLevel level, BlockPos controller) {
        Key k = new Key(SettlementService.dimensionId(level), controller.asLong());
        long now = level.getGameTime();
        Entry e = CACHE.get(k);
        if (e == null || Math.abs(now - e.at()) > FRESH) {
            RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
            e = new Entry(room.ok() ? room.cells() : Set.of(), now);
            CACHE.put(k, e);
        }
        return e.cells();
    }

    /** Whether another controller opens onto a controller's room. */
    public static boolean shared(ServerLevel level, BlockPos own, BlockPos other) {
        Set<Long> cells = of(level, own);
        if (cells.isEmpty()) return false;
        for (Direction d : Direction.values()) {
            BlockPos n = other.relative(d);
            if (cells.contains(RoomScanner.pack(n.getX(), n.getY(), n.getZ()))) return true;
        }
        return false;
    }

    /**
     * Whether a worker of own's goes to target in place: it's another controller in the same room,
     * and at (where a body stands; null without one) is inside that room.
     */
    public static boolean inPlace(ServerLevel level, BlockPos own, Access.Destination target, BlockPos at) {
        if (own == null || target == null || target.key().equals(own)) return false;
        if (!(level.getBlockState(target.key()).getBlock() instanceof ControllerBlock)) return false;
        if (!shared(level, own, target.key())) return false;
        return at == null || of(level, own).contains(RoomScanner.pack(at.getX(), at.getY(), at.getZ()));
    }

    public static void clear() {
        CACHE.clear();
    }
}
