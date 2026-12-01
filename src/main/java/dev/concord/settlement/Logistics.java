package dev.concord.settlement;

import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload.LinkView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The links between a settlement's structures, for the logistics page. For now they're what the
 * game does anyway: a farm's workers carry its harvest to the stockpile nearest by path (a link
 * without a length is one whose path couldn't be measured), a farm sows from every stockpile, and
 * meals, wages and the Workbench draw on every stockpile.
 */
public final class Logistics {
    private static final long FRESH = 100;

    private record Known(List<LinkView> links, long at) {
    }

    private static final Map<UUID, Known> VIEWS = new HashMap<>();

    private Logistics() {
    }

    /** A settlement's links, worked out at most every five seconds. */
    public static List<LinkView> view(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        Known k = VIEWS.get(s.id());
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.links();
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> stores = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c) || !(level.getBlockState(c).getBlock() instanceof StockpileBlock)) continue;
            if (data.claimOwner(dim, ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isEmpty()) continue;
            if (Stockpile.open(level, c).isPresent()) stores.add(c.immutable());
        }
        stores.sort(Comparator.comparingLong(BlockPos::asLong));
        List<LinkView> out = new ArrayList<>();
        for (BlockPos store : stores) out.add(new LinkView(store, s.townHall(), false, Double.NaN));
        for (BlockPos farm : Farms.farmsOf(level, data, s)) {
            // As farmers choose: the stockpile nearest by path, else (no path measured) the nearest one they can stand by.
            BlockPos nearest = Walking.stockpileFor(level, data, s, farm);
            double blocks = nearest == null ? Double.NaN : Walking.length(level, Walking.standNear(level, farm), nearest);
            if (nearest == null) {
                Access.Destination d = Jobs.nearestStockpile(level, data, s, farm);
                if (d != null) nearest = d.key();
            }
            if (nearest != null) out.add(new LinkView(farm, nearest, true, blocks));
            for (BlockPos store : stores) out.add(new LinkView(store, farm, false, Double.NaN));
        }
        VIEWS.put(s.id(), new Known(List.copyOf(out), now));
        return out;
    }
}
