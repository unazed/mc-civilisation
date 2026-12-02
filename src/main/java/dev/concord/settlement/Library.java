package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.LibraryBlock;
import dev.concord.block.StudyDeskBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A Library: a controller in an enclosed room (which it may share, but not with the Town Hall)
 * whose working space holds its Study Desks. Bookshelves in that space or lining it make every
 * scholar there quicker, PER_SHELF each up to MAX_BONUS (placeholders). What's in it is kept 5 s.
 */
public final class Library {
    public static final double PER_SHELF = 0.05, MAX_BONUS = 0.5;
    private static final long FRESH = 100;

    /** Its desks (in its working space) and bookshelves (in it or lining it). */
    public record Contents(Set<Long> working, List<BlockPos> desks, int shelves) {
        public static final Contents NONE = new Contents(Set.of(), List.of(), 0);

        /** How much quicker its scholars are. */
        public double bonus() {
            return Math.min(MAX_BONUS, PER_SHELF * shelves);
        }
    }

    private record Key(String dim, long pos) {
    }

    private record Entry(Contents contents, long at) {
    }

    private static final Map<Key, Entry> CACHE = new HashMap<>();

    private Library() {
    }

    public static boolean isLibrary(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof LibraryBlock;
    }

    /** Why a library can't be used right now, as a translation key, or empty if it can. */
    public static Optional<String> problem(ServerLevel level, BlockPos controller) {
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) return Optional.of("concord.library.broken");
        ConcordData data = ConcordData.get(level.getServer());
        if (Accessories.isHallRoom(level, data, room)) return Optional.of("concord.structure.in_hall");
        if (data.marks(SettlementService.dimensionId(level), controller).isEmpty()) return Optional.of("concord.library.no_space");
        return Optional.empty();
    }

    public static Contents contents(ServerLevel level, BlockPos controller) {
        Key k = new Key(SettlementService.dimensionId(level), controller.asLong());
        long now = level.getGameTime();
        Entry e = CACHE.get(k);
        if (e == null || Math.abs(now - e.at()) > FRESH) {
            e = new Entry(scan(level, controller), now);
            CACHE.put(k, e);
        }
        return e.contents();
    }

    private static Contents scan(ServerLevel level, BlockPos controller) {
        if (!isLibrary(level, controller)) return Contents.NONE;
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        ConcordData data = ConcordData.get(level.getServer());
        if (!room.ok() || Accessories.isHallRoom(level, data, room)) return Contents.NONE;
        Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(SettlementService.dimensionId(level), controller));
        if (working.isEmpty()) return Contents.NONE;
        Set<Long> around = new HashSet<>(working);
        around.addAll(RoomBoxes.lining(working));
        List<BlockPos> desks = new ArrayList<>();
        int shelves = 0;
        for (long p : around) {
            BlockPos pos = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof StudyDeskBlock && working.contains(p)) desks.add(pos);
            else if (state.is(Blocks.BOOKSHELF) || state.is(Blocks.CHISELED_BOOKSHELF)) shelves++;
        }
        desks.sort(java.util.Comparator.comparingLong(BlockPos::asLong));
        return new Contents(working, List.copyOf(desks), shelves);
    }

    /** A settlement's libraries. */
    public static List<BlockPos> of(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> out = new ArrayList<>();
        if (!s.dimension().equals(dim)) return out;
        for (BlockPos c : data.controllersIn(dim)) {
            if (!isLibrary(level, c)) continue;
            if (data.claimOwner(dim, ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isEmpty()) continue;
            out.add(c);
        }
        out.sort(java.util.Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** The library a desk works for, if any. */
    public static Optional<BlockPos> ofDesk(ServerLevel level, ConcordData data, BlockPos desk) {
        Optional<BlockPos> area = Accessories.areaAt(level, data, desk);
        if (area.isEmpty() || !isLibrary(level, area.get())) return Optional.empty();
        return contents(level, area.get()).desks().contains(desk) ? area : Optional.empty();
    }

    /** A scholar's rate at a desk is multiplied by this: 1 + its library's bonus. */
    public static double factor(ServerLevel level, BlockPos desk) {
        Optional<BlockPos> lib = ofDesk(level, ConcordData.get(level.getServer()), desk);
        return 1 + lib.map(c -> contents(level, c).bonus()).orElse(0.0);
    }

    public static void clear() {
        CACHE.clear();
    }
}
