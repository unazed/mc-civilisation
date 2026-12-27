package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.ColonyEcon;
import dev.concord.data.EconomyData.FarmDay;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.EconomyData.VillagerEcon;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.network.StockpileViewPayload;
import dev.concord.sim.Hunger;
import dev.concord.sim.Market;
import dev.concord.sim.Patches;
import dev.concord.sim.Policies;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.sim.Timetables;
import dev.concord.sim.econ.ColonyLabour;
import dev.concord.sim.econ.FoodStore;
import dev.concord.sim.econ.HungerModule;
import dev.concord.sim.econ.HungerState;
import dev.concord.sim.econ.LabourModule;
import dev.concord.sim.econ.Larder;
import dev.concord.sim.econ.LabourValue;
import dev.concord.sim.econ.MarketModule;
import dev.concord.sim.econ.PayModule;
import dev.concord.sim.econ.PayState;
import dev.concord.sim.econ.Payroll;
import dev.concord.sim.econ.Probe;
import dev.concord.sim.econ.SettlementMeals;
import dev.concord.sim.econ.Sittings;
import dev.concord.sim.econ.Trace;
import dev.concord.sim.econ.ValueState;
import dev.concord.sim.econ.VillagerAccess;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The colony's labour economy. Villagers get hungry by the hour (by what they're doing) and eat
 * at sittings set by their timetables, in portions the Granary can change. Every draw from the
 * stockpiles is logged as demand; farm and desk work is logged as labour, so each good has a
 * labour value (hours per unit, colony-wide, or what its recipe's inputs took) and a value once
 * scarcity (days of cover) is counted. Each day closes with a payday: villagers weigh what they
 * got (being fed, plus their profession's wage basket) against the going wage.
 */
public final class Economy {
    /** Research points, as a pseudo-item: their labour is desk hours. */
    public static final String RESEARCH = LabourModule.RESEARCH;
    private static final String GRANARY = "granary";

    /** Recipes by what they make (crafting and cooking), built on first use and cleared when recipes reload. */
    private static Map<Item, List<Recipe<?>>> recipes;

    private Economy() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.AddReloadListenerEvent.class, e -> recipes = null);
    }

    public static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    public static String id(ItemStack stack) {
        return id(stack.getItem());
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    static double mealPoints() {
        return ConcordConfig.MEAL_POINTS.get();
    }

    public static boolean granary(ConcordData data, Settlement s) {
        return data.colony(s.colonyId()).map(c -> c.research().isDone(GRANARY)).orElse(false);
    }

    // ---- logging ----

    /** Something was taken from a settlement's stockpiles for a use (EconomyData.MEAL, WAGE or USE). */
    public static void drew(MinecraftServer server, Settlement s, ItemStack item, int count, int kind) {
        if (count <= 0 || item.isEmpty()) return;
        EconomyData.get(server).settlement(s.id()).today.computeIfAbsent(id(item), k -> new double[3])[kind] += count;
        nudge(s, id(item), -count);
        Probe probe = Traces.probe();
        if (probe.enabled()) probe.emit(new Trace.Drew(server.overworld().getGameTime(), s.id().toString(), id(item), count, kind));
    }

    /** Goods went into the stockpiles: the stock count is kept up between scans. */
    public static void stored(Settlement s, ItemStack item, int count) {
        if (count > 0 && !item.isEmpty()) nudge(s, id(item), count);
    }

    /** Goods left the stockpiles for somewhere else of the settlement's (a market's shelf): not used, so no demand. */
    static void moved(Settlement s, ItemStack item, int count) {
        if (count > 0 && !item.isEmpty()) nudge(s, id(item), -count);
    }

    /** Villagers bought something at a market: demand, as a wage is, for what left the stockpiles before. */
    static void sold(MinecraftServer server, Settlement s, ItemStack item, int count) {
        if (count <= 0 || item.isEmpty()) return;
        EconomyData.get(server).settlement(s.id()).today.computeIfAbsent(id(item), k -> new double[3])[EconomyData.WAGE] += count;
        Probe probe = Traces.probe();
        if (probe.enabled()) probe.emit(new Trace.Drew(server.overworld().getGameTime(), s.id().toString(), id(item), count, EconomyData.WAGE));
    }

    /** Coins went in or out of the stockpiles: they're counted again when next asked for. */
    static void recount(Settlement s) {
        STOCK.remove(s.id());
    }

    /** What the settlement's villagers are carrying (with a body or without), by item id. */
    public static Map<String, Long> carried(ServerLevel level, ConcordData data, Settlement s) {
        Map<String, Long> out = new HashMap<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            for (ItemStack it : Logistics.carried(level, v)) out.merge(id(it), (long) it.getCount(), Long::sum);
        }
        return out;
    }

    /** What's out of the stockpiles but still the settlement's: in its villagers' hands, in its workshops' machines and on its markets' shelves. */
    public static Map<String, Long> inWork(ServerLevel level, ConcordData data, Settlement s) {
        Map<String, Long> out = carried(level, data, s);
        Workshops.inside(level, data, s).forEach((item, n) -> out.merge(item, n, Long::sum));
        Markets.shelved(level, data, s, out);
        return out;
    }

    /**
     * Everything the settlement has for the market's purposes: what its stockpiles hold, what its
     * villagers are carrying and what's being worked in its workshops. Meals, wages and the
     * granary go by the stockpiles alone (stock).
     */
    public static Map<String, Long> held(ServerLevel level, ConcordData data, Settlement s) {
        Map<String, Long> out = new HashMap<>(stock(level, data, s));
        inWork(level, data, s).forEach((item, n) -> out.merge(item, n, Long::sum));
        return out;
    }

    /** A farmer worked a farm for some ticks. */
    public static void farmWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos farm, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(farm.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Professions.FARMER.work().id())).multiplier * Productivity.multiplier(v), Double::sum);
    }

    /** A worker worked a workshop for some ticks: its day is logged as a farm's is, its products as the crops. */
    public static void workshopWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos workshop, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(workshop.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Productivity.multiplier(v), Double::sum);
    }

    /** A miner worked a mine for some ticks: its day is logged as a farm's is, its minerals as the crops. */
    public static void mineWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos mine, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(mine.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Professions.MINER.work().id())).multiplier * Productivity.multiplier(v), Double::sum);
    }

    /** A forester worked a lodge for some ticks: its day is logged as a farm's is, its timber as the crops. */
    public static void forestWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos lodge, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(lodge.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Professions.FORESTER.work().id())).multiplier * Productivity.multiplier(v), Double::sum);
    }

    /** A stillman's hours at a still, weighted as a collier's are. */
    public static void stillWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos still, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(still.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Professions.STILLMAN.work().id())).multiplier * Productivity.multiplier(v), Double::sum);
    }

    /** A herder's hours at a pen, weighted as a collier's are. */
    public static void penWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos pen, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(pen.asLong(), k -> new FarmDay());
        f.keeps = true;
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Professions.HERDER.work().id())).multiplier * Productivity.multiplier(v), Double::sum);
    }

    /** A smelter's hours at a furnace, weighted as a collier's are. */
    public static void furnaceWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos furnace, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(furnace.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Professions.SMELTER.work().id())).multiplier * Productivity.multiplier(v), Double::sum);
    }

    public static void clampWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos clamp, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(clamp.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Professions.COLLIER.work().id())).multiplier * Productivity.multiplier(v), Double::sum);
    }

    /**
     * A workshop's machines made so many of a product (flour milled, bread baked). The standard
     * work behind them is their share of the workers' hours, as a harvest's load is of a farm's.
     */
    public static void made(MinecraftServer server, Settlement s, BlockPos workshop, String item, double units, double work) {
        if (units <= 0) return;
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(workshop.asLong(), k -> new FarmDay());
        double[] c = f.crops.computeIfAbsent(item, k -> new double[2]);
        c[0] += work;
        c[1] += units;
    }

    /** The same, with what went into them all (item to how many). */
    public static void made(MinecraftServer server, Settlement s, BlockPos workshop, String item, double units, double work, Map<String, Double> inputs) {
        if (units <= 0) return;
        made(server, s, workshop, item, units, work);
        Map<String, Double> in = EconomyData.get(server).colony(s.colonyId()).farms.get(workshop.asLong()).inputs.computeIfAbsent(item, k -> new HashMap<>());
        inputs.forEach((id, n) -> in.merge(id, n, Double::sum));
    }

    /** A place used up so many of something for whatever it makes: it's shared over the day's products as the hours are. */
    public static void used(MinecraftServer server, Settlement s, BlockPos at, String item, double n) {
        if (n <= 0) return;
        EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(at.asLong(), k -> new FarmDay()).used.merge(item, n, Double::sum);
    }

    /** Fuel and logs as they're booked when which kind it was isn't known: valued as what's burnt and felled here (RecipeBook). */
    public static final String FUEL = "concord:any_fuel", LOG = "concord:any_log";

    /** What a unit of a recipe's first product takes: its items, and the fuel for its heat (by the loaf's, joule for joule). */
    public static Map<String, Double> inputs(dev.concord.sim.process.Recipe r) {
        Map<String, Double> out = new HashMap<>();
        double makes = r.outputs().isEmpty() ? 0 : r.outputs().get(0).count();
        if (makes <= 0) return out;
        for (dev.concord.sim.process.Recipe.Stack in : r.inputs()) out.merge(in.item(), in.count() / makes, Double::sum);
        if (r.effort().kind() == dev.concord.sim.process.Recipe.Kind.HEAT) {
            double loaf = dev.concord.settlement.Processes.baking().burnPerLoaf() / (double) Math.max(1, Fuels.burn(net.minecraft.world.item.Items.CHARCOAL));
            out.merge(FUEL, loaf * r.effort().amount() / LOAF_HEAT / makes, Double::sum);
        }
        return out;
    }

    /** The heat a loaf takes (J: baking.json), which a loaf's fuel is for. */
    private static final double LOAF_HEAT = 200_000;

    /** A liquid as a good in the labour books (kg): "fluid:" and its id. */
    public static String fluid(String id) {
        return "fluid:" + id;
    }

    /**
     * Something made at a structure, whoever owns its claim (by mass where a structure makes several
     * things at once: its hours are shared out by the weights given).
     */
    public static void madeAt(ServerLevel level, BlockPos at, String item, double units, double weight) {
        if (units <= 0) return;
        ConcordData.get(level.getServer()).claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(at))
                .ifPresent(s -> made(level.getServer(), s, at, item, units, weight));
    }

    /** A crop was harvested at a farm (its drops as they fell: they're in hands or on their way, not yet in the stockpiles). */
    public static void harvested(MinecraftServer server, Settlement s, BlockPos farm, BlockState crop, List<ItemStack> drops) {
        String seed = id(crop.getBlock().asItem());
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack d : drops) if (!d.isEmpty()) counts.merge(id(d), d.getCount(), Integer::sum);
        Probe probe = Traces.probe();
        List<Trace.Weighted> dropped = probe.enabled() ? weighted(counts) : null;
        if (counts.size() > 1) counts.remove(seed); // the seeds are a by-product unless it's all there is
        if (probe.enabled()) {
            probe.emit(new Trace.Harvest(server.overworld().getGameTime(), s.id().toString(), farm.asLong(), seed, dropped, weighted(counts)));
        }
        if (counts.isEmpty()) return;
        EconomyData eco = EconomyData.get(server);
        if (eco.mainCrops.putIfAbsent(seed, counts.keySet().iterator().next()) == null) eco.setDirty();
        FarmDay f = eco.colony(s.colonyId()).farms.computeIfAbsent(farm.asLong(), k -> new FarmDay());
        double load = Patches.load(seed) / counts.size();
        counts.forEach((item, n) -> {
            double[] c = f.crops.computeIfAbsent(item, k -> new double[2]);
            c[0] += load;
            c[1] += n;
        });
    }

    private static List<Trace.Weighted> weighted(Map<String, ? extends Number> m) {
        List<Trace.Weighted> out = new ArrayList<>();
        m.forEach((k, n) -> out.add(new Trace.Weighted(k, n.doubleValue())));
        return out;
    }

    /** A scholar studied for some ticks, making these points. */
    public static void studied(MinecraftServer server, Settlement s, VillagerRecord v, long ticks, double points) {
        EconomyData eco = EconomyData.get(server);
        double[] r = eco.colony(s.colonyId()).today.computeIfAbsent(RESEARCH, k -> new double[2]);
        r[0] += ticks / 1000.0;
        r[1] += points;
        eco.villager(v.id()).pointsToday += points;
    }

    // ---- the tick (from TickSchedule, for a loaded settlement) ----

    /** Each colony closes its day within the first 100 ticks of the game day, each settlement within the next 200: spread out by id. */
    static long colonyOffset(UUID colony) {
        return Math.floorMod(colony.hashCode(), 100);
    }

    static long settlementOffset(Settlement s) {
        return 100 + Math.floorMod(s.id().hashCode(), 200);
    }

    /** Forgets what belonged to settlements that are gone (TickSchedule's prune). */
    public static void prune(net.minecraft.server.MinecraftServer server) {
        ConcordData data = ConcordData.get(server);
        EconomyData.get(server).prune(data);
        STOCK.keySet().removeIf(id -> data.settlement(id).isEmpty());
    }

    public static void tick(ServerLevel level, ConcordData data, Settlement s, boolean pass) {
        EconomyData eco = EconomyData.get(level.getServer());
        SettlementEcon se = eco.settlement(s.id());
        long now = level.getGameTime();
        data.colony(s.colonyId()).ifPresent(c -> {
            ColonyEcon ce = eco.colony(c.id());
            long cday = Math.floorDiv(now - colonyOffset(c.id()), 24000L);
            if (ce.day != cday) dev.concord.TickSchedule.timed("economy: colony's day", () -> closeColonyDay(level.getServer(), data, eco, c, ce, cday));
        });
        long offset = settlementOffset(s);
        long day = Math.floorDiv(now - offset, 24000L);
        if (se.day != day) {
            boolean real = se.day >= 0;
            dev.concord.TickSchedule.timed("economy: day closed", () -> closeDay(level, data, eco, s, se, real));
            se.day = day;
            eco.setDirty();
        }
        long hour = Math.floorDiv(now - offset, 1000L);
        if (se.history.startHour(hour)) dev.concord.TickSchedule.timed("economy: hour sampled", () -> sampleHour(level, data, eco, s, se));
        if (pass) dev.concord.TickSchedule.timed("economy: hunger", () -> accrue(level, data, eco, s));
        // Who's due is asked once a second, each settlement on its own tick of it: the hour turns for all
        // of them at once, and ten sitting down on one tick was 8 ms of it (a sitting's a second late at most).
        if (Math.floorMod(now - Math.floorMod(s.id().hashCode(), 20), 20L) != 0) return;
        List<VillagerRecord> due = due(level, data, eco, s, se, now);
        if (!due.isEmpty()) dev.concord.TickSchedule.timed("economy: sitting", () -> sitting(level, data, eco, s, se, due));
    }

    // ---- hunger ----

    private static void accrue(ServerLevel level, ConcordData data, EconomyData eco, Settlement s) {
        Hunger.Params p = ConcordConfig.hunger();
        long now = level.getGameTime();
        Probe probe = Traces.probe();
        String sid = probe.enabled() ? s.id().toString() : null;
        for (VillagerRecord v : data.villagersOf(s)) {
            // Walking to and from the Hall outside work counts as manual work, like the farm.
            HungerModule.accrue(eco.villager(v.id()), now, worked(v, true) + v.walked(), worked(v, false), p, probe, sid,
                    probe.enabled() ? v.id().toString() : null);
        }
        eco.setDirty();
    }

    /** Ticks they've worked at heavy work (farming, baking) or light (study), all told. */
    static long worked(VillagerRecord v, boolean heavy) {
        long n = 0;
        for (Map.Entry<String, Long> e : v.worked().entrySet()) if (dev.concord.sim.Works.kept(e.getKey()).heavy() == heavy) n += e.getValue();
        return n;
    }

    /** The experience their skill at heavy or light work comes from: the profession of that weight they've worked most. */
    static long skilled(VillagerRecord v, boolean heavy) {
        long most = 0;
        for (Map.Entry<String, Long> e : v.worked().entrySet()) if (dev.concord.sim.Works.kept(e.getKey()).heavy() == heavy) most = Math.max(most, e.getValue());
        return most;
    }

    /** A job block's window: their workplace's profession's (as of the last pass), else any workplace's. */
    private static Map<String, Integer> windows(VillagerRecord v) {
        Map<String, Integer> windows = new HashMap<>(ConcordConfig.windows());
        Professions.Profession at = Jobs.known(v.settlementId(), v.workplace());
        if (at != null) windows.put(Timetables.JOB, ConcordConfig.window(at));
        return windows;
    }

    /** The hours their timetable has them working today (a mask), or 0 if they have no work. */
    static int workMask(ConcordData data, VillagerRecord v) {
        return workMask(data, v, Shifts.of(data, v));
    }

    /** The hours this day of their week has them working (a mask), or 0 if they have no work. */
    static int workMask(ConcordData data, VillagerRecord v, Timetables.Timetable t) {
        if (!Shifts.employed(data, v)) return 0;
        Map<String, Integer> windows = windows(v);
        int m = 0;
        for (Timetables.Block b : t.blocks()) m |= Timetables.effective(b, windows);
        return m & ~t.mealMask();
    }

    /** The sittings a timetable gives whoever keeps it (every block's hours that count, as if they had work for each). */
    public static List<Hunger.Sitting> sittings(Timetables.Timetable t) {
        Map<String, Integer> windows = ConcordConfig.windows();
        int m = 0;
        for (Timetables.Block b : t.blocks()) m |= Timetables.effective(b, windows);
        return Hunger.sittings(m & ~t.mealMask(), t.meal(), ConcordConfig.WAKE_HOUR.get(), 18, ConcordConfig.HUNGER_MID_MEAL.get());
    }

    /** Clock hours of their sittings. */
    public static List<Integer> slots(ConcordData data, VillagerRecord v) {
        int wake = ConcordConfig.WAKE_HOUR.get();
        return Hunger.slots(workMask(data, v), Shifts.of(data, v).meal(), wake, 18, ConcordConfig.HUNGER_MID_MEAL.get());
    }

    /** Meals a day their timetable costs them. */
    public static double mealsPerDay(ServerLevel level, ConcordData data, VillagerRecord v) {
        return PayModule.perDay(workHours(level, data, v), skilled(v, true), skilled(v, false), ConcordConfig.hunger());
    }

    /** Hours a day their timetable has them at heavy work and at light (job blocks count as their workplace's profession). */
    static double[] workHours(ServerLevel level, ConcordData data, VillagerRecord v) {
        double heavy = 0, light = 0;
        if (Shifts.employed(data, v)) {
            Timetables.Timetable tt = Shifts.of(data, v);
            for (Timetables.Block b : tt.blocks()) {
                Professions.Profession p = Professions.byBlock(b.kind());
                if (b.kind().equals(Timetables.JOB)) {
                    BlockPos w = v.workplace();
                    if (w == null || !level.isLoaded(w)) continue;
                    p = Jobs.professionAt(level, w);
                }
                if (p == null) continue;
                int hours = Timetables.hours(b.mask() & ConcordConfig.window(p) & ~tt.mealMask());
                if (p.heavy()) heavy += hours;
                else light += hours;
            }
        }
        return new double[]{heavy, light};
    }

    public static double mealsPerDay(ServerLevel level, ConcordData data, Settlement s) {
        double n = 0;
        for (VillagerRecord v : data.villagersOf(s)) n += mealsPerDay(level, data, v);
        return n;
    }

    public static double hunger(MinecraftServer server, VillagerRecord v) {
        return EconomyData.get(server).villager(v.id()).hunger;
    }

    /** Who eats now: sittings whose clock hour has come round, or (with the clock stopped) everyone on a timer. */
    private static List<VillagerRecord> due(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se, long now) {
        boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        Sittings.Clock clock = new Sittings.Clock(Math.floorDiv(level.getDayTime(), 1000L), now, daylight,
                ConcordConfig.HUNGER_FALLBACK.get(), ConcordConfig.WAKE_HOUR.get(), ConcordConfig.HUNGER_MID_MEAL.get());
        Probe probe = Traces.probe();
        List<VillagerRecord> out = Sittings.due(new MealsOf(data, eco, s, se), clock, data.villagersOf(s), new Records(data, eco),
                probe, probe.enabled() ? s.id().toString() : null);
        if (!daylight) eco.setDirty(); // the still-clock timer may have started for someone
        return out;
    }

    // ---- the modules' view of the game ----

    /** Villager records as the economy's modules see them. */
    private record Records(ConcordData data, EconomyData eco) implements VillagerAccess<VillagerRecord> {
        @Override
        public String id(VillagerRecord v) {
            return v.id().toString();
        }

        @Override
        public long arrived(VillagerRecord v) {
            return v.arrivedGameTime();
        }

        @Override
        public HungerState hunger(VillagerRecord v) {
            return eco.villager(v.id());
        }

        @Override
        public int workMask(VillagerRecord v) {
            return Economy.workMask(data, v);
        }

        @Override
        public int meal(VillagerRecord v) {
            return Shifts.of(data, v).meal();
        }

        @Override
        public double[] meals(VillagerRecord v) {
            return v.meals();
        }

        @Override
        public void setMeals(VillagerRecord v, double[] meals) {
            data.setVillagerMeals(v, meals);
        }
    }

    /** A settlement's sitting clock, carry-over and policies. */
    private record MealsOf(ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) implements SettlementMeals {
        @Override
        public long hourIndex() {
            return se.hourIndex;
        }

        @Override
        public void setHourIndex(long index) {
            se.hourIndex = index;
            eco.setDirty();
        }

        @Override
        public double carryServings() {
            return se.carryServings;
        }

        @Override
        public void setCarryServings(double servings) {
            se.carryServings = servings;
        }

        @Override
        public double carryPoints() {
            return s.foodBalance();
        }

        @Override
        public void setCarryPoints(double points) {
            data.setMealState(s, s.lastMeal(), points);
        }

        @Override
        public String portioning() {
            return Policies.get(s.policies(), Policies.PORTIONING);
        }

        @Override
        public String foodOrder() {
            return Policies.get(s.policies(), Policies.FOOD_ORDER);
        }
    }

    /**
     * The settlement's stockpiles as a sitting's food: found when first asked for, then taken from.
     * A take logs the draw, then values it for the day's meal value, as eating always has.
     */
    private static final class Pantry implements FoodStore {
        private record Lot(Stockpile from, ItemStack item, double points, double portion) {
        }

        private final ServerLevel level;
        private final ConcordData data;
        private final EconomyData eco;
        private final Settlement s;
        private final SettlementEcon se;
        private final List<Lot> lots = new ArrayList<>();
        private Map<String, Long> stock;
        private ColonyEcon ce;
        final StringBuilder ate = new StringBuilder();
        /** Standard meals of each food taken. */
        final Map<String, Double> eaten = new HashMap<>();

        Pantry(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) {
            this.level = level;
            this.data = data;
            this.eco = eco;
            this.s = s;
            this.se = se;
        }

        @Override
        public List<Trace.Food> lots() {
            List<Trace.Food> out = new ArrayList<>();
            int index = 0;
            for (Stockpile sp : Logistics.sources(level, data, s, s.townHall())) {
                for (StockpileViewPayload.Entry e : sp.view().entries()) {
                    double pts = Meals.points(level, e.item());
                    if (e.count() > 0 && pts > 0) {
                        double portion = portion(level, data, s, e.item());
                        lots.add(new Lot(sp, e.item(), pts, portion));
                        out.add(new Trace.Food(index, id(e.item()), e.count(), pts, portion, plainness(e.item())));
                    }
                }
                index++;
            }
            stock = stock(level, data, s);
            ce = eco.colony(s.colonyId());
            return out;
        }

        /**
         * What the food eaten leaves (a bowl a stew) goes back: to the stockpile the food came from,
         * else any the Hall takes from, else it's left lying at the Hall.
         */
        private void washUp(Lot lot, ItemStack eaten) {
            ItemStack left = Meals.leaves(eaten);
            if (left.isEmpty()) return;
            left = left.copyWithCount(left.getCount() * eaten.getCount());
            int back = left.getCount();
            left = lot.from().insert(left);
            for (Stockpile sp : Logistics.sources(level, data, s, s.townHall())) {
                if (left.isEmpty()) break;
                if (sp != lot.from()) left = sp.insert(left);
            }
            stored(s, left.isEmpty() ? Meals.leaves(eaten) : left, back - left.getCount());
            if (!left.isEmpty()) {
                BlockPos at = s.townHall().above();
                net.minecraft.world.Containers.dropItemStack(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, left);
            }
        }

        @Override
        public Taken take(int i, int n) {
            Lot lot = lots.get(i);
            ItemStack got = lot.from().extract(lot.item(), n);
            int k = got.getCount();
            if (k <= 0) return new Taken(k, Double.NaN);
            drew(level.getServer(), s, lot.item(), k, EconomyData.MEAL);
            washUp(lot, got);
            double each = value(level, data, ce, s, stock, id(lot.item()));
            se.mealValue += k * each;
            se.mealMeals += k * lot.points() / mealPoints();
            eaten.merge(id(lot.item()), k * lot.points() / mealPoints(), Double::sum);
            if (ate.length() > 0) ate.append(", ");
            ate.append(k).append(" ").append(got.getHoverName().getString());
            return new Taken(k, each);
        }
    }

    // ---- portions ----

    /** Items of this food that make one serving: the Granary's portion, else a standard meal's nutrition. */
    public static double portion(ServerLevel level, ConcordData data, Settlement s, ItemStack food) {
        double pts = Meals.points(level, food);
        if (pts <= 0) return 0;
        if (granary(data, s)) {
            Double set = EconomyData.get(level.getServer()).settlement(s.id()).portions.get(id(food));
            if (set != null && set > 0) return set;
        }
        return standardPortion(level, food);
    }

    public static double standardPortion(ServerLevel level, ItemStack food) {
        double pts = Meals.points(level, food);
        return pts <= 0 ? 0 : mealPoints() / pts;
    }

    /** Sets a food's portion (items per serving, in half-item steps from 0.5 to 16). */
    public static void setPortion(MinecraftServer server, Settlement s, String item, double portion) {
        EconomyData eco = EconomyData.get(server);
        double p = Math.max(0.5, Math.min(16, Math.round(portion * 2) / 2.0));
        eco.settlement(s.id()).portions.put(item, p);
        eco.setDirty();
    }

    // ---- eating ----

    /** Low saturation for its nutrition first, so plain food goes before rich food. */
    static double plainness(ItemStack stack) {
        var f = stack.get(net.minecraft.core.component.DataComponents.FOOD);
        return f == null || f.nutrition() == 0 ? 0 : f.saturation() / f.nutrition();
    }

    /** Who ate their own food at a sitting left to the Hall, and what those who did wanted and had (standard meals). */
    private record Home(List<VillagerRecord> others, double wanted, double eaten, boolean short_) {
    }

    /** A villager's own food (what they've bought and not eaten). */
    static List<Larder.Food> larder(ServerLevel level, VillagerEcon ve) {
        List<Larder.Food> out = new ArrayList<>();
        ve.larder.forEach((item, n) -> {
            double meals = Meals.points(level, new ItemStack(item(item))) / mealPoints();
            if (n > 0 && meals > 0) out.add(new Larder.Food(item, n, meals));
        });
        return out;
    }

    /**
     * Those due with food enough of their own eat that. The rest are the Town Hall's to feed, for nothing, while it
     * serves meals and has any; else they make do with what they've got.
     */
    private static Home home(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se, List<VillagerRecord> due) {
        Hunger.Params p = ConcordConfig.hunger();
        boolean hall = !se.hallShut && servingsInStore(level, data, s) > 0;
        List<VillagerRecord> others = new ArrayList<>();
        double wanted = 0, eaten = 0;
        boolean shortOf = false;
        for (VillagerRecord v : due) {
            VillagerEcon ve = eco.villager(v.id());
            double want = Hunger.servings(ve.accrued, p);
            List<Larder.Food> foods = want <= 0 || !se.hallShut && ve.larder.isEmpty() ? List.of() : larder(level, ve);
            boolean enough = Larder.meals(foods) >= want - 1e-9;
            if (want <= 0 || !enough && hall || foods.isEmpty() && !se.hallShut) {
                others.add(v);
                continue;
            }
            double had = 0;
            Map<String, Integer> plate = Larder.eat(foods, want);
            Map<String, Double> eatenOf = new HashMap<>();
            for (Larder.Food f : foods) {
                int n = plate.getOrDefault(f.id(), 0);
                if (n <= 0) continue;
                had += n * f.meals();
                eatenOf.merge(f.id(), n * f.meals(), Double::sum);
                ve.larder.merge(f.id(), -n, (a, b) -> a + b > 0 ? a + b : null);
                se.mealValue += n * value(level, data, eco.colony(s.colonyId()), s, stock(level, data, s), f.id());
                se.mealMeals += n * f.meals();
                ItemStack left = Meals.leaves(new ItemStack(item(f.id())));
                if (!left.isEmpty()) Purses.keep(se, left.copyWithCount(left.getCount() * n)); // the bowl's the settlement's again
            }
            dined(level, ve, eatenOf);
            ve.setLastSitting(level.getGameTime());
            ve.accrued = Math.max(-0.5, ve.accrued - Math.max(want, had));
            ve.hunger = Math.max(p.floor(), ve.hunger - had);
            data.setVillagerMeals(v, dev.concord.sim.Loyalty.remember(v.meals(), Hunger.fed(had, want), ConcordConfig.MEAL_HISTORY.get()));
            ve.ownMeals += had;
            wanted += want;
            eaten += had;
            shortOf |= had < want - 1e-6;
        }
        return new Home(others, wanted, eaten, shortOf);
    }

    /** Remembers what a sitting's food was like: how good, and each kind there was a tenth or more of. */
    private static void dined(ServerLevel level, VillagerEcon ve, Map<String, Double> meals) {
        double total = 0, good = 0;
        for (double n : meals.values()) total += n;
        if (total <= 0) return;
        java.util.Set<String> kinds = new java.util.HashSet<>();
        for (Map.Entry<String, Double> e : meals.entrySet()) {
            good += e.getValue() * Meals.quality(level, new ItemStack(item(e.getKey())));
            if (e.getValue() >= total / 10) kinds.add(e.getKey());
        }
        ve.dined(good / total, kinds, ConcordConfig.MEAL_HISTORY.get());
    }

    /** Loyalty's food factor: how fed they've been, a little more for eating well. */
    public static double foodFactor(MinecraftServer server, VillagerRecord v) {
        VillagerEcon ve = EconomyData.get(server).villager(v.id());
        return dev.concord.sim.Fare.lift(dev.concord.sim.Loyalty.foodFactor(v.meals()), dev.concord.sim.Fare.eaten(ve.fare, ve.dishes));
    }

    private static void sitting(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se,
                                List<VillagerRecord> due) {
        Home home = home(level, data, eco, s, se, due);
        Pantry pantry = new Pantry(level, data, eco, s, se);
        Trace.Sitting t = Sittings.sit(new MealsOf(data, eco, s, se),
                new Sittings.Rules(level.getGameTime(), ConcordConfig.hunger(), mealPoints(), ConcordConfig.MEAL_HISTORY.get()),
                home.others(), new Records(data, eco), pantry, Traces.probe(), s.id().toString());
        for (int i = 0; i < home.others().size(); i++) {
            VillagerEcon ve = eco.villager(home.others().get(i).id());
            ve.hallMeals += t.diners().get(i).meals();
            if (t.diners().get(i).meals() > 0) dined(level, ve, pantry.eaten); // out of the one pot: the same for everyone
        }
        // And they drink, from the Hall's tanks (loyalty's first amenity; the sitting's own sums don't know of it).
        Water.drink(level, data, s, due, ConcordConfig.MEAL_HISTORY.get());
        eco.setDirty();
        double total = Sittings.wanted(t) + home.wanted(), given = Sittings.given(t) + home.eaten();
        // On the market history's clock (game time less the settlement's offset), so the lines meet its samples.
        se.meal(Math.floorDiv(level.getGameTime() - settlementOffset(s), 1000L), given);
        if (total <= 0) return; // nobody was hungry enough to sit down
        if (DebugLog.ENABLED) {
            if (home.wanted() > 0) DebugLog.log(level.getServer(), "meal", "ate " + fmt(home.eaten()) + " meals of their own of " + fmt(home.wanted()) + " wanted");
            if (Sittings.wanted(t) > 0) DebugLog.log(level.getServer(), "meal", "ate " + (pantry.ate.length() == 0 ? "nothing" : pantry.ate));
        }
        if (Sittings.wentShort(t) || home.short_()) {
            Villagers.tellOwner(level, data, s, Component.translatable("concord.meals.short", s.name(),
                    Math.round(Math.min(1, given / total) * 100)).withStyle(ChatFormatting.GOLD));
        }
    }

    // ---- stock, demand, value ----

    /** Stockpile contents per settlement, re-scanned at most every STOCK_TTL ticks and nudged by known draws and harvests in between. */
    private record StockCache(long at, Map<String, Long> counts, long coins) {
    }

    private static final Map<UUID, StockCache> STOCK = new HashMap<>();
    private static final long STOCK_TTL = 200;

    /** What the settlement's stockpiles hold, by item id (cached: may be up to 10 s behind changes made by hand). */
    public static Map<String, Long> stock(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        StockCache c = STOCK.get(s.id());
        if (c != null && now >= c.at() && now - c.at() < STOCK_TTL) return c.counts();
        Map<String, Long> out = new HashMap<>();
        long coins = 0;
        for (Stockpile sp : Stockpile.of(level, data, s)) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                out.merge(id(e.item()), e.count(), Long::sum);
                if (Mint.own(s, e.item())) coins += e.count();
            }
        }
        STOCK.put(s.id(), new StockCache(now, out, coins));
        return out;
    }

    /** How many of the settlement's own coins its stockpiles hold (as {@link #stock}: cached with it). */
    public static long treasury(ServerLevel level, ConcordData data, Settlement s) {
        stock(level, data, s);
        return STOCK.get(s.id()).coins();
    }

    private static final Map<UUID, StockCache> PANTRY = new HashMap<>();

    /**
     * What the stockpiles the Town Hall takes from hold: all the settlement's stock while they act
     * as one, else just those on the Hall's list (scanned at most every STOCK_TTL ticks).
     */
    public static Map<String, Long> pantry(ServerLevel level, ConcordData data, Settlement s) {
        if (Logistics.pooled(level, data, s.townHall())) return stock(level, data, s);
        long now = level.getGameTime();
        StockCache c = PANTRY.get(s.id());
        if (c != null && now >= c.at() && now - c.at() < STOCK_TTL) return c.counts();
        Map<String, Long> out = new HashMap<>();
        for (Stockpile sp : Logistics.sources(level, data, s, s.townHall())) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) out.merge(id(e.item()), e.count(), Long::sum);
        }
        PANTRY.put(s.id(), new StockCache(now, out, 0));
        return out;
    }

    /** The Hall's links changed: count its stock afresh. */
    static void forgetPantry(Settlement s) {
        PANTRY.remove(s.id());
    }

    private static void nudge(Settlement s, String item, long delta) {
        StockCache c = STOCK.get(s.id());
        if (c != null) c.counts().merge(item, delta, (a, b) -> Math.max(0, a + b));
    }

    /** Daily demand for an item, by kind (meal, wage, use): the rolling average, or today's if there's none yet. */
    public static double[] demand(SettlementEcon se, String item) {
        double[] avg = se.demand.get(item);
        if (avg != null) return avg.clone();
        double[] today = se.today.get(item);
        return today == null ? new double[3] : today.clone();
    }

    public static double demandPerDay(SettlementEcon se, String item) {
        double[] d = demand(se, item);
        return d[0] + d[1] + d[2];
    }

    /** Stock as scarcity sees it: averaged over about a day, so meal times don't swing prices (the count now until there's an average). */
    public static double smoothedStock(SettlementEcon se, Map<String, Long> stock, String item) {
        return MarketModule.smoothedStock(se.stockAvg, stock, item);
    }

    public static double scarcity(SettlementEcon se, Map<String, Long> stock, String item) {
        return MarketModule.scarcity(item, smoothedStock(se, stock, item), demandPerDay(se, item), ConcordConfig.market());
    }

    /** An item's value in labour-hours: its labour per unit times its scarcity here. */
    public static double value(ServerLevel level, ConcordData data, ColonyEcon ce, Settlement s, Map<String, Long> stock, String item) {
        SettlementEcon se = EconomyData.get(level.getServer()).settlement(s.id());
        return labour(level, ce, item) * scarcity(se, stock, item);
    }

    /** Whether villagers' work is behind an item's labour value (rather than a recipe or the base value). */
    public static boolean worked(ColonyEcon ce, String item) {
        return LabourModule.worked(ce.labour.get(item));
    }

    /** Labour-hours per unit: from villagers' work, else what a recipe's inputs took, else a base value. */
    public static double labour(ServerLevel level, ColonyEcon ce, String item) {
        return LabourValue.of(ce.labour, ce.cache, new RecipeBook(level, ce), item);
    }

    /** Whether villagers' work is anywhere behind an item's labour value (directly or in its recipe's inputs). */
    public static boolean workedChain(ColonyEcon ce, String id) {
        return LabourValue.workedChain(ce.labour, ce.cache, id);
    }

    private static final String FLOUR = "concord:flour", DOUGH = "concord:dough", BREAD = "minecraft:bread";

    /** Items as labour values see them: recipes (crafting and cooking), what workshops process, whether villagers eat them, base values. */
    public record RecipeBook(ServerLevel level, ColonyEcon ce) implements LabourValue.Book {
        @Override
        public Map<String, Double> inputs(String id) {
            double[] l = ce.labour.get(id);
            Map<String, Double> used = ce.inputs.get(id);
            if (used == null || l == null || l[1] <= 1e-3) return Map.of();
            Map<String, Double> each = new HashMap<>();
            used.forEach((in, n) -> each.put(in, n / l[1]));
            return each;
        }

        @Override
        public List<LabourValue.Recipe> recipes(String id) {
            List<LabourValue.Recipe> out = new ArrayList<>();
            ItemStack left = new ItemStack(item(id)).getCraftingRemainingItem();
            String kept = left.isEmpty() ? null : Economy.id(left);
            for (Recipe<?> r : recipesFor(level).getOrDefault(item(id), List.of())) {
                List<List<String>> ins = new ArrayList<>();
                for (Ingredient in : r.getIngredients()) {
                    if (in.isEmpty()) continue;
                    List<String> options = new ArrayList<>();
                    for (ItemStack opt : in.getItems()) options.add(Economy.id(opt));
                    if (kept != null && options.contains(kept)) continue; // the bowl it's served in comes back
                    ins.add(options);
                }
                out.add(new LabourValue.Recipe(r.getResultItem(level.registryAccess()).getCount(), ins));
            }
            return out;
        }

        @Override
        public boolean edible(String id) {
            ItemStack stack = new ItemStack(item(id));
            var food = stack.isEmpty() ? null : stack.get(net.minecraft.core.component.DataComponents.FOOD);
            return food != null && Meals.points(level, stack) > 0;
        }

        /** Flour is milled from wheat, kneaded into dough, and bread baked from the dough over fuel, by Baking's standard rules. */
        @Override
        public LabourValue.Process process(String id) {
            dev.concord.sim.Baking.Rules r = dev.concord.settlement.Processes.baking();
            // A barrel: its wood and hoops (made at the Workbench, no one's hours); a full one, its liquid by the kg alone.
            if (id.equals(Barrels.EMPTY)) {
                return new LabourValue.Process(0, List.of(new LabourValue.Input(List.of("minecraft:oak_planks", "minecraft:spruce_planks", "minecraft:birch_planks"), 6),
                        new LabourValue.Input(List.of("minecraft:iron_ingot"), 1)));
            }
            String full = Barrels.fluidOf(id);
            if (full != null) {
                return new LabourValue.Process(0, List.of(new LabourValue.Input(List.of(fluid(full)), Barrels.kg(full))));
            }
            // A still's cuts and pitch: the tar that went into them, kg for kg, and the stillmen's hours (none for one running itself).
            if (id.equals(dev.concord.settlement.TarStills.PITCH) || (id.startsWith("fluid:") && dev.concord.sim.TarStill.CUTS.contains(id.substring(6)))) {
                return new LabourValue.Process(0, List.of(new LabourValue.Input(List.of(fluid(dev.concord.sim.flows.Fluid.TAR.name())), 1)));
            }
            if (id.equals(FUEL)) {
                return new LabourValue.Process(0, List.of(new LabourValue.Input(List.of(Economy.id(net.minecraft.world.item.Items.CHARCOAL), Economy.id(net.minecraft.world.item.Items.COAL)), 1)));
            }
            // A log of whichever kinds are felled here (a charred one no longer says what it was).
            if (id.equals(LOG)) {
                List<String> felled = new ArrayList<>();
                for (String made : ce.labour.keySet()) {
                    if (worked(ce, made) && new ItemStack(item(made)).is(net.minecraft.tags.ItemTags.LOGS)) felled.add(made);
                }
                return new LabourValue.Process(0, List.of(new LabourValue.Input(felled.isEmpty() ? List.of("minecraft:oak_log") : felled, 1)));
            }
            if (id.equals(FLOUR)) {
                return new LabourValue.Process(r.millTicks() / 1000.0, List.of(new LabourValue.Input(List.of(Economy.id(net.minecraft.world.item.Items.WHEAT)), 1)));
            }
            if (id.equals(DOUGH)) {
                double knead = dev.concord.settlement.Processes.spec(dev.concord.block.KneadingTroughBlockEntity.ID,
                        dev.concord.sim.process.Recipe.Kind.WORKER, new dev.concord.sim.process.Batches.Spec(new int[]{3}, new int[]{1}, 30, 0)).time();
                return new LabourValue.Process(knead / 1000.0, List.of(new LabourValue.Input(List.of(FLOUR), r.flourPerLoaf())));
            }
            if (id.equals(BREAD)) {
                // Fuel by the loaf: coal or charcoal, whichever is cheaper here.
                double fuel = r.burnPerLoaf() / (double) Math.max(1, Fuels.burn(net.minecraft.world.item.Items.CHARCOAL));
                return new LabourValue.Process(r.bakeTicks() / 1000.0, List.of(new LabourValue.Input(List.of(DOUGH), 1),
                        new LabourValue.Input(List.of(Economy.id(net.minecraft.world.item.Items.CHARCOAL), Economy.id(net.minecraft.world.item.Items.COAL)), fuel)));
            }
            return null;
        }

        /** Food nobody here made is worth a base value by its full nutrition (so cooking can't make it cheaper). */
        @Override
        public double base(String id) {
            if (id.startsWith("fluid:")) return 0; // a liquid no one's work is behind (water from a well, tar from a test source) costs nothing
            if (!edible(id)) return ConcordConfig.BASE_ITEM_HOURS.get();
            var food = new ItemStack(item(id)).get(net.minecraft.core.component.DataComponents.FOOD);
            return food.nutrition() / mealPoints() * ConcordConfig.BASE_MEAL_HOURS.get();
        }
    }

    private static Map<Item, List<Recipe<?>>> recipesFor(ServerLevel level) {
        if (recipes != null) return recipes;
        Map<Item, List<Recipe<?>>> out = new HashMap<>();
        for (RecipeHolder<?> h : level.getRecipeManager().getRecipes()) {
            Recipe<?> r = h.value();
            RecipeType<?> t = r.getType();
            if (t != RecipeType.CRAFTING && t != RecipeType.SMELTING && t != RecipeType.SMOKING && t != RecipeType.CAMPFIRE_COOKING) continue;
            ItemStack res = r.getResultItem(level.registryAccess());
            if (res.isEmpty()) continue;
            out.computeIfAbsent(res.getItem(), k -> new ArrayList<>()).add(r);
        }
        recipes = out;
        return out;
    }

    /** The value of a standard meal here: from today's meals, else from the food in store. */
    public static double mealValue(ServerLevel level, ConcordData data, Settlement s) {
        EconomyData eco = EconomyData.get(level.getServer());
        SettlementEcon se = eco.settlement(s.id());
        return PayModule.mealValue(se.mealValue, se.mealMeals, () -> storeMealValue(level, data, eco, s));
    }

    private static double storeMealValue(ServerLevel level, ConcordData data, EconomyData eco, Settlement s) {
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = stock(level, data, s);
        return PayModule.storeMealValue(stock, item -> Meals.points(level, new ItemStack(item(item))),
                item -> value(level, data, ce, s, stock, item), mealPoints(), ConcordConfig.BASE_MEAL_HOURS.get());
    }

    // ---- days closing ----

    /** The colony's day closes: labour per unit rolls on, and each worker's value made for the day is counted. */
    private static void closeColonyDay(MinecraftServer server, ConcordData data, EconomyData eco, Colony c, ColonyEcon ce, long day) {
        LabourModule.settleSeeds(ce.labour, eco.mainCrops);
        LabourModule.close(new Books(server.overworld(), data, eco, c, ce), day, ConcordConfig.DEMAND_WEIGHT.get(), Traces.probe(),
                server.overworld().getGameTime(), c.id().toString());
    }

    /** A colony's labour books, for its day close. */
    private record Books(ServerLevel level, ConcordData data, EconomyData eco, Colony c, ColonyEcon ce) implements ColonyLabour {
        public long day() {
            return ce.day;
        }

        public void setDay(long day) {
            ce.day = day;
            eco.setDirty();
        }

        public Map<String, double[]> labour() {
            return ce.labour;
        }

        public Map<String, double[]> today() {
            return ce.today;
        }

        public Map<Long, FarmDay> farms() {
            return ce.farms;
        }

        public Map<String, Map<String, Double>> inputs() {
            return ce.inputs;
        }

        public Map<Long, dev.concord.sim.econ.ColonyLabour.Waiting> waiting() {
            return ce.waiting;
        }

        public Map<String, Double> mixShares(long farm) {
            for (Settlement s : data.settlementsOf(c)) {
                Map<String, Integer> mix = data.cropMix(s.dimension(), BlockPos.of(farm));
                if (mix.isEmpty()) continue;
                return LabourModule.mixShares(mix, seed -> eco.mainCrops.getOrDefault(seed, seed));
            }
            return Map.of();
        }

        public boolean crop(String item) {
            return eco.mainCrops.containsValue(item);
        }

        public double labourOf(String item) {
            return Economy.labour(level, ce, item);
        }

        public double addedOf(String item) {
            return LabourValue.added(ce.labour, ce.cache, new RecipeBook(level, ce), item);
        }

        public void labourChanged() {
            ce.cache.clear();
        }

        public List<UUID> villagers() {
            List<UUID> out = new ArrayList<>();
            for (Settlement s : data.settlementsOf(c)) for (VillagerRecord v : data.villagersOf(s)) out.add(v.id());
            return out;
        }

        public ValueState value(UUID villager) {
            return eco.villager(villager);
        }
    }

    /** A settlement's day closes: demand rolls on, then payday, then the birth check. */
    private static void closeDay(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se, boolean payday) {
        MarketModule.closeDemand(se.demand, se.today, ConcordConfig.DEMAND_WEIGHT.get(), Traces.probe(), level.getGameTime(),
                s.id().toString(), se.day);
        if (payday) {
            record(level, data, eco, s, se);
            double paid = payday(level, data, eco, s, se);
            Markets.closeDay(level, data, eco, s, se, paid);
            Births.close(level, data, eco, s, se);
        }
        se.today.clear();
        se.struck = 0;
        se.mealValue = 0;
        se.mealMeals = 0;
    }

    /** One sample of an item's market here: stock, demand a day, cover (NaN without demand), labour, scarcity, value. */
    private static float[] sample(ServerLevel level, ColonyEcon ce, SettlementEcon se, Map<String, Long> stock, String item) {
        float[] v = new float[dev.concord.sim.History.STATS];
        double have = stock.getOrDefault(item, 0L);
        double perDay = demandPerDay(se, item);
        double labour = labour(level, ce, item), scarcity = scarcity(se, stock, item);
        v[dev.concord.sim.History.STOCK] = (float) have;
        v[dev.concord.sim.History.DEMAND] = (float) perDay;
        v[dev.concord.sim.History.COVER] = perDay > 0 ? (float) Market.cover(have, perDay) : Float.NaN;
        v[dev.concord.sim.History.LABOUR] = (float) labour;
        v[dev.concord.sim.History.SCARCITY] = (float) scarcity;
        v[dev.concord.sim.History.VALUE] = (float) (labour * scarcity);
        return v;
    }

    /** Whether an item moves here: in demand, drawn today, or made by the colony's villagers. */
    private static boolean moving(ColonyEcon ce, SettlementEcon se, String item) {
        return demandPerDay(se, item) > 0 || se.today.containsKey(item) || worked(ce, item);
    }

    /** The hourly sample: every tracked item, plus any newly moving one while there's room. */
    private static void sampleHour(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) {
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = held(level, data, s);
        Probe probe = Traces.probe();
        List<Trace.AvgRow> avgRows = probe.enabled() ? new ArrayList<>() : null;
        List<Trace.SampleRow> sampleRows = probe.enabled() ? new ArrayList<>() : null;
        MarketModule.averageStock(se.stockAvg, stock, se.demand, avgRows);
        dev.concord.sim.History h = se.history;
        h.setDays(ConcordConfig.HISTORY_DAYS.get());
        Set<String> items = new HashSet<>(h.tracks.keySet());
        for (String k : stock.keySet()) if (moving(ce, se, k)) items.add(k);
        for (String k : se.demand.keySet()) items.add(k);
        for (String k : se.today.keySet()) items.add(k);
        int cap = ConcordConfig.HISTORY_ITEMS.get();
        for (String item : items) {
            dev.concord.sim.History.Track t = h.track(item, se.day, cap);
            if (t == null) continue;
            if (moving(ce, se, item)) t.lastActive = se.day;
            h.putHour(t, sample(level, ce, se, stock, item));
            if (sampleRows != null) {
                sampleRows.add(new Trace.SampleRow(item, stock.getOrDefault(item, 0L), smoothedStock(se, stock, item),
                        demandPerDay(se, item), labour(level, ce, item), scarcity(se, stock, item)));
            }
        }
        eco.setDirty();
        if (probe.enabled()) {
            sampleRows.sort(Comparator.comparing(Trace.SampleRow::item));
            probe.emit(new Trace.StockHour(level.getGameTime(), s.id().toString(), h.lastHour, MarketModule.STOCK_WEIGHT, avgRows,
                    sampleRows));
        }
    }

    /** The daily point, at the day's close: each tracked item's mean over the day's hourly samples. Items idle for the whole history drop out. */
    private static void record(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) {
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = held(level, data, s);
        dev.concord.sim.History h = se.history;
        h.setDays(ConcordConfig.HISTORY_DAYS.get());
        if (!h.startDay(se.day)) return;
        for (Map.Entry<String, dev.concord.sim.History.Track> e : h.tracks.entrySet()) {
            float[] mean = h.dayMean(e.getKey(), se.day); // how the day went, not how its close looked
            h.putDay(e.getValue(), mean != null ? mean : sample(level, ce, se, stock, e.getKey()));
        }
        h.prune(se.day);
        eco.setDirty();
    }

    /** Their profession, from where they work: "farmer", "scholar", "miner", "workshop", or null without work. */
    public static String profession(ServerLevel level, ConcordData data, VillagerRecord v) {
        List<BlockPos> places = Shifts.placesOf(data, v);
        if (places.isEmpty()) return null;
        BlockPos first = places.get(0);
        if (!level.isLoaded(first)) return null;
        return Jobs.professionAt(level, first).id();
    }

    public static boolean wanted(String profession, ItemStack stack) {
        if (profession == null) return false;
        return stack.is(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("concord", "wants/" + profession)));
    }

    static PayModule.Rules payRules() {
        return new PayModule.Rules(ConcordConfig.hunger(), ConcordConfig.WAGE_SHARE.get(), ConcordConfig.WAGE_UNWANTED.get(),
                ConcordConfig.PAY_CAP.get(), ConcordConfig.PAY_HISTORY.get());
    }

    /** What one villager is owed and gets, before the basket: subsistence, the going wage, and meals' share. */
    public static PayModule.Owed owed(ServerLevel level, ConcordData data, VillagerRecord v, double mealValue) {
        VillagerEcon ve = EconomyData.get(level.getServer()).villager(v.id());
        EconomyData eco = EconomyData.get(level.getServer());
        double made = PayModule.made(v, data.settlement(v.settlementId()).map(data::villagersOf).orElse(List.of()),
                x -> profession(level, data, x), x -> eco.villager(x.id()).valueMade);
        return PayModule.owed(mealsPerDay(level, data, v), mealValue, made, v.meals(), ve.given(), payRules());
    }

    /** Pays everyone: the part of the coin owed that there was to pay (1: all of it, or none's owed). */
    private static double payday(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) {
        Paying p = new Paying(level, data, eco, s, se, eco.colony(s.colonyId()), stock(level, data, s),
                Logistics.sources(level, data, s, s.townHall()));
        for (VillagerRecord v : data.villagersOf(s)) eco.villager(v.id()).paid = 0;
        Trace.Payday pd = PayModule.payday(p, payRules(), level.getGameTime(), s.id().toString(), Traces.probe());
        for (VillagerRecord v : data.villagersOf(s)) {
            VillagerEcon ve = eco.villager(v.id());
            ve.given = ve.given();
            ve.hallMeals = ve.ownMeals = 0;
        }
        eco.setDirty();
        StringBuilder log = new StringBuilder();
        Map<String, String> names = new HashMap<>();
        for (VillagerRecord v : data.villagersOf(s)) names.put(v.id().toString(), v.name());
        for (Trace.Pay pay : pd.pays()) {
            if (log.length() > 0) log.append(", ");
            log.append(names.get(pay.villager())).append(" ").append(fmt(pay.mealsPaid() + pay.basketValue())).append("/")
                    .append(fmt(pay.going())).append(" h");
        }
        DebugLog.log(level.getServer(), "pay", s.name() + ": payday (meal worth " + fmt(pd.mealValue().value()) + " h) → " + log);
        double owed = 0, got = 0;
        for (Trace.Pay pay : pd.pays()) for (Trace.BasketLine l : pay.basket()) if (l.item().equals(Mint.COPPER)) {
            owed += l.count();
            got += l.got();
        }
        return owed > 0 ? got / owed : 1;
    }

    /**
     * A settlement at payday. The stock counts and stockpiles are read up front (the counts are the
     * cached ones, which wage draws nudge as they go).
     */
    private record Paying(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se, ColonyEcon ce,
                          Map<String, Long> stock, List<Stockpile> stockpiles) implements Payroll<VillagerRecord> {
        public double drawnValue() {
            return se.mealValue;
        }

        public double drawnMeals() {
            return se.mealMeals;
        }

        public double storeMealValue() {
            return Economy.storeMealValue(level, data, eco, s);
        }

        public List<VillagerRecord> villagers() {
            return data.villagersOf(s);
        }

        public String id(VillagerRecord v) {
            return v.id().toString();
        }

        public long arrived(VillagerRecord v) {
            return v.arrivedGameTime();
        }

        public PayState pay(VillagerRecord v) {
            return eco.villager(v.id());
        }

        public double[] meals(VillagerRecord v) {
            return v.meals();
        }

        @Override
        public double given(VillagerRecord v) {
            return eco.villager(v.id()).given();
        }

        public String profession(VillagerRecord v) {
            return Economy.profession(level, data, v);
        }

        public double[] workHours(VillagerRecord v) {
            return Economy.workHours(level, data, v);
        }

        public long farmWorked(VillagerRecord v) {
            return skilled(v, true);
        }

        public long studyWorked(VillagerRecord v) {
            return skilled(v, false);
        }

        @Override
        public List<PayModule.Line> wages(VillagerRecord v, String profession, PayModule.Owed owed) {
            Integer coins = se.coinWages.get(profession);
            if (coins == null) return wages(profession);
            int n = coins == Wages.AUTO ? Wages.auto(level, ce, owed, Purses.count(eco.villager(v.id()))) : coins;
            return n > 0 ? List.of(new PayModule.Line(Mint.COPPER, n)) : List.of();
        }

        @Override
        public boolean shared(String item) {
            return Mint.coin(item);
        }

        @Override
        public long available(String item) {
            return Purses.held(s, stockpiles);
        }

        public List<PayModule.Line> wages(String profession) {
            List<PayModule.Line> out = new ArrayList<>();
            for (EconomyData.WageLine l : se.wages.getOrDefault(profession, List.of())) out.add(new PayModule.Line(l.item(), l.count()));
            return out;
        }

        @Override
        public int take(VillagerRecord v, String item, int count) {
            if (!Mint.coin(item)) return take(item, count);
            int got = Purses.pay(level, s, stockpiles, v, count);
            eco.villager(v.id()).paid += got;
            return got;
        }

        public int take(String item, int count) {
            ItemStack want = new ItemStack(item(item));
            if (want.isEmpty()) return -1;
            int left = count;
            for (Stockpile sp : stockpiles) {
                if (left <= 0) break;
                left -= sp.extract(want, left).getCount();
            }
            int got = count - left;
            drew(level.getServer(), s, want, got, EconomyData.WAGE);
            return got;
        }

        public double value(String item) {
            if (Mint.coin(item)) return coinValue(level, data, s);
            return Economy.value(level, data, ce, s, stock, item);
        }

        public boolean wanted(String profession, String item) {
            return Mint.coin(item) || Economy.wanted(profession, new ItemStack(item(item)));
        }
    }

    /**
     * What a coin's worth as pay (hours): what it takes to make, less by what people have lately gone
     * without at the market, down to what an unwanted good counts for (all the way with no market to spend it at).
     */
    public static double coinValue(ServerLevel level, ConcordData data, Settlement s) {
        EconomyData eco = EconomyData.get(level.getServer());
        double got = Markets.working(level, data, s) ? eco.settlement(s.id()).coinGot : 0, least = ConcordConfig.WAGE_UNWANTED.get();
        return Markets.made(level, eco.colony(s.colonyId())) * (least + (1 - least) * got);
    }

    /** Recent pay against the going wage: the average of recent paydays (1 before the first). */
    public static double payFactor(MinecraftServer server, VillagerRecord v) {
        return Market.payFactor(EconomyData.get(server).villager(v.id()).pay);
    }

    /** Finances (loyalty's factor, and how freely they spend): recent pay, and the days of food their purse would buy. */
    public static double finances(ServerLevel level, ConcordData data, VillagerRecord v) {
        return dev.concord.sim.Finances.factor(payFactor(level.getServer(), v), savings(level, data, v));
    }

    /** Days of food the coins in a villager's purse would buy, by the cheapest meal sold here (0 where no market sells any). */
    public static double savings(ServerLevel level, ConcordData data, VillagerRecord v) {
        int coins = Purses.count(EconomyData.get(level.getServer()).villager(v.id()));
        if (coins <= 0) return 0;
        double meal = data.settlement(v.settlementId()).map(s -> Markets.mealPrice(level, data, s)).orElse(-1.0);
        return meal <= 0 ? 0 : coins / meal / Math.max(0.1, mealsPerDay(level, data, v));
    }

    public static EconomyData.Payslip slip(MinecraftServer server, VillagerRecord v) {
        return EconomyData.get(server).villager(v.id()).slip;
    }

    /** All the food the settlement has, in servings: the Hall's, what's on its markets' shelves, and what people have at home. */
    public static double servingsHeld(ServerLevel level, ConcordData data, Settlement s) {
        double total = servingsInStore(level, data, s);
        Map<String, Long> shelves = new HashMap<>();
        Markets.shelved(level, data, s, shelves);
        for (Map.Entry<String, Long> e : shelves.entrySet()) total += e.getValue() * Meals.points(level, new ItemStack(item(e.getKey()))) / mealPoints();
        EconomyData eco = EconomyData.get(level.getServer());
        for (VillagerRecord v : data.villagersOf(s)) total += Larder.meals(larder(level, eco.villager(v.id())));
        return total;
    }

    /** Days a villager's own food would last them. */
    public static double larderDays(ServerLevel level, ConcordData data, VillagerRecord v) {
        return Larder.meals(larder(level, EconomyData.get(level.getServer()).villager(v.id()))) / Math.max(0.1, mealsPerDay(level, data, v));
    }

    /** Servings in store: each food over its portion, plus what's carried over. */
    public static double servingsInStore(ServerLevel level, ConcordData data, Settlement s) {
        SettlementEcon se = EconomyData.get(level.getServer()).settlement(s.id());
        double total = se.carryServings < 0 ? s.foodBalance() / mealPoints() : se.carryServings;
        for (Map.Entry<String, Long> e : pantry(level, data, s).entrySet()) {
            if (e.getValue() <= 0) continue;
            double portion = portion(level, data, s, new ItemStack(item(e.getKey())));
            if (portion > 0) total += e.getValue() / portion;
        }
        return total;
    }

    static String fmt(double v) {
        if (v == Math.floor(v) && Math.abs(v) < 1e9) return String.valueOf((long) v);
        return String.format(java.util.Locale.ROOT, Math.abs(v) < 1 ? "%.2f" : "%.1f", v);
    }
}
