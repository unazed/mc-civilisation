package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.Optional;
import java.util.Set;

/**
 * Town Hall accessories (the Study Desk, the Workbench): blocks that only work inside a Town
 * Hall's working boundary. They're furniture, so they're part of that space. Stockpile
 * accessories (the Granary) work inside a Stockpile's working space or lining it, like its containers.
 */
public final class Accessories {
    private Accessories() {
    }

    /** The settlement whose Town Hall working boundary holds pos, if any. */
    public static Optional<Settlement> hallOf(ServerLevel level, ConcordData data, BlockPos pos) {
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty() || !level.isLoaded(s.get().townHall())) return Optional.empty();
        Set<Long> working = hallWorking(level, data, s.get());
        return working.contains(RoomScanner.pack(pos.getX(), pos.getY(), pos.getZ())) ? s : Optional.empty();
    }

    /** The Town Hall's working space (room plus furniture, inside its saved boxes); empty if it's broken. */
    public static Set<Long> hallWorking(ServerLevel level, ConcordData data, Settlement s) {
        RoomScanner.Result room = RoomCheck.around(level, s.townHall(), ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) return Set.of();
        return RoomBoxes.clip(RoomCheck.space(level, room), data.marks(SettlementService.dimensionId(level), s.townHall()));
    }

    /** The settlement whose Stockpile has pos in (or lining) its working space, if any. */
    public static Optional<Settlement> stockpileOf(ServerLevel level, ConcordData data, BlockPos pos) {
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty()) return Optional.empty();
        long packed = RoomScanner.pack(pos.getX(), pos.getY(), pos.getZ());
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c) || !(level.getBlockState(c).getBlock() instanceof dev.concord.block.StockpileBlock)) continue;
            Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(c));
            if (owner.isEmpty() || !owner.get().id().equals(s.get().id())) continue;
            if (Stockpile.reach(level, c).contains(packed)) return s;
        }
        return Optional.empty();
    }
}
