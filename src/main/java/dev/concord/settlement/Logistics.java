package dev.concord.settlement;

import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload.LinkView;
import dev.concord.network.LinkPayload;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Which stockpiles each structure uses. Until the chief says otherwise a settlement's stockpiles
 * act as one: every structure takes from all of them, and a farm's workers carry its harvest to
 * the one nearest by path (any other if that's full). With Logistics researched, a structure can
 * be given its own lists: the stockpiles it takes from, and for a farm those it delivers to, in
 * order. The Town Hall's list covers meals, wages, the Workbench and research samples; a farm's
 * covers its seed. Only working stockpiles in the same settlement count.
 */
public final class Logistics {
    private static final long FRESH = 100;

    private record Known(List<LinkView> links, long at) {
    }

    private static final Map<UUID, Known> VIEWS = new HashMap<>();

    private Logistics() {
    }

    public static boolean unlocked(ConcordData data, Settlement s) {
        return data.colony(s.colonyId()).map(c -> c.research().done().contains(Techs.LOGISTICS.id())).orElse(false);
    }

    private static boolean storeOf(ServerLevel level, ConcordData data, Settlement s, String dim, BlockPos c) {
        return level.isLoaded(c) && level.getBlockState(c).getBlock() instanceof StockpileBlock
                && data.claimOwner(dim, ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isPresent();
    }

    /** The settlement's working stockpiles' controllers, in a set order. */
    public static List<BlockPos> stores(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (storeOf(level, data, s, dim, c) && Stockpile.open(level, c).isPresent()) out.add(c.immutable());
        }
        out.sort(Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** A structure's own list for one side, cut down to stockpiles that still work here; null while it has none. */
    private static List<BlockPos> listed(ServerLevel level, ConcordData data, Settlement s, BlockPos structure, int side) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> list = data.links(dim, structure, side);
        if (list == null) return null;
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : list) {
            if (storeOf(level, data, s, dim, c) && Stockpile.open(level, c).isPresent()) out.add(c);
        }
        return out;
    }

    /** Whether a structure takes from every stockpile (it has no list of its own). */
    public static boolean pooled(ServerLevel level, ConcordData data, BlockPos structure) {
        return data.links(SettlementService.dimensionId(level), structure, ConcordData.LINK_FROM) == null;
    }

    /** The stockpiles a structure takes from: those on its list, in its order, else all of the settlement's. */
    public static List<Stockpile> sources(ServerLevel level, ConcordData data, Settlement s, BlockPos structure) {
        List<BlockPos> list = listed(level, data, s, structure, ConcordData.LINK_FROM);
        if (list == null) return Meals.stockpiles(level, data, s);
        List<Stockpile> out = new ArrayList<>();
        for (BlockPos c : list) Stockpile.open(level, c).ifPresent(out::add);
        return out;
    }

    /** The stockpiles a farm delivers to, in order; null while it has no list (then the nearest by path, or any). */
    public static List<BlockPos> deliveries(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        return listed(level, data, s, farm, ConcordData.LINK_TO);
    }

    /** Where a farm's harvest can be put: the stockpiles it delivers to, in order, else all of the settlement's. */
    public static List<Stockpile> deliveryStores(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        List<BlockPos> list = deliveries(level, data, s, farm);
        if (list == null) return Meals.stockpiles(level, data, s);
        List<Stockpile> out = new ArrayList<>();
        for (BlockPos c : list) Stockpile.open(level, c).ifPresent(out::add);
        return out;
    }

    /** The stockpile a farm with no list delivers to: the nearest by path, else the nearest its workers can stand by. */
    private static BlockPos nearest(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        BlockPos nearest = Walking.nearestStockpile(level, data, s, farm);
        if (nearest != null) return nearest;
        Access.Destination d = Jobs.nearestStockpile(level, data, s, farm);
        return d == null ? null : d.key();
    }

    /** A settlement's links for the logistics page, worked out at most every five seconds. */
    public static List<LinkView> view(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        Known k = VIEWS.get(s.id());
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.links();
        List<BlockPos> stores = stores(level, data, s);
        List<LinkView> out = new ArrayList<>();
        List<BlockPos> hall = listed(level, data, s, s.townHall(), ConcordData.LINK_FROM);
        for (BlockPos store : hall == null ? stores : hall) out.add(new LinkView(store, s.townHall(), false, Double.NaN));
        for (BlockPos farm : Farms.farmsOf(level, data, s)) {
            List<BlockPos> to = deliveries(level, data, s, farm);
            if (to == null) {
                BlockPos nearest = nearest(level, data, s, farm);
                to = nearest == null ? List.of() : List.of(nearest);
            }
            BlockPos at = Walking.standNear(level, farm);
            for (BlockPos store : to) out.add(new LinkView(farm, store, true, Walking.length(level, at, store)));
            List<BlockPos> from = listed(level, data, s, farm, ConcordData.LINK_FROM);
            for (BlockPos store : from == null ? stores : from) out.add(new LinkView(store, farm, false, Double.NaN));
        }
        VIEWS.put(s.id(), new Known(List.copyOf(out), now));
        return out;
    }

    /**
     * A link drawn or removed on the logistics page. The first change to a side of a structure
     * turns what it was doing anyway into its list, so removing one link leaves the others.
     */
    public static void act(ServerPlayer player, LinkPayload p) {
        if (!(player.level() instanceof ServerLevel level) || !level.isLoaded(p.structure()) || !level.isLoaded(p.stockpile())) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(p.structure()));
        if (owner.isEmpty() || !SettlementService.canBuild(player, data, owner.get()) || !unlocked(data, owner.get())) return;
        Settlement s = owner.get();
        boolean farm = Farms.isFarm(level, p.structure());
        if (!farm && !p.structure().equals(s.townHall())) return;
        if (!storeOf(level, data, s, dim, p.stockpile())) return;
        boolean deliver = p.action().equals("deliver") || p.action().equals("undeliver");
        boolean add = p.action().equals("deliver") || p.action().equals("draw");
        if (!add && !p.action().equals("undeliver") && !p.action().equals("undraw")) return;
        if (deliver && !farm) return;
        int side = deliver ? ConcordData.LINK_TO : ConcordData.LINK_FROM;
        List<BlockPos> list = data.links(dim, p.structure(), side);
        if (list == null) {
            list = new ArrayList<>();
            if (deliver) {
                BlockPos nearest = nearest(level, data, s, p.structure());
                if (nearest != null) list.add(nearest);
            } else {
                list.addAll(stores(level, data, s));
            }
        }
        list.remove(p.stockpile());
        if (add) list.add(p.stockpile().immutable());
        data.setLinks(dim, p.structure(), side, list);
        VIEWS.remove(s.id());
        Economy.forgetPantry(s);
    }
}
