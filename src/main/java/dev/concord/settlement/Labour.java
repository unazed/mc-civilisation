package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Patches;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Farm labour: each reachable plot's load, how many farmers that calls for, each farmer's patch
 * (see Patches), what they're doing, and tending (crops in a patch grow faster while its farmer
 * is at the farm on shift).
 */
public final class Labour {
    /** How long a farm's plan is reused before it's worked out again. */
    private static final long CACHE_TICKS = 100;
    private static final Map<String, Plan> PLANS = new HashMap<>();
    private static final Map<String, Cached> LOADS = new HashMap<>();
    private static final Map<UUID, String> STATUS = new HashMap<>();

    private Labour() {
    }

    /** Each farmer's patch and capacity, what's left untended, and the farm's total load. */
    public record Plan(Map<UUID, List<Patches.Plot>> patches, Map<UUID, Double> capacity, Map<UUID, Capacity> why,
                       List<Patches.Plot> untended, double load, long at) {
        public Set<Long> patch(UUID villager) {
            Set<Long> out = new HashSet<>();
            for (Patches.Plot p : patches.getOrDefault(villager, List.of())) out.add(p.pos());
            return out;
        }

        public static double load(List<Patches.Plot> plots) {
            return plots.stream().mapToDouble(Patches.Plot::load).sum();
        }
    }

    private record Cached(List<Patches.Plot> plots, long at) {
    }

    private static String key(ServerLevel level, BlockPos farm) {
        return SettlementService.dimensionId(level) + "|" + farm.asLong();
    }

    /** A farm's reachable plots with their field (as numbered in the farm screen), crop and load. */
    public static List<Patches.Plot> plots(ServerLevel level, ConcordData data, BlockPos farm) {
        long now = level.getGameTime();
        Cached c = LOADS.get(key(level, farm));
        if (c != null && now >= c.at() && now - c.at() < CACHE_TICKS) return c.plots();
        Set<Long> all = Farms.plots(level, data, SettlementService.dimensionId(level), farm);
        Set<Long> bad = Farms.unreachable(level, data, farm);
        Map<String, Integer> mix = Planting.mix(level, data, farm);
        double empty = Patches.expected(mix);
        List<Patches.Plot> out = new ArrayList<>();
        List<List<Long>> fields = Farms.fields(all);
        for (int f = 0; f < fields.size(); f++) {
            for (long p : fields.get(f)) {
                if (bad.contains(p)) continue;
                Optional<String> crop = Planting.growing(level, Farms.unpack(p));
                out.add(new Patches.Plot(p, f, crop.orElse(""), crop.map(Patches::load).orElse(empty)));
            }
        }
        LOADS.put(key(level, farm), new Cached(out, now));
        return out;
    }

    /**
     * The load a farm is staffed for: its reachable plots at the mix's average load per plot. From
     * the mix rather than what's growing right now, so it doesn't wobble with every harvest (which
     * would move farmers on and off the farm).
     */
    public static double staffingLoad(ServerLevel level, ConcordData data, BlockPos farm) {
        return plots(level, data, farm).size() * Patches.expected(Planting.mix(level, data, farm));
    }

    /** How many farmers a farm calls for: its staffing load over what a novice can tend; any plots at all get one. */
    public static int wanted(ServerLevel level, ConcordData data, BlockPos farm) {
        double load = staffingLoad(level, data, farm);
        if (load <= 0) return 0;
        return Math.max(1, (int) Math.ceil(load / ConcordConfig.FARM_PLOTS_PER_WORKER.get() - 1e-9));
    }

    /** What a farmer can carry at this farm, and why: novice load × skill × share of a standard day there × productivity. */
    public record Capacity(double base, double skill, double dayShare, double productivity) {
        public double total() {
            return base * skill * dayShare * productivity;
        }
    }

    public static Capacity capacity(ServerLevel level, ConcordData data, VillagerRecord v, BlockPos farm) {
        return new Capacity(ConcordConfig.FARM_PLOTS_PER_WORKER.get(), Techs.skill(v.worked(dev.concord.sim.Professions.FARMER.work().id())).multiplier,
                Shifts.hoursAt(level, data, v, farm) / ConcordConfig.FATIGUE_BASELINE.get(), Productivity.multiplier(v));
    }

    private record Workers(List<VillagerRecord> list, long at) {
    }

    private static final Map<String, Workers> WORKERS = new HashMap<>();
    private static final long WORKERS_TICKS = 20;

    /**
     * A farm's workers, looked up at most once a second: every farming body asks for its patch
     * every 20 ticks, and the lookup goes through every villager of the settlement.
     */
    private static List<VillagerRecord> workers(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        long now = level.getGameTime();
        String k = key(level, farm);
        Workers w = WORKERS.get(k);
        if (w != null && now >= w.at() && now - w.at() < WORKERS_TICKS) return w.list();
        List<VillagerRecord> list = Jobs.workersOf(data, s, farm);
        WORKERS.put(k, new Workers(list, now));
        return list;
    }

    public static Plan plan(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        long now = level.getGameTime();
        Plan cached = PLANS.get(key(level, farm));
        List<VillagerRecord> workers = workers(level, data, s, farm);
        if (cached != null && now >= cached.at() && now - cached.at() < CACHE_TICKS && sameWorkers(cached, workers)) return cached;
        List<Patches.Plot> plots = plots(level, data, farm);
        List<Patches.Farmer> farmers = new ArrayList<>();
        Map<UUID, Double> capacity = new HashMap<>();
        Map<UUID, Capacity> why = new HashMap<>();
        for (VillagerRecord v : workers) {
            Capacity c = capacity(level, data, v, farm);
            why.put(v.id(), c);
            capacity.put(v.id(), c.total());
            farmers.add(new Patches.Farmer(v.id().toString(), c.total()));
        }
        Patches.Result r = Patches.assign(plots, Planting.mix(level, data, farm), farmers);
        Map<UUID, List<Patches.Plot>> patches = new HashMap<>();
        r.patches().forEach((id, list) -> patches.put(UUID.fromString(id), list));
        Plan plan = new Plan(patches, capacity, why, r.untended(), Plan.load(plots), now);
        PLANS.put(key(level, farm), plan);
        return plan;
    }

    private static boolean sameWorkers(Plan plan, List<VillagerRecord> workers) {
        if (plan.capacity().size() != workers.size()) return false;
        for (VillagerRecord v : workers) if (!plan.capacity().containsKey(v.id())) return false;
        return true;
    }

    /** The plots in this villager's patch at their farm (empty if they don't farm). */
    public static Set<Long> patchOf(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos farm = Shifts.farmOf(level, data, v);
        if (farm == null) return Set.of();
        return data.settlement(v.settlementId()).map(s -> plan(level, data, s, farm).patch(v.id())).orElse(Set.of());
    }

    // ---- what they're doing ----

    /** Set by the farmer's work (FarmerWork): harvesting, sowing, hauling, tending; null clears it (waiting). */
    public static void setStatus(UUID villager, String status) {
        if (status == null) STATUS.remove(villager);
        else STATUS.put(villager, status);
    }

    /** One of harvesting, sowing, hauling, tending, waiting or off_duty (off shift here): with a body or without. */
    public static String status(ServerLevel level, VillagerRecord v, BlockPos farm) {
        if (!farm.equals(Shifts.workingAt(level, v))) return "off_duty";
        return STATUS.getOrDefault(v.id(), "waiting");
    }

    // ---- tending ----

    /**
     * Called every 20 ticks for a villager at their farm by day: each crop in their patch gets
     * extra random ticks, so it grows tendingBoost times as fast as vanilla while they're there.
     */
    public static void tend(ServerLevel level, VillagerRecord v) {
        double boost = ConcordConfig.FARM_TENDING.get() - 1;
        if (boost <= 0) return;
        int speed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        // A block gets a random tick with chance speed/4096 each tick; over 20 ticks, times the boost.
        double chance = boost * 20 * speed / 4096.0;
        for (long p : patchOf(level, ConcordData.get(level.getServer()), v)) {
            if (level.random.nextDouble() >= chance) continue;
            BlockPos pos = Farms.unpack(p).above();
            BlockState st = level.getBlockState(pos);
            if (st.getBlock() instanceof CropBlock crop && !crop.isMaxAge(st)) st.randomTick(level, pos, level.random);
        }
    }
}
