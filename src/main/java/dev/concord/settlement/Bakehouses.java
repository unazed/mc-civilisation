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
 * mills wheat into flour and an Oven bakes flour into bread; each station is one baker's place,
 * and more of them make more. Stations count inside the working space or lining it, like a
 * Stockpile's containers. The building stores nothing: what's in it is in its bakers' hands.
 *
 * <p>The work (sim.Baking) goes a batch at a time: wheat (and fuel) from the stockpiles the
 * bakehouse takes from, milled, the share its rules for flour keep baked, and the flour and bread
 * shared out by its rules (Logistics). A baker in the world walks it (entity.BakeWorkGoal): to
 * the stockpiles for the inputs, to a quern, to an oven, then round the stockpiles with what was
 * made. For bakers without a body it's done by the pass, as time saved up until there's enough
 * for a whole batch.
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

    public static final String BAKER = "baker", FLOUR = "concord:flour", BREAD = "minecraft:bread";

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

    /** Bakers a bakehouse could use: one a station. */
    public static int wanted(ServerLevel level, BlockPos controller) {
        return stations(level, controller).count();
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

    /** The allowed fuel in the stockpiles a bakehouse takes from. */
    private static List<Baking.Fuel> fuelIn(ServerLevel level, ConcordData data, BlockPos controller, List<Stockpile> stores) {
        List<Baking.Fuel> out = new ArrayList<>();
        for (String id : fuels(level, data, controller)) {
            Item item = Planting.item(id);
            int burn = burn(item);
            long n = burn <= 0 ? 0 : count(stores, item);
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
        List<Stockpile> stores = Logistics.sources(level, data, s, controller);
        List<Baking.Fuel> fuel = fuelIn(level, data, controller, stores);
        long heat = data.heat(SettlementService.dimensionId(level), controller), burn = heat;
        for (Baking.Fuel f : fuel) burn += f.burn() * f.count();
        Baking.Batch b = Baking.batch(carry(), new Baking.Supply(count(stores, Items.WHEAT), count(stores, Planting.item(FLOUR)), burn),
                !st.querns().isEmpty(), !st.ovens().isEmpty(), n -> Logistics.toBake(level, data, s, controller, n, !st.ovens().isEmpty()), r);
        if (b.empty()) return null;
        List<ItemStack> made = new ArrayList<>();
        add(made, Planting.item(FLOUR), b.flourOut());
        add(made, Planting.item(BREAD), b.loaves());
        if (!Logistics.takes(level, data, s, controller, made)) return null;
        return new Planned(b, Baking.fuel(b.burn(r) - heat, fuel), heat);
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
        List<Stockpile> stores = Logistics.sources(level, data, s, controller);
        if (take(level, s, stores, Items.WHEAT, b.wheat()) < b.wheat() || take(level, s, stores, Planting.item(FLOUR), b.flourIn()) < b.flourIn()) {
            DebugLog.log(level.getServer(), "bakehouse", "A batch at " + controller.toShortString() + " came up short of what was counted");
        }
        long heat = p.heat();
        for (Baking.Burnt use : p.fuel()) {
            Item item = Planting.item(use.item());
            heat += take(level, s, stores, item, use.count()) * burn(item);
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
     * Where a baker goes for a batch's inputs: each stockpile the bakehouse takes from that holds
     * some of them and can be stood by, in order, and what to take there. Empty when there's no
     * batch to work.
     */
    public static List<Fetch> fetch(ServerLevel level, ConcordData data, Settlement s, BlockPos controller) {
        Planned p = plan(level, data, s, controller, stations(level, controller));
        if (p == null) return List.of();
        Map<Item, Long> need = new java.util.LinkedHashMap<>();
        if (p.batch().wheat() > 0) need.put(Items.WHEAT, p.batch().wheat());
        if (p.batch().flourIn() > 0) need.put(Planting.item(FLOUR), p.batch().flourIn());
        for (Baking.Burnt f : p.fuel()) need.put(Planting.item(f.item()), f.count());
        List<Fetch> out = new ArrayList<>();
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, controller)) {
            Optional<Stockpile> sp = Stockpile.open(level, c);
            Access.Destination at = sp.isEmpty() ? null : Jobs.stockpileDestination(level, data, s, c);
            if (at == null) continue;
            Map<Item, Integer> take = new java.util.LinkedHashMap<>();
            for (Map.Entry<Item, Long> e : need.entrySet()) {
                long n = Math.min(e.getValue(), count(List.of(sp.get()), e.getKey()));
                if (n <= 0) continue;
                take.put(e.getKey(), (int) n);
                e.setValue(e.getValue() - n);
            }
            if (!take.isEmpty()) out.add(new Fetch(c, at, take));
        }
        return out;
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

    /** Stations in use: who's at each, and until when the claim holds without being renewed. */
    private record Claim(java.util.UUID by, long until) {
    }

    private static final Map<String, Claim> CLAIMS = new HashMap<>();

    /**
     * A station of a bakehouse for this baker to work at: the one they already hold, else the
     * nearest nobody holds that can be stood by. Holding it lasts 10 s unless asked for again.
     * Null if there's none.
     */
    public static Access.Destination station(ServerLevel level, ConcordData data, BlockPos controller, boolean quern,
                                             dev.concord.entity.ConcordVillager baker) {
        String dim = SettlementService.dimensionId(level);
        long now = level.getGameTime();
        Stations st = stations(level, controller);
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) return null;
        Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(dim, controller));
        List<BlockPos> order = new ArrayList<>(quern ? st.querns() : st.ovens());
        order.sort(Comparator.comparingDouble(p -> p.distSqr(baker.blockPosition())));
        BlockPos mine = null;
        for (BlockPos p : order) {
            Claim c = CLAIMS.get(dim + "@" + p.asLong());
            if (c != null && c.until() > now && c.by().equals(baker.getUUID())) mine = p;
        }
        if (mine != null) {
            order.remove(mine);
            order.add(0, mine);
        }
        for (BlockPos p : order) {
            Claim c = CLAIMS.get(dim + "@" + p.asLong());
            if (c != null && c.until() > now && !c.by().equals(baker.getUUID())) continue;
            Access.Destination at = Access.destination(level, p, List.of(p), working);
            if (at == null) continue;
            CLAIMS.put(dim + "@" + p.asLong(), new Claim(baker.getUUID(), now + 200));
            return at;
        }
        return null;
    }

    /** Keeps a station held by the baker working (or walking to) it; nothing if someone else has it. */
    public static void hold(ServerLevel level, BlockPos station, dev.concord.entity.ConcordVillager baker) {
        String key = SettlementService.dimensionId(level) + "@" + station.asLong();
        Claim c = CLAIMS.get(key);
        long now = level.getGameTime();
        if (c == null || c.until() <= now || c.by().equals(baker.getUUID())) CLAIMS.put(key, new Claim(baker.getUUID(), now + 200));
    }

    /** A bakehouse's heat taken up or added to, as a baker burns fuel and bakes. */
    public static void heat(ServerLevel level, ConcordData data, BlockPos controller, long change) {
        String dim = SettlementService.dimensionId(level);
        data.setHeat(dim, controller, data.heat(dim, controller) + change);
    }

    private static final Map<java.util.UUID, String> STATUS = new HashMap<>();

    /** What a baker in the world is doing right now (from their goal), or null for nothing. */
    public static void setStatus(java.util.UUID villager, String status) {
        if (status == null) STATUS.remove(villager);
        else STATUS.put(villager, status);
    }

    /** One of fetching, milling, baking, hauling, waiting, off_duty (off shift here, stranded) or away (no body). */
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
        for (Stockpile sp : Logistics.sources(level, data, s, controller)) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                if (e.count() > 0 && burn(e.item().getItem()) > 0) stock.merge(Planting.id(e.item().getItem()), e.count(), Long::sum);
            }
        }
        double perLoaf = Baking.STANDARD.burnPerLoaf();
        List<dev.concord.network.BakehouseViewPayload.Fuel> fuels = new ArrayList<>();
        stock.forEach((id, n) -> {
            int burn = burn(Planting.item(id));
            if (burn > 0) fuels.add(new dev.concord.network.BakehouseViewPayload.Fuel(id, burn / perLoaf, n, allowed.contains(id)));
        });
        fuels.sort(Comparator.comparingDouble(dev.concord.network.BakehouseViewPayload.Fuel::loaves).reversed()
                .thenComparing(dev.concord.network.BakehouseViewPayload.Fuel::item));
        return new dev.concord.network.BakehouseViewPayload(controller, Naming.place(level, controller), problem,
                new dev.concord.network.BakehouseViewPayload.Staff(workers, st.count()),
                new dev.concord.network.BakehouseViewPayload.Works(st.querns().size(), st.ovens().size(), data.heat(dim, controller) / perLoaf, fuels),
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

    /** Each pass: every bakehouse's bakers at work add their time, and batches are worked as there's time for them. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        Set<BlockPos> houses = new HashSet<>(bakehousesOf(level, data, s));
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
