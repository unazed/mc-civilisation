package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.structure.StructureKind;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A settlement's structures of one kind: the one way to list them. A structure is its
 * settlement's while its controller is loaded, is that kind's (asked of the kind, not the block
 * class) and stands on the settlement's claim. Only controllers with a marked working space are
 * known ({@link ConcordData#controllersIn}). Whether one works is the kind's own question:
 * stockpiles have {@link Stockpile#places}.
 */
public final class Structures {
    private Structures() {
    }

    /** The settlement's controllers of a kind, in position order (BlockPos.asLong). */
    public static List<BlockPos> of(ServerLevel level, ConcordData data, Settlement s, StructureKind kind) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) if (isOf(level, data, s, c, kind)) out.add(c.immutable());
        out.sort(Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** Whether the controller at c is one of the settlement's of this kind. */
    public static boolean isOf(ServerLevel level, ConcordData data, Settlement s, BlockPos c, StructureKind kind) {
        if (StructureKinds.at(level, c) != kind) return false;
        return data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isPresent();
    }
}
