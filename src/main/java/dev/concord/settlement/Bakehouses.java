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
 * shared out by its rules (Logistics). For now every baker's work is done by the pass, as time
 * saved up until there's enough for a batch, whether or not they have a body in the world.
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

    /**
     * Works one batch if there's one to work and the stockpiles would take any of what it makes:
     * takes the wheat (or flour) and whatever fuel the ovens' heat doesn't cover, and shares out
     * the flour and bread. The work it took, or -1 if nothing was done.
     */
    private static double batch(ServerLevel level, ConcordData data, Settlement s, BlockPos controller, Stations st, double ticks) {
        String dim = SettlementService.dimensionId(level);
        Baking.Rules r = Baking.STANDARD;
        List<Stockpile> stores = Logistics.sources(level, data, s, controller);
        Item wheat = Items.WHEAT, flour = Planting.item(FLOUR), bread = Planting.item(BREAD);
        List<Baking.Fuel> fuel = fuelIn(level, data, controller, stores);
        long heat = data.heat(dim, controller), burn = heat;
        for (Baking.Fuel f : fuel) burn += f.burn() * f.count();
        Baking.Batch b = Baking.batch(carry(), new Baking.Supply(count(stores, wheat), count(stores, flour), burn),
                !st.querns().isEmpty(), !st.ovens().isEmpty(), n -> Logistics.toBake(level, data, s, controller, n, !st.ovens().isEmpty()), r);
        if (b.empty() || ticks < b.ticks()) return -1;
        List<ItemStack> made = new ArrayList<>();
        add(made, flour, b.flourOut());
        add(made, bread, b.loaves());
        if (!Logistics.takes(level, data, s, controller, made)) return -1;
        if (take(level, s, stores, wheat, b.wheat()) < b.wheat() || take(level, s, stores, flour, b.flourIn()) < b.flourIn()) {
            DebugLog.log(level.getServer(), "bakehouse", "A batch at " + controller.toShortString() + " came up short of what was counted");
        }
        for (Baking.Burnt use : Baking.fuel(b.burn(r) - heat, fuel)) {
            Item item = Planting.item(use.item());
            heat += take(level, s, stores, item, use.count()) * burn(item);
        }
        data.setHeat(dim, controller, heat - b.burn(r));
        Logistics.deliver(level, data, s, controller, made);
        return b.ticks();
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
