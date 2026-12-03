package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import dev.concord.sim.process.Recipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Workshops: machine rooms. A workshop's stations are every machine in its working space or lining
 * it, a machine being any block some recipe runs on. Its processes, its graph and its workers come
 * in the next stages; for now it knows its machines.
 */
public final class Workshops {
    private Workshops() {
    }

    /** Whether a block is a machine: some recipe runs on it. */
    public static boolean isMachine(Block b) {
        String id = BuiltInRegistries.BLOCK.getKey(b).toString();
        for (Recipe r : Processes.all()) if (r.machine().equals(id)) return true;
        return false;
    }

    /** The machines of the workshop at pos: in its working space or lining it. */
    public static List<BlockPos> machines(ServerLevel level, BlockPos controller) {
        ConcordData data = ConcordData.get(level.getServer());
        RoomScanner.Result room = RoomCheck.around(level, controller, dev.concord.ConcordConfig.MAX_ROOM_VOLUME.get());
        List<BlockPos> out = new ArrayList<>();
        if (!room.ok()) return out;
        var space = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(SettlementService.dimensionId(level), controller));
        java.util.Set<Long> look = new java.util.HashSet<>(space);
        look.addAll(RoomBoxes.lining(space));
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (long c : look) {
            p.set(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
            if (isMachine(level.getBlockState(p).getBlock())) out.add(p.immutable());
        }
        out.sort(java.util.Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** One chat line: its machines by kind, or that it has none. */
    public static Component summary(ServerLevel level, BlockPos controller) {
        Map<String, Integer> kinds = new TreeMap<>();
        for (BlockPos p : machines(level, controller)) kinds.merge(level.getBlockState(p).getBlock().getName().getString(), 1, Integer::sum);
        if (kinds.isEmpty()) return Component.translatable("concord.workshop.empty");
        MutableComponent out = Component.translatable("concord.workshop.machines");
        boolean first = true;
        for (Map.Entry<String, Integer> e : kinds.entrySet()) {
            out.append(first ? " " : ", ").append(e.getValue() + " × " + e.getKey());
            first = false;
        }
        return out;
    }
}
