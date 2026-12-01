package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.BakehouseBlock;
import dev.concord.block.OvenBlock;
import dev.concord.block.QuernBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Bakehouses: a controller in an enclosed room, whose working space holds its stations. A Quern
 * mills wheat into flour and an Oven bakes flour into bread; each station is one baker's place,
 * and more of them make more. Stations count inside the working space or lining it, like a
 * Stockpile's containers. The building stores nothing: what's in it is in its bakers' hands.
 */
public final class Bakehouses {
    private Bakehouses() {
    }

    /** A bakehouse's stations, each kind in a fixed order. */
    public record Stations(List<BlockPos> querns, List<BlockPos> ovens) {
        public int count() {
            return querns.size() + ovens.size();
        }
    }

    public static boolean isBakehouse(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof BakehouseBlock;
    }

    /** Why a bakehouse can't be used right now, as a translation key, or empty if it can. */
    public static Optional<String> problem(ServerLevel level, BlockPos controller) {
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) return Optional.of("concord.bakehouse.broken");
        if (ConcordData.get(level.getServer()).marks(SettlementService.dimensionId(level), controller).isEmpty()) {
            return Optional.of("concord.bakehouse.no_space");
        }
        return Optional.empty();
    }

    /** The bakehouse's working space and the blocks lining it (where its stations go); empty if it can't be used. */
    public static Set<Long> reach(ServerLevel level, BlockPos controller) {
        if (problem(level, controller).isPresent()) return Set.of();
        ConcordData data = ConcordData.get(level.getServer());
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(SettlementService.dimensionId(level), controller));
        Set<Long> out = new HashSet<>(working);
        out.addAll(RoomBoxes.lining(working));
        return out;
    }

    public static Stations stations(ServerLevel level, BlockPos controller) {
        List<BlockPos> querns = new ArrayList<>(), ovens = new ArrayList<>();
        for (long p : reach(level, controller)) {
            BlockPos pos = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
            Block b = level.getBlockState(pos).getBlock();
            if (b instanceof QuernBlock) querns.add(pos);
            else if (b instanceof OvenBlock) ovens.add(pos);
        }
        querns.sort(Comparator.comparingLong(BlockPos::asLong));
        ovens.sort(Comparator.comparingLong(BlockPos::asLong));
        return new Stations(querns, ovens);
    }

    /** A settlement's bakehouse controllers, in a set order. */
    public static List<BlockPos> bakehousesOf(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (!isBakehouse(level, c)) continue;
            if (data.claimOwner(dim, ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isPresent()) out.add(c.immutable());
        }
        out.sort(Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** The bakehouse whose working space holds (or is lined by) pos, in the settlement that owns the ground; or empty. */
    public static Optional<BlockPos> of(ServerLevel level, ConcordData data, BlockPos pos) {
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty()) return Optional.empty();
        long packed = RoomScanner.pack(pos.getX(), pos.getY(), pos.getZ());
        for (BlockPos c : bakehousesOf(level, data, s.get())) {
            if (reach(level, c).contains(packed)) return Optional.of(c);
        }
        return Optional.empty();
    }
}
