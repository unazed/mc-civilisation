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
 * Accessories: blocks that work as part of a controller of one kind. The Workbench belongs to the
 * Town Hall, the Quern and Oven to a Bakehouse, the Granary to a Stockpile, the Study Desk to a
 * Library. Several controllers may share a
 * room (the owner's call): the room only has to be enclosed, and each controller's marked working
 * space says which accessories are its own. A working space never holds an accessory of another
 * kind (placing one there is refused, and so is marking over one). The Town Hall's room is its
 * own: no other controller may share it.
 */
public final class Accessories {
    private Accessories() {
    }

    /** The kinds of controller accessories belong to. NONE: an accessory of no controller (none so far). */
    public enum Home { HALL, BAKEHOUSE, STOCKPILE, LIBRARY, NONE }

    /** The controller kind an accessory belongs to, or null for a block that isn't an accessory. */
    public static Home homeOf(net.minecraft.world.level.block.Block b) {
        if (b instanceof dev.concord.block.WorkbenchBlock) return Home.HALL;
        if (b instanceof dev.concord.block.QuernBlock || b instanceof dev.concord.block.OvenBlock) return Home.BAKEHOUSE;
        if (b instanceof dev.concord.block.GranaryBlock) return Home.STOCKPILE;
        if (b instanceof dev.concord.block.StudyDeskBlock) return Home.LIBRARY;
        return null;
    }

    /** The accessories a controller takes, or null for one that takes none (a House, a Farm, a Mine). */
    public static Home kindOf(net.minecraft.world.level.block.Block controller) {
        if (controller instanceof dev.concord.block.TownHallBlock) return Home.HALL;
        if (controller instanceof dev.concord.block.BakehouseBlock) return Home.BAKEHOUSE;
        if (controller instanceof dev.concord.block.StockpileBlock) return Home.STOCKPILE;
        if (controller instanceof dev.concord.block.LibraryBlock) return Home.LIBRARY;
        return null;
    }

    /** Whether a block may stand in a controller's working space: anything but another kind's accessory. */
    public static boolean belongs(net.minecraft.world.level.block.Block block, net.minecraft.world.level.block.Block controller) {
        Home home = homeOf(block);
        return home == null || (home != Home.NONE && home == kindOf(controller));
    }

    /** How far from a block controllers are looked at for a working space holding it. */
    private static final int AREA_SEARCH = 64;

    /** The controller whose marked working space holds pos, if any (a Town Hall's included). */
    public static Optional<BlockPos> areaAt(ServerLevel level, ConcordData data, BlockPos pos) {
        String dim = SettlementService.dimensionId(level);
        for (BlockPos c : data.controllersIn(dim)) {
            if (c.distManhattan(pos) > AREA_SEARCH * 3) continue;
            for (dev.concord.room.Box b : data.marks(dim, c)) {
                if (b.contains(pos.getX(), pos.getY(), pos.getZ())) return Optional.of(c);
            }
        }
        return Optional.empty();
    }

    /**
     * Placing an accessory where it can't work: in another kind's working space. Answers with the
     * reason to tell the player (the accessory's name, the controller's), or empty when it's fine.
     */
    public static Optional<net.minecraft.network.chat.Component> refusal(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.Block placed) {
        if (homeOf(placed) == null) return Optional.empty();
        ConcordData data = ConcordData.get(level.getServer());
        Optional<BlockPos> c = areaAt(level, data, pos);
        if (c.isEmpty()) return Optional.empty();
        net.minecraft.world.level.block.Block controller = level.getBlockState(c.get()).getBlock();
        if (belongs(placed, controller)) return Optional.empty();
        return Optional.of(net.minecraft.network.chat.Component.translatable("concord.accessory.wrong_area",
                placed.getName(), controller.getName()));
    }

    /** Whether a room is a Town Hall's: one of a settlement's halls opens onto its cells. */
    public static boolean isHallRoom(ServerLevel level, ConcordData data, RoomScanner.Result room) {
        if (!room.ok()) return false;
        String dim = SettlementService.dimensionId(level);
        for (Settlement s : data.allSettlements()) {
            if (!s.dimension().equals(dim)) continue;
            BlockPos h = s.townHall();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos n = h.relative(d);
                if (room.cells().contains(RoomScanner.pack(n.getX(), n.getY(), n.getZ()))) return true;
            }
        }
        return false;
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
