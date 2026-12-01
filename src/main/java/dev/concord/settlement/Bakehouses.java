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

import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.network.StockpileViewPayload;
import dev.concord.sim.Baking;
import dev.concord.sim.Techs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Bakehouses: a controller in an enclosed room, whose working space holds its stations. A Quern
 * mills wheat into flour and an Oven bakes flour into bread; they count inside the working space
 * or lining it, like a Stockpile's containers. The stations hold what's being worked (their block
 * entities); the building itself stores nothing more.
 *
 * <p>A baker in the world (entity.BakeWorkGoal) fetches wheat and fuel from the stockpiles the
 * bakehouse takes from, puts the wheat in a quern and mills it stood there, moves the share of
 * the flour its rules keep (Logistics) to an oven, which bakes by itself, and carries the rest of
 * the flour and the bread to the stockpiles its rules send them to. One baker a quern, and one
 * more for the ovens together; whoever's free loads, fuels and carries. For bakers without a body
 * the work is done by the pass, a batch at a time (sim.Baking) straight from stockpile to
 * stockpile, as time saved up until there's enough for a whole batch.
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

    public static final String BAKER = "baker", WHEAT = "minecraft:wheat", FLOUR = "concord:flour", BREAD = "minecraft:bread";

    /** What a bakehouse burns until its chief chooses. */
    private static final Set<String> STANDARD_FUELS = Set.of("minecraft:coal", "minecraft:charcoal");

    private record Known(Stations stations, long at) {
    }

    private static final Map<String, Known> STATIONS = new HashMap<>();
    private static final long FRESH = 100;

    /** A bakehouse's stations: looked for at most every five seconds (it takes a scan of the room). */
    public static Stations stations(ServerLevel level, BlockPos controller) {
        String key = SettlementService.dimensionId(level) + "@" + controller.asLong();
        long now = level.getGameTime();
        Known k = STATIONS.get(key);
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.stations();
        Stations st = scan(level, controller);
        STATIONS.put(key, new Known(st, now));
        return st;
    }

    /** Bakers a bakehouse could use: one a quern, and one for its ovens together (they bake by themselves). */
    public static int wanted(ServerLevel level, BlockPos controller) {
        Stations st = stations(level, controller);
        return st.querns().size() + (st.ovens().isEmpty() ? 0 : 1);
    }

    /** A station was placed or broken: every bakehouse looks for its stations again. */
    public static void changed() {
        STATIONS.clear();
    }

    /** The bakehouse a quern or oven at pos is a station of, or empty: then it's nobody's but its user's. */
    public static Optional<BlockPos> stationOf(ServerLevel level, ConcordData data, BlockPos pos) {
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(pos));
        if (s.isEmpty()) return Optional.empty();
        for (BlockPos c : bakehousesOf(level, data, s.get())) {
            Stations st = stations(level, c);
            if (st.querns().contains(pos) || st.ovens().contains(pos)) return Optional.of(c);
        }
        return Optional.empty();
    }

    public static dev.concord.block.QuernBlockEntity quern(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof dev.concord.block.QuernBlockEntity q ? q : null;
    }

    public static dev.concord.block.OvenBlockEntity oven(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof dev.concord.block.OvenBlockEntity o ? o : null;
    }

    /** What a settlement's bakehouses hold in their querns and ovens, by item id. */
    public static Map<String, Long> inside(ServerLevel level, ConcordData data, Settlement s) {
        Map<String, Long> out = new HashMap<>();
        for (BlockPos c : bakehousesOf(level, data, s)) {
            Stations st = stations(level, c);
            List<BlockPos> all = new ArrayList<>(st.querns());
            all.addAll(st.ovens());
            for (BlockPos p : all) {
                if (!(level.getBlockEntity(p) instanceof dev.concord.block.MachineBlockEntity m)) continue;
                for (ItemStack it : m.contents()) if (!it.isEmpty()) out.merge(Planting.id(it.getItem()), (long) it.getCount(), Long::sum);
            }
        }
        return out;
    }

    private static Stations scan(ServerLevel level, BlockPos controller) {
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

    // ---- the work ----

    /** Work time a bakehouse's bakers have saved up towards their next batch (ticks). */
    private static final Map<BlockPos, Double> SAVED = new HashMap<>();

    private static int carry() {
        return ConcordConfig.FARM_CARRY.get();
    }

    private static long count(List<Stockpile> stores, Item item) {
        long n = 0;
        for (Stockpile sp : stores) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) if (e.item().is(item)) n += e.count();
        }
        return n;
    }

    /** Takes up to n of an item out of the stockpiles (a draw for use); how many came out. */
    private static long take(ServerLevel level, Settlement s, List<Stockpile> stores, Item item, long n) {
        long got = 0;
        for (Stockpile sp : stores) {
            if (got >= n) break;
            ItemStack out = sp.extract(new ItemStack(item), (int) Math.min(Integer.MAX_VALUE, n - got));
            if (out.isEmpty()) continue;
            got += out.getCount();
            Economy.drew(level.getServer(), s, out, out.getCount(), dev.concord.data.EconomyData.USE);
        }
        return got;
    }

    /** The fuels a bakehouse may burn (item ids): its chief's choice, else coal and charcoal. */
    public static Set<String> fuels(ServerLevel level, ConcordData data, BlockPos controller) {
        Set<String> chosen = data.fuels(SettlementService.dimensionId(level), controller);
        return chosen == null ? STANDARD_FUELS : chosen;
    }

    /** What an item burns for in a furnace (ticks), or 0: not a fuel, or one that leaves something behind (a lava bucket). */
    public static int burn(Item item) {
        ItemStack one = new ItemStack(item);
        return one.hasCraftingRemainingItem() ? 0 : Math.max(0, one.getBurnTime(RecipeType.SMELTING));
    }

    /** The allowed fuel in the stockpiles a bakehouse draws fuel from. */
    private static List<Baking.Fuel> fuelIn(ServerLevel level, ConcordData data, Settlement s, BlockPos controller) {
        List<Baking.Fuel> out = new ArrayList<>();
        for (String id : fuels(level, data, controller)) {
            Item item = Planting.item(id);
            int burn = burn(item);
            long n = burn <= 0 ? 0 : count(Logistics.sources(level, data, s, controller, id), item);
            if (n > 0) out.add(new Baking.Fuel(id, burn, n));
        }
        return out;
    }

    private static void add(List<ItemStack> out, Item item, long n) {
        int max = new ItemStack(item).getMaxStackSize();
        for (; n > 0; n -= max) out.add(new ItemStack(item, (int) Math.min(n, max)));
    }

    /** A batch as planned from what's in the stockpiles right now: the batch, the fuel to take for it, and the heat already there. */
    private record Planned(Baking.Batch batch, List<Baking.Burnt> fuel, long heat) {
    }

    /** The batch a bakehouse would work now, or null: nothing to work, or the stockpiles would take none of what it makes. */
    private static Planned plan(ServerLevel level, ConcordData data, Settlement s, BlockPos controller, Stations st) {
        Baking.Rules r = Baking.STANDARD;
        List<Baking.Fuel> fuel = fuelIn(level, data, s, controller);
        long heat = data.heat(SettlementService.dimensionId(level), controller);
        long wheat = count(Logistics.sources(level, data, s, controller, WHEAT), Items.WHEAT);
        long flour = count(Logistics.sources(level, data, s, controller, FLOUR), Planting.item(FLOUR));
        Baking.Load load = Baking.load(carry(), wheat, flour, heat, fuel,
                !st.querns().isEmpty(), !st.ovens().isEmpty(), n -> Logistics.toBake(level, data, s, controller, n, !st.ovens().isEmpty()), r);
        Baking.Batch b = load.batch();
        if (b.empty()) return null;
        List<ItemStack> made = new ArrayList<>();
        add(made, Planting.item(FLOUR), b.flourOut());
        add(made, Planting.item(BREAD), b.loaves());
        if (!Logistics.takes(level, data, s, controller, made)) return null;
        return new Planned(b, load.fuel(), heat);
    }

    /**
     * Works one batch by the pass, if there's one to work and time for all of it: takes the wheat
     * (or flour) and whatever fuel the ovens' heat doesn't cover, and shares out the flour and
     * bread. The work it took, or -1 if nothing was done.
     */
    private static double batch(ServerLevel level, ConcordData data, Settlement s, BlockPos controller, Stations st, double ticks) {
        Planned p = plan(level, data, s, controller, st);
        if (p == null || ticks < p.batch().ticks()) return -1;
        Baking.Batch b = p.batch();
        Baking.Rules r = Baking.STANDARD;
        if (take(level, s, Logistics.sources(level, data, s, controller, WHEAT), Items.WHEAT, b.wheat()) < b.wheat()
                || take(level, s, Logistics.sources(level, data, s, controller, FLOUR), Planting.item(FLOUR), b.flourIn()) < b.flourIn()) {
            DebugLog.log(level.getServer(), "bakehouse", "A batch at " + controller.toShortString() + " came up short of what was counted");
        }
        long heat = p.heat();
        for (Baking.Burnt use : p.fuel()) {
            Item item = Planting.item(use.item());
            heat += take(level, s, Logistics.sources(level, data, s, controller, use.item()), item, use.count()) * burn(item);
        }
        data.setHeat(SettlementService.dimensionId(level), controller, heat - b.burn(r));
        List<ItemStack> made = new ArrayList<>();
        add(made, Planting.item(FLOUR), b.flourOut());
        add(made, Planting.item(BREAD), b.loaves());
        Logistics.deliver(level, data, s, controller, made);
        return b.ticks();
    }

    // ---- a baker in the world ----

    /** One stop of a fetch: a stockpile, where to stand by it, and what to take. */
    public record Fetch(BlockPos store, Access.Destination at, Map<Item, Integer> take) {
    }

    /**
     * A fetch: its stops, and the quern its wheat is for (held for the baker; null with no wheat).
     * With no stops, why (a baker's status: waiting_wheat, waiting_fuel, waiting_quern), or null.
     */
    public record Trip(List<Fetch> stops, BlockPos quern, String why) {
    }

    /** One of a bakehouse's stations, and where to stand by it. */
    public record Place(BlockPos pos, Access.Destination at) {
    }

    private record Space(Set<Long> working, long at) {
    }

    private static final Map<String, Space> SPACES = new HashMap<>();

    /** A bakehouse's working space: looked at at most every five seconds (it takes a scan of the room). */
    private static Set<Long> working(ServerLevel level, ConcordData data, BlockPos controller) {
        String dim = SettlementService.dimensionId(level);
        String key = dim + "@" + controller.asLong();
        long now = level.getGameTime();
        Space k = SPACES.get(key);
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.working();
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        Set<Long> working = room.ok() ? RoomBoxes.clip(RoomCheck.space(level, room), data.marks(dim, controller)) : Set.of();
        SPACES.put(key, new Space(working, now));
        return working;
    }

    /** Where to stand by one of a bakehouse's stations, inside its working space; null if it can't be stood by. */
    public static Access.Destination stand(ServerLevel level, ConcordData data, BlockPos controller, BlockPos station) {
        Set<Long> working = working(level, data, controller);
        return working.isEmpty() ? null : Access.destination(level, station, List.of(station), working);
    }

    /** Querns in use: who's at each, and until when the claim holds without being renewed. */
    private record Claim(java.util.UUID by, long until) {
    }

    private static final Map<String, Claim> CLAIMS = new HashMap<>();

    /** Whether another baker holds a quern. */
    private static boolean taken(ServerLevel level, BlockPos station, dev.concord.entity.ConcordVillager baker) {
        Claim c = CLAIMS.get(SettlementService.dimensionId(level) + "@" + station.asLong());
        return c != null && c.until() > level.getGameTime() && !c.by().equals(baker.getUUID());
    }

    /** Holds a quern for the baker working it, walking to it or fetching for it (10 s unless renewed); nothing if someone else has it. */
    public static void hold(ServerLevel level, BlockPos station, dev.concord.entity.ConcordVillager baker) {
        if (taken(level, station, baker)) return;
        CLAIMS.put(SettlementService.dimensionId(level) + "@" + station.asLong(), new Claim(baker.getUUID(), level.getGameTime() + 200));
    }

    private static List<BlockPos> nearestFirst(List<BlockPos> stations, dev.concord.entity.ConcordVillager baker) {
        List<BlockPos> order = new ArrayList<>(stations);
        order.sort(Comparator.comparingDouble(p -> p.distSqr(baker.blockPosition())));
        return order;
    }

    /** Whether the stockpiles a bakehouse's rules send a good to would take any of it now. */
    public static boolean sells(ServerLevel level, ConcordData data, Settlement s, BlockPos controller, Item good) {
        return Logistics.takes(level, data, s, controller, new ArrayList<>(List.of(new ItemStack(good))));
    }

    /**
     * The fuel a bakehouse's ovens are short of for the flour in them, past their heat and fuel:
     * in items of the longest-burning fuel it's allowed (none allowed: 0).
     */
    public static long fuelShort(ServerLevel level, ConcordData data, BlockPos controller) {
        List<Baking.Fire> fires = new ArrayList<>();
        for (BlockPos p : stations(level, controller).ovens()) {
            dev.concord.block.OvenBlockEntity o = oven(level, p);
            if (o != null) fires.add(o.asFire());
        }
        int best = 0;
        for (String id : fuels(level, data, controller)) best = Math.max(best, burn(Planting.item(id)));
        long need = Baking.shortfall(fires, 0, Baking.STANDARD);
        return best <= 0 ? 0 : (need + best - 1) / best;
    }

    /** Room a bakehouse's ovens have for flour, together. */
    public static int ovenRoom(ServerLevel level, Stations st) {
        int room = 0;
        for (BlockPos p : st.ovens()) {
            dev.concord.block.OvenBlockEntity o = oven(level, p);
            if (o != null) room += o.room(dev.concord.block.OvenBlockEntity.FLOUR, new ItemStack(Planting.item(FLOUR)));
        }
        return room;
    }

    /**
     * A quern for this baker, the nearest nobody else holds (and held for them from now). With
     * wheat in hand: one with room for it. Without: one that needs seeing to, with wheat in it to
     * mill or flour that can move on. Null if there's none; skipped ones are left out.
     */
    public static Place quernFor(ServerLevel level, ConcordData data, Settlement s, BlockPos controller,
                                 dev.concord.entity.ConcordVillager baker, boolean withWheat, Set<BlockPos> skipped) {
        Stations st = stations(level, controller);
        Boolean sells = null;
        for (BlockPos p : nearestFirst(st.querns(), baker)) {
            dev.concord.block.QuernBlockEntity q = skipped.contains(p) || taken(level, p, baker) ? null : quern(level, p);
            if (q == null) continue;
            boolean use;
            if (withWheat) {
                use = q.room(dev.concord.block.QuernBlockEntity.WHEAT, new ItemStack(Items.WHEAT)) > 0;
            } else {
                use = q.milling() || q.unsorted() > 0 || q.baking() > 0 && ovenRoom(level, st) > 0;
                if (!use && q.leaving() > 0) {
                    if (sells == null) sells = sells(level, data, s, controller, Planting.item(FLOUR));
                    use = sells;
                }
            }
            Access.Destination at = use ? stand(level, data, controller, p) : null;
            if (at == null) continue;
            hold(level, p, baker);
            return new Place(p, at);
        }
        return null;
    }

    /** Whether a fuel in hand can go into an oven: its fuel slot has room for it, or holds a weaker fuel while the oven runs short. */
    public static boolean fuels(dev.concord.block.OvenBlockEntity o, ItemStack fuel) {
        if (burn(fuel.getItem()) <= 0) return false;
        if (o.room(dev.concord.block.OvenBlockEntity.FUEL, fuel) > 0) return true;
        ItemStack in = o.stack(dev.concord.block.OvenBlockEntity.FUEL);
        return !in.isEmpty() && !in.is(fuel.getItem()) && burn(fuel.getItem()) > burn(in.getItem())
                && Baking.shortfall(List.of(o.asFire()), 0, Baking.STANDARD) > 0;
    }

    /**
     * An oven for what a baker holds: with flour for baking, the one with the most room for it;
     * else, with fuel, the one shortest of burn that takes it. Null if none would take anything.
     */
    public static Place ovenFor(ServerLevel level, ConcordData data, BlockPos controller, dev.concord.entity.ConcordVillager baker,
                                boolean flour, Set<BlockPos> skipped) {
        ItemStack one = new ItemStack(Planting.item(FLOUR));
        List<ItemStack> held = baker.carried();
        Place best = null;
        long most = 0;
        for (int pass = flour ? 0 : 1; pass < 2 && best == null; pass++) {
            for (BlockPos p : nearestFirst(stations(level, controller).ovens(), baker)) {
                dev.concord.block.OvenBlockEntity o = skipped.contains(p) ? null : oven(level, p);
                if (o == null) continue;
                long score;
                if (pass == 0) {
                    score = o.room(dev.concord.block.OvenBlockEntity.FLOUR, one);
                } else {
                    boolean takes = false;
                    for (ItemStack it : held) takes |= fuels(o, it);
                    score = takes ? 1 + Baking.shortfall(List.of(o.asFire()), 0, Baking.STANDARD) : 0;
                }
                if (score <= most) continue;
                Access.Destination at = stand(level, data, controller, p);
                if (at == null) continue;
                best = new Place(p, at);
                most = score;
            }
        }
        return best;
    }

    /** Bread an oven holds before someone makes the walk for it while it's still baking. */
    private static final int WORTH_FETCHING = 16;

    /**
     * An oven whose bread is worth going for: a fair pile, or all it's going to make for now. The
     * one with the most; null if there's none, or the stockpiles would take no bread.
     */
    public static Place ovenWithBread(ServerLevel level, ConcordData data, Settlement s, BlockPos controller, Set<BlockPos> skipped) {
        Place best = null;
        int most = 0;
        for (BlockPos p : stations(level, controller).ovens()) {
            dev.concord.block.OvenBlockEntity o = skipped.contains(p) ? null : oven(level, p);
            if (o == null) continue;
            int bread = o.count(dev.concord.block.OvenBlockEntity.BREAD);
            boolean done = o.count(dev.concord.block.OvenBlockEntity.FLOUR) < Baking.STANDARD.flourPerLoaf();
            if (bread <= most || bread < WORTH_FETCHING && !done) continue;
            Access.Destination at = stand(level, data, controller, p);
            if (at == null) continue;
            best = new Place(p, at);
            most = bread;
        }
        return best != null && sells(level, data, s, controller, Planting.item(BREAD)) ? best : null;
    }

    /**
     * What a baker with empty hands goes to the stockpiles for: wheat for a quern nobody's using
     * (as much as it and its flour have room for), and the fuel the ovens are short of for their
     * flour and this wheat's share to bake; all of it one load. Flour is bought in for the ovens
     * only while the bakehouse can't feed them itself: no quern holds wheat or flour for baking,
     * and there's no wheat for its querns to be had. Wheat and flour come only from the stockpiles
     * whose links give them. The stops are each stockpile the bakehouse takes from that holds some
     * of it and can be stood by, in order. Nothing to fetch: no stops.
     */
    public static Trip fetch(ServerLevel level, ConcordData data, Settlement s, BlockPos controller, dev.concord.entity.ConcordVillager baker,
                             Set<BlockPos> skipped) {
        Stations st = stations(level, controller);
        long wheatHad = count(Logistics.sources(level, data, s, controller, WHEAT), Items.WHEAT);
        boolean milling = false;
        for (BlockPos p : st.querns()) {
            dev.concord.block.QuernBlockEntity q = quern(level, p);
            if (q != null && (q.count(dev.concord.block.QuernBlockEntity.WHEAT) > 0 || q.baking() > 0)) milling = true;
        }
        BlockPos quern = null;
        long wheat = 0;
        for (BlockPos p : nearestFirst(st.querns(), baker)) {
            dev.concord.block.QuernBlockEntity q = skipped.contains(p) || taken(level, p, baker) ? null : quern(level, p);
            if (q == null || q.count(dev.concord.block.QuernBlockEntity.WHEAT) > 0 || stand(level, data, controller, p) == null) continue;
            long room = Math.min(q.room(dev.concord.block.QuernBlockEntity.WHEAT, new ItemStack(Items.WHEAT)),
                    dev.concord.block.MachineBlockEntity.HOLDS - q.count(dev.concord.block.QuernBlockEntity.FLOUR));
            if (room <= 0) continue;
            quern = p;
            wheat = Math.min(room, wheatHad);
            break;
        }
        List<Baking.Fire> fires = new ArrayList<>();
        long ovenRoom = 0;
        for (BlockPos p : st.ovens()) {
            dev.concord.block.OvenBlockEntity o = oven(level, p);
            if (o == null) continue;
            fires.add(o.asFire());
            if (stand(level, data, controller, p) != null) ovenRoom += o.asFire().room();
        }
        boolean feedsItself = milling || !st.querns().isEmpty() && wheatHad > 0;
        long flourHad = count(Logistics.sources(level, data, s, controller, FLOUR), Planting.item(FLOUR));
        long flour = feedsItself ? 0 : Math.min(ovenRoom, flourHad);
        Baking.Fetch load = Baking.fetch(carry(), wheat, flour, n -> Logistics.toBake(level, data, s, controller, n, !fires.isEmpty()), fires,
                fuelIn(level, data, s, controller), Baking.STANDARD);
        Map<Item, Long> need = new java.util.LinkedHashMap<>();
        if (load.wheat() > 0) need.put(Items.WHEAT, load.wheat());
        if (load.flour() > 0) need.put(Planting.item(FLOUR), load.flour());
        for (Baking.Burnt f : load.fuel()) need.put(Planting.item(f.item()), f.count());
        List<Fetch> out = new ArrayList<>();
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, controller)) {
            if (need.isEmpty()) break;
            Optional<Stockpile> sp = Stockpile.open(level, c);
            Access.Destination at = sp.isEmpty() ? null : Jobs.stockpileDestination(level, data, s, c);
            if (at == null) continue;
            Map<Item, Integer> take = new java.util.LinkedHashMap<>();
            for (Map.Entry<Item, Long> e : need.entrySet()) {
                if (!Logistics.provides(level, data, controller, c, Planting.id(e.getKey()))) continue;
                long n = Math.min(e.getValue(), count(List.of(sp.get()), e.getKey()));
                if (n <= 0) continue;
                take.put(e.getKey(), (int) n);
                e.setValue(e.getValue() - n);
            }
            if (!take.isEmpty()) out.add(new Fetch(c, at, take));
        }
        boolean forQuern = false;
        for (Fetch f : out) forQuern |= f.take().containsKey(Items.WHEAT);
        if (forQuern) hold(level, quern, baker);
        String why = null;
        if (out.isEmpty()) {
            if (Baking.shortfall(fires, 0, Baking.STANDARD) > 0 && load.fuel().isEmpty()) why = "waiting_fuel";
            else if (quern != null && wheat == 0 && (feedsItself || flourHad == 0)) why = "waiting_wheat";
            else if (st.querns().isEmpty() && !fires.isEmpty() && flourHad == 0) why = "waiting_flour";
            else if (quern == null && !st.querns().isEmpty()) why = "waiting_quern";
        }
        return new Trip(out, forQuern ? quern : null, why);
    }

    // ---- goods brought in by another structure's workers ----

    /** The machine slots an item goes into when it's brought to a bakehouse: wheat a quern's, flour an oven's, an allowed fuel an oven's fuel. */
    private static List<java.util.Map.Entry<dev.concord.block.MachineBlockEntity, Integer>> slotsFor(ServerLevel level, ConcordData data,
                                                                                                    BlockPos controller, Item item) {
        List<java.util.Map.Entry<dev.concord.block.MachineBlockEntity, Integer>> out = new ArrayList<>();
        Stations st = stations(level, controller);
        String id = Planting.id(item);
        if (id.equals(WHEAT)) {
            for (BlockPos p : st.querns()) {
                dev.concord.block.QuernBlockEntity q = quern(level, p);
                if (q != null) out.add(java.util.Map.entry(q, dev.concord.block.QuernBlockEntity.WHEAT));
            }
        } else if (id.equals(FLOUR) || burn(item) > 0 && fuels(level, data, controller).contains(id)) {
            int slot = id.equals(FLOUR) ? dev.concord.block.OvenBlockEntity.FLOUR : dev.concord.block.OvenBlockEntity.FUEL;
            for (BlockPos p : st.ovens()) {
                dev.concord.block.OvenBlockEntity o = oven(level, p);
                if (o != null) out.add(java.util.Map.entry(o, slot));
            }
        }
        return out;
    }

    /** How many of an item a bakehouse's machines have room for, brought in. */
    public static long roomFor(ServerLevel level, ConcordData data, BlockPos controller, Item item) {
        long n = 0;
        ItemStack one = new ItemStack(item);
        for (var e : slotsFor(level, data, controller, item)) n += e.getKey().room(e.getValue(), one);
        return n;
    }

    /** Puts goods brought in into a bakehouse's machines, the emptiest first; what didn't fit. */
    public static ItemStack putIn(ServerLevel level, ConcordData data, BlockPos controller, ItemStack stack) {
        ItemStack left = stack.copy();
        List<java.util.Map.Entry<dev.concord.block.MachineBlockEntity, Integer>> slots = new ArrayList<>(slotsFor(level, data, controller, stack.getItem()));
        slots.sort(Comparator.comparingInt(e -> e.getKey().count(e.getValue())));
        for (var e : slots) {
            if (left.isEmpty()) break;
            left.shrink(e.getKey().put(e.getValue(), left));
        }
        return left;
    }

    /** Where a carrier stands to hand goods into a bakehouse: by the first of its stations that can be stood by; null if none can. */
    public static Access.Destination dropAt(ServerLevel level, ConcordData data, BlockPos controller) {
        Stations st = stations(level, controller);
        List<BlockPos> all = new ArrayList<>(st.querns());
        all.addAll(st.ovens());
        for (BlockPos p : all) {
            Access.Destination at = stand(level, data, controller, p);
            if (at != null) return at;
        }
        return null;
    }

    /** At a fetch's stop: takes what was planned out of the stockpile (a draw for use), as far as it's still there. */
    public static void pickUp(ServerLevel level, Settlement s, dev.concord.entity.ConcordVillager baker, Fetch fetch) {
        Optional<Stockpile> sp = Stockpile.open(level, fetch.store());
        if (sp.isEmpty()) return;
        fetch.take().forEach((item, n) -> {
            ItemStack out = sp.get().extract(new ItemStack(item), n);
            if (out.isEmpty()) return;
            Economy.drew(level.getServer(), s, out, out.getCount(), dev.concord.data.EconomyData.USE);
            baker.carry(List.of(out));
        });
    }

    /** What a baker can carry. */
    public static int carryLimit() {
        return carry();
    }

    private static final Map<java.util.UUID, String> STATUS = new HashMap<>();

    /** What a baker in the world is doing right now (from their goal), or null for nothing. */
    public static void setStatus(java.util.UUID villager, String status) {
        if (status == null) STATUS.remove(villager);
        else STATUS.put(villager, status);
    }

    /** One of fetching, milling, baking, hauling, waiting (waiting_quern, waiting_oven: for a free one), off_duty (off shift here, stranded) or away (no body). */
    public static String status(ServerLevel level, VillagerRecord v, BlockPos controller) {
        if (v.entity() == null) return "away";
        if (!controller.equals(Shifts.workingAt(level, v)) || Stranded.is(v.id())) return "off_duty";
        return STATUS.getOrDefault(v.id(), "waiting");
    }

    /** A baker as their bakehouse's screen and the People page show them. */
    public static dev.concord.network.BakehouseViewPayload.Worker worker(ServerLevel level, VillagerRecord v, BlockPos controller) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, n)));
        held.sort(Comparator.comparingInt(dev.concord.network.FarmViewPayload.Held::count).reversed());
        return new dev.concord.network.BakehouseViewPayload.Worker(v.name(), Techs.skill(v.worked(BAKER)).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, controller), new dev.concord.network.FarmViewPayload.Hands(carry(), held));
    }

    /** The bakehouse screen's data. */
    public static dev.concord.network.BakehouseViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos controller) {
        String dim = SettlementService.dimensionId(level);
        String problem = problem(level, controller).orElse("");
        Stations st = problem.isEmpty() ? stations(level, controller) : new Stations(List.of(), List.of());
        List<dev.concord.network.BakehouseViewPayload.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (Shifts.placesOf(data, v).contains(controller)) workers.add(worker(level, v, controller));
        }
        // Every fuel it's allowed, and every burnable thing in the stockpiles it takes from: the longest-burning first.
        Set<String> allowed = fuels(level, data, controller);
        Map<String, Long> stock = new java.util.TreeMap<>();
        for (String id : allowed) stock.put(id, 0L);
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, controller)) {
            Optional<Stockpile> sp = Stockpile.open(level, c);
            if (sp.isEmpty()) continue;
            for (StockpileViewPayload.Entry e : sp.get().view().entries()) {
                String id = Planting.id(e.item().getItem());
                if (e.count() > 0 && burn(e.item().getItem()) > 0 && Logistics.provides(level, data, controller, c, id)) {
                    stock.merge(id, e.count(), Long::sum);
                }
            }
        }
        double perLoaf = Baking.STANDARD.burnPerLoaf();
        double heat = data.heat(dim, controller);
        for (BlockPos p : st.ovens()) {
            dev.concord.block.OvenBlockEntity o = oven(level, p);
            if (o != null) heat += o.burn();
        }
        final double warmth = heat;
        List<dev.concord.network.BakehouseViewPayload.Fuel> fuels = new ArrayList<>();
        stock.forEach((id, n) -> {
            int burn = burn(Planting.item(id));
            if (burn > 0) fuels.add(new dev.concord.network.BakehouseViewPayload.Fuel(id, burn / perLoaf, n, allowed.contains(id)));
        });
        fuels.sort(Comparator.comparingDouble(dev.concord.network.BakehouseViewPayload.Fuel::loaves).reversed()
                .thenComparing(dev.concord.network.BakehouseViewPayload.Fuel::item));
        return new dev.concord.network.BakehouseViewPayload(controller, Naming.place(level, controller), problem,
                new dev.concord.network.BakehouseViewPayload.Staff(workers, problem.isEmpty() ? wanted(level, controller) : 0),
                new dev.concord.network.BakehouseViewPayload.Works(st.querns().size(), st.ovens().size(), warmth / perLoaf, fuels),
                Logistics.sharing(level, data, s, controller));
    }

    /** The settlement whose bakehouse this is, if this player may run it; nothing otherwise. */
    private static Optional<Settlement> mine(dev.concord.network.FuelPayload p, net.minecraft.server.level.ServerPlayer player, ServerLevel level) {
        if (!isBakehouse(level, p.bakehouse()) || player.distanceToSqr(p.bakehouse().getCenter()) > 16 * 16) return Optional.empty();
        ConcordData data = ConcordData.get(level.getServer());
        return data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(p.bakehouse()))
                .filter(s -> SettlementService.canBuild(player, data, s));
    }

    /** A fuel ticked or unticked in the bakehouse's screen. The first change turns the standard fuels into its own list. */
    public static void allow(net.minecraft.server.level.ServerPlayer player, dev.concord.network.FuelPayload p) {
        if (!(player.level() instanceof ServerLevel level)) return;
        Optional<Settlement> s = mine(p, player, level);
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(p.item());
        if (s.isEmpty() || id == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id)) return;
        if (p.allow() && burn(Planting.item(p.item())) <= 0) return;
        ConcordData data = ConcordData.get(level.getServer());
        Set<String> next = new java.util.TreeSet<>(fuels(level, data, p.bakehouse()));
        if (p.allow() ? next.add(p.item()) : next.remove(p.item())) data.setFuels(SettlementService.dimensionId(level), p.bakehouse(), next);
        dev.concord.block.BakehouseBlock.sendView(player, level, p.bakehouse(), true);
    }

    /** The bakehouse a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isBakehouse(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isBakehouse(level, p)) return p;
        return null;
    }

    /** Each settlement's bakehouses as of its last pass, for checks that have no level to look with. */
    private static final Map<java.util.UUID, Set<BlockPos>> KNOWN = new java.util.concurrent.ConcurrentHashMap<>();

    /** Whether pos was one of the settlement's bakehouses at its last pass. */
    public static boolean known(java.util.UUID settlement, BlockPos pos) {
        return pos != null && KNOWN.getOrDefault(settlement, Set.of()).contains(pos);
    }

    /** Each pass: every bakehouse's bakers at work add their time, and batches are worked as there's time for them. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        Set<BlockPos> houses = new HashSet<>(bakehousesOf(level, data, s));
        KNOWN.put(s.id(), Set.copyOf(houses));
        if (houses.isEmpty()) return;
        Map<BlockPos, Double> worked = new HashMap<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            BlockPos w = Shifts.workingAt(level, v);
            if (w == null || !houses.contains(w)) continue;
            data.addWorked(v, BAKER, 100);
            if (Jobs.inPerson(level, v)) continue; // a baker in the world works their own batches (BakeWorkGoal)
            worked.merge(w, 100 * Productivity.multiplier(v) * Techs.skill(v.worked(BAKER)).multiplier * Walking.workShare(level, data, s, v, w),
                    Double::sum);
        }
        Baking.Rules r = Baking.STANDARD;
        double most = 2 * (carry() * r.millTicks() + carry() / r.flourPerLoaf() * r.bakeTicks()); // no saving up idle time past two batches
        for (Map.Entry<BlockPos, Double> e : worked.entrySet()) {
            BlockPos c = e.getKey();
            Stations st = stations(level, c);
            double ticks = SAVED.getOrDefault(c, 0.0) + e.getValue();
            for (int i = 0; i < 4 && st.count() > 0; i++) {
                double took = batch(level, data, s, c, st, ticks);
                if (took < 0) break;
                ticks -= took;
            }
            SAVED.put(c, Math.min(ticks, most));
        }
    }
}
