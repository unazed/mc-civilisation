package dev.concord.settlement;

import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload.LinkView;
import dev.concord.network.LinkPayload;
import dev.concord.sim.Techs;
import dev.concord.sim.logistics.Distribution;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Which stockpiles each structure uses. Until the chief says otherwise a settlement's stockpiles
 * act as one: every structure takes from all of them, and a farm's workers carry its harvest to
 * the one nearest by path (any other if that's full). With Logistics researched, a structure can
 * be given its own lists: the stockpiles it takes from, and for a farm those it delivers to, in
 * order. The Town Hall's list covers meals, wages, the Workbench and research samples; a farm's
 * covers its seed. Only working stockpiles in the same settlement count.
 *
 * <p>With Logistics researched a farm also supplies itself: a harvest is resown out of the
 * farmer's hands, and a haul leaves them the seed the farm's empty plots are waiting for. What's
 * left is shared out over the stockpiles the farm delivers to (see {@link #round}).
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

    /** Whether farms here keep their own seed before sending anything on. */
    public static boolean selfSupplies(ConcordData data, Settlement s) {
        return unlocked(data, s);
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

    /** One stop of a haul: the stockpile, where to stand by it, and what to put in. */
    public record Stop(BlockPos store, Access.Destination at, Map<Item, Integer> goods) {
    }

    /**
     * A haul: its stops in order, what nothing would take, and whether that's for want of room
     * (every stockpile it could go to was looked at) rather than a stockpile nobody can get to.
     */
    public record Round(List<Stop> stops, Map<Item, Integer> spare, boolean full) {
    }

    private static final String SELF = "self";

    /** The stockpiles a load can go to, in the order they're tried: the farm's list, else the nearest by path, then the others by distance. */
    private static List<BlockPos> deliveryOrder(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos from) {
        List<BlockPos> listed = farm == null ? null : deliveries(level, data, s, farm);
        if (listed != null) return listed;
        BlockPos origin = farm == null ? from : farm;
        List<BlockPos> out = new ArrayList<>(stores(level, data, s));
        out.sort(Comparator.comparingDouble(c -> c.distSqr(origin)));
        BlockPos nearest = farm == null ? null : Walking.nearestStockpile(level, data, s, farm);
        if (nearest != null && out.remove(nearest)) out.add(0, nearest);
        return out;
    }

    /**
     * Plans a farmer's haul of what they carry: every good shared out by the rule cascade
     * (Distribution), the farm itself first where farms supply themselves, then the stockpiles in
     * order, each taking what it has room for and passing the rest on. done are stockpiles this
     * haul has already been to; blocked ones couldn't be walked to. farm may be null (no farm now).
     */
    public static Round round(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos from, List<ItemStack> load,
                              Set<BlockPos> done, Set<BlockPos> blocked) {
        Map<String, Long> goods = new LinkedHashMap<>();
        Map<String, ItemStack> kinds = new HashMap<>();
        for (ItemStack it : load) {
            if (it.isEmpty()) continue;
            String id = Planting.id(it.getItem());
            goods.merge(id, (long) it.getCount(), Long::sum);
            kinds.putIfAbsent(id, it.copyWithCount(1));
        }
        List<BlockPos> order = deliveryOrder(level, data, s, farm, from);
        Map<String, Stockpile> open = new LinkedHashMap<>();
        Map<String, Stop> places = new HashMap<>();
        boolean unseen = false;
        List<Distribution.Rule> rules = new ArrayList<>();
        Map<String, Long> wanted = Map.of();
        if (farm != null && selfSupplies(data, s)) {
            wanted = Planting.wanted(level, data, farm, Planting.seedsIn(load).keySet());
            rules.add(new Distribution.Rule(SELF, Distribution.Kind.MAX, 0));
        }
        for (BlockPos c : order) {
            if (done.contains(c)) continue;
            Access.Destination at = blocked.contains(c) ? null : Jobs.stockpileDestination(level, data, s, c);
            Optional<Stockpile> sp = at == null ? Optional.empty() : Stockpile.open(level, c);
            if (sp.isEmpty()) {
                unseen = true;
                continue;
            }
            String id = String.valueOf(c.asLong());
            open.put(id, sp.get());
            places.put(id, new Stop(c, at, new LinkedHashMap<>()));
            rules.add(new Distribution.Rule(id, Distribution.Kind.REST, 0));
        }
        Map<String, Long> keep = wanted;
        Distribution.Plan plan = Distribution.plan(goods, good -> rules, (to, good) -> {
            if (to.equals(SELF)) {
                long n = keep.getOrDefault(good, 0L);
                return new Distribution.Taker(n, n);
            }
            long room = room(open.get(to), kinds.get(good));
            return new Distribution.Taker(room, room);
        }, good -> new Distribution.Tally(), SELF);
        List<Stop> stops = new ArrayList<>();
        for (Distribution.Stop st : plan.stops()) {
            Stop stop = places.get(st.to());
            st.goods().forEach((good, n) -> stop.goods().put(kinds.get(good).getItem(), (int) Math.min(Integer.MAX_VALUE, n)));
            stops.add(stop);
        }
        Map<Item, Integer> spare = new LinkedHashMap<>();
        plan.left().forEach((good, n) -> spare.put(kinds.get(good).getItem(), (int) Math.min(Integer.MAX_VALUE, n)));
        return new Round(stops, spare, !order.isEmpty() && !unseen);
    }

    /** Room a stockpile has for an item: in the containers holding it, and in its free ones. */
    private static long room(Stockpile sp, ItemStack item) {
        long n = sp.spare(item);
        for (Stockpile.Slot slot : sp.freeSlots()) n += slot.capacity(item);
        return n;
    }

    /**
     * Puts a stop's goods into its stockpile out of the farmer's hands. What doesn't fit after all
     * stays with them: how much that was.
     */
    public static int unload(ServerLevel level, dev.concord.entity.ConcordVillager carrier, Stop stop) {
        Optional<Stockpile> sp = Stockpile.open(level, stop.store());
        int back = 0;
        for (Map.Entry<Item, Integer> e : stop.goods().entrySet()) {
            if (sp.isEmpty()) {
                back += e.getValue();
                continue;
            }
            for (ItemStack part : carrier.uncarry(e.getKey(), e.getValue())) {
                ItemStack left = sp.get().insert(part);
                back += left.getCount();
                if (!left.isEmpty()) carrier.carry(List.of(left));
            }
        }
        return back;
    }

    /** Throws away what a haul found no room for anywhere. */
    public static void discard(Settlement s, dev.concord.entity.ConcordVillager carrier, Map<Item, Integer> spare) {
        spare.forEach((item, n) -> {
            for (ItemStack part : carrier.uncarry(item, n)) Economy.gone(s, part, part.getCount());
        });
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
