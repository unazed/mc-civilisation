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
import dev.concord.sim.Loyalty;
import dev.concord.sim.Market;
import dev.concord.sim.Patches;
import dev.concord.sim.Policies;
import dev.concord.sim.Portioning;
import dev.concord.sim.Techs;
import dev.concord.sim.Timetables;
import dev.concord.sim.econ.Probe;
import dev.concord.sim.econ.Trace;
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
    public static final String RESEARCH = "concord:research";
    private static final String GRANARY = "granary";

    /** A crop's seed to the item it's grown for, learnt from harvests (vanilla's known up front). */
    private static final Map<String, String> MAIN = new HashMap<>(Map.of(
            "minecraft:wheat_seeds", "minecraft:wheat", "minecraft:beetroot_seeds", "minecraft:beetroot",
            "minecraft:carrot", "minecraft:carrot", "minecraft:potato", "minecraft:potato"));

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
        return data.colony(s.colonyId()).map(c -> c.research().done().contains(GRANARY)).orElse(false);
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

    /** A farmer worked a farm for some ticks. */
    public static void farmWork(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos farm, long ticks) {
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(farm.asLong(), k -> new FarmDay());
        f.ticks += ticks;
        f.weight.merge(v.id(), ticks * Techs.skill(v.worked(Jobs.FARMER)).multiplier * Productivity.multiplier(v), Double::sum);
    }

    /** A crop was harvested at a farm (drops counted before they went into the stockpiles). */
    public static void harvested(MinecraftServer server, Settlement s, BlockPos farm, BlockState crop, List<ItemStack> drops) {
        String seed = id(crop.getBlock().asItem());
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack d : drops) if (!d.isEmpty()) counts.merge(id(d), d.getCount(), Integer::sum);
        counts.forEach((item, n) -> nudge(s, item, n));
        Probe probe = Traces.probe();
        List<Trace.Weighted> dropped = probe.enabled() ? weighted(counts) : null;
        if (counts.size() > 1) counts.remove(seed); // the seeds are a by-product unless it's all there is
        if (probe.enabled()) {
            probe.emit(new Trace.Harvest(server.overworld().getGameTime(), s.id().toString(), farm.asLong(), seed, dropped, weighted(counts)));
        }
        if (counts.isEmpty()) return;
        MAIN.putIfAbsent(seed, counts.keySet().iterator().next());
        FarmDay f = EconomyData.get(server).colony(s.colonyId()).farms.computeIfAbsent(farm.asLong(), k -> new FarmDay());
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

    // ---- the tick (from Meals, for a loaded settlement) ----

    /** Each colony closes its day within the first 100 ticks of the game day, each settlement within the next 200: spread out by id. */
    static long colonyOffset(UUID colony) {
        return Math.floorMod(colony.hashCode(), 100);
    }

    static long settlementOffset(Settlement s) {
        return 100 + Math.floorMod(s.id().hashCode(), 200);
    }

    public static void tick(ServerLevel level, ConcordData data, Settlement s, boolean pass) {
        EconomyData eco = EconomyData.get(level.getServer());
        SettlementEcon se = eco.settlement(s.id());
        long now = level.getGameTime();
        data.colony(s.colonyId()).ifPresent(c -> {
            ColonyEcon ce = eco.colony(c.id());
            long cday = Math.floorDiv(now - colonyOffset(c.id()), 24000L);
            if (ce.day != cday) closeColonyDay(level.getServer(), data, eco, c, ce, cday);
        });
        long offset = settlementOffset(s);
        long day = Math.floorDiv(now - offset, 24000L);
        if (se.day != day) {
            closeDay(level, data, eco, s, se, se.day >= 0);
            se.day = day;
            eco.setDirty();
        }
        long hour = Math.floorDiv(now - offset, 1000L);
        if (se.history.startHour(hour)) sampleHour(level, data, eco, s, se);
        if (pass) {
            accrue(level, data, eco, s);
            if (now % 2400 == 0) {
                eco.prune(data);
                STOCK.keySet().removeIf(id -> data.settlement(id).isEmpty());
            }
        }
        List<VillagerRecord> due = due(level, data, eco, s, se, now);
        if (!due.isEmpty()) sitting(level, data, eco, s, se, due);
    }

    // ---- hunger ----

    private static void accrue(ServerLevel level, ConcordData data, EconomyData eco, Settlement s) {
        Hunger.Params p = ConcordConfig.hunger();
        long now = level.getGameTime();
        Probe probe = Traces.probe();
        for (VillagerRecord v : data.villagersOf(s)) {
            VillagerEcon ve = eco.villager(v.id());
            long farm = v.worked(Jobs.FARMER), study = v.worked(Research.SCHOLAR);
            long updated0 = ve.updated, farmMark0 = ve.farmMark, studyMark0 = ve.studyMark;
            double hunger0 = ve.hunger, accrued0 = ve.accrued;
            if (ve.updated >= 0 && now - ve.updated <= 2000 && now > ve.updated) {
                long elapsed = now - ve.updated;
                long df = Math.max(0, Math.min(elapsed, farm - ve.farmMark));
                long ds = Math.max(0, Math.min(elapsed - df, study - ve.studyMark));
                long free = elapsed - df - ds;
                double more = Hunger.amount(df / 1000.0, ds / 1000.0, free / 1000.0,
                        Techs.skill(farm).multiplier, Techs.skill(study).multiplier, p);
                ve.hunger = Hunger.bound(ve.hunger + more, p);
                ve.accrued = Math.min(p.cap(), ve.accrued + more);
            }
            // A first look, or the Town Hall was unloaded (time stood still): start counting from now.
            ve.updated = now;
            ve.farmMark = farm;
            ve.studyMark = study;
            if (probe.enabled()) {
                probe.emit(new Trace.HungerStep(now, s.id().toString(), v.id().toString(), updated0, farm, farmMark0, study,
                        studyMark0, hunger0, accrued0, ve.hunger, ve.accrued));
            }
        }
        eco.setDirty();
    }

    /** The hours their timetable has them working (a mask), or 0 if they have no work. */
    static int workMask(ConcordData data, VillagerRecord v) {
        if (!Shifts.employed(data, v)) return 0;
        int farm = ConcordConfig.window(Timetables.FARM), study = ConcordConfig.window(Timetables.STUDY);
        int m = 0;
        for (Timetables.Block b : Shifts.of(data, v).blocks()) m |= Timetables.effective(b, farm, study);
        return m;
    }

    /** The sittings a timetable gives whoever keeps it (every block's hours that count, as if they had work for each). */
    public static List<Hunger.Sitting> sittings(Timetables.Timetable t) {
        int farm = ConcordConfig.window(Timetables.FARM), study = ConcordConfig.window(Timetables.STUDY);
        int m = 0;
        for (Timetables.Block b : t.blocks()) m |= Timetables.effective(b, farm, study);
        return Hunger.sittings(m, ConcordConfig.DAY_START.get(), 18, ConcordConfig.HUNGER_MID_MEAL.get());
    }

    /** Clock hours of their sittings. */
    public static List<Integer> slots(ConcordData data, VillagerRecord v) {
        int wake = ConcordConfig.DAY_START.get();
        return Hunger.slots(workMask(data, v), wake, 18, ConcordConfig.HUNGER_MID_MEAL.get());
    }

    /** Meals a day their timetable costs them. */
    public static double mealsPerDay(ServerLevel level, ConcordData data, VillagerRecord v) {
        double[] h = workHours(level, data, v);
        return Hunger.perDay(h[0], h[1], Techs.skill(v.worked(Jobs.FARMER)).multiplier,
                Techs.skill(v.worked(Research.SCHOLAR)).multiplier, ConcordConfig.hunger());
    }

    /** Hours a day their timetable has them farming and studying (job blocks count as their workplace's kind). */
    static double[] workHours(ServerLevel level, ConcordData data, VillagerRecord v) {
        double farm = 0, study = 0;
        if (Shifts.employed(data, v)) {
            int fw = ConcordConfig.window(Timetables.FARM), sw = ConcordConfig.window(Timetables.STUDY);
            for (Timetables.Block b : Shifts.of(data, v).blocks()) {
                String kind = b.kind();
                if (kind.equals(Timetables.JOB)) {
                    BlockPos w = v.workplace();
                    if (w == null || !level.isLoaded(w)) continue;
                    kind = Shifts.kind(level, w);
                }
                int hours = Timetables.hours(Timetables.effective(new Timetables.Block(kind, b.start(), b.end()), fw, sw));
                if (kind.equals(Timetables.STUDY)) study += hours;
                else farm += hours;
            }
        }
        return new double[]{farm, study};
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
        List<VillagerRecord> villagers = data.villagersOf(s);
        List<VillagerRecord> out = new ArrayList<>();
        long idx = Math.floorDiv(level.getDayTime(), 1000L);
        long before = se.hourIndex;
        Probe probe = Traces.probe();
        Map<UUID, Long> lastSat = null;
        if (probe.enabled()) {
            lastSat = new HashMap<>();
            for (VillagerRecord v : villagers) lastSat.put(v.id(), eco.villager(v.id()).lastSitting);
        }
        if (se.hourIndex == Long.MIN_VALUE || idx < se.hourIndex) {
            se.hourIndex = idx;
            eco.setDirty();
        } else if (idx > se.hourIndex) {
            Set<Integer> hours = new HashSet<>();
            for (long i = Math.max(se.hourIndex + 1, idx - 23); i <= idx; i++) hours.add((int) Math.floorMod(i + 6, 24L));
            se.hourIndex = idx;
            eco.setDirty();
            for (VillagerRecord v : villagers) {
                for (int h : slots(data, v)) {
                    if (hours.contains(h)) {
                        out.add(v);
                        break;
                    }
                }
            }
        }
        boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        if (!daylight) {
            int every = ConcordConfig.HUNGER_FALLBACK.get();
            for (VillagerRecord v : villagers) {
                VillagerEcon ve = eco.villager(v.id());
                if (ve.lastSitting < 0 || ve.lastSitting > now) {
                    ve.lastSitting = now;
                    eco.setDirty();
                } else if (now - ve.lastSitting >= every && !out.contains(v)) {
                    out.add(v);
                }
            }
        }
        if (probe.enabled() && (idx != before || !out.isEmpty())) {
            List<Trace.Candidate> cands = new ArrayList<>();
            for (VillagerRecord v : villagers) {
                cands.add(new Trace.Candidate(v.id().toString(), workMask(data, v), slots(data, v), lastSat.get(v.id()), out.contains(v)));
            }
            probe.emit(new Trace.Due(now, s.id().toString(), before, se.hourIndex, daylight, ConcordConfig.HUNGER_FALLBACK.get(), cands));
        }
        return out;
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

    private record Food(Stockpile from, int index, ItemStack item, long count, double points, double portion) {
    }

    /** Low saturation for its nutrition first, so plain food goes before rich food. */
    private static double plainness(ItemStack stack) {
        var f = stack.get(net.minecraft.core.component.DataComponents.FOOD);
        return f == null || f.nutrition() == 0 ? 0 : f.saturation() / f.nutrition();
    }

    private static void sitting(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se,
                                List<VillagerRecord> due) {
        Hunger.Params p = ConcordConfig.hunger();
        long now = level.getGameTime();
        Probe probe = Traces.probe();
        boolean tracing = probe.enabled();
        List<double[]> dinerBefore = tracing ? new ArrayList<>() : null; // accrued, want, accrued after, hunger
        List<VillagerRecord> eaters = new ArrayList<>();
        List<Double> wantList = new ArrayList<>();
        for (VillagerRecord v : due) {
            VillagerEcon ve = eco.villager(v.id());
            ve.lastSitting = now;
            double accrued0 = ve.accrued;
            double w = Hunger.servings(ve.accrued, p);
            if (tracing) dinerBefore.add(new double[]{accrued0, w, w <= 0 ? accrued0 : Math.max(-0.5, accrued0 - w), ve.hunger});
            if (w <= 0) continue;
            ve.accrued = Math.max(-0.5, ve.accrued - w);
            eaters.add(v);
            wantList.add(w);
        }
        eco.setDirty();
        if (eaters.isEmpty()) {
            if (tracing) probe.emit(new Trace.Sitting(now, s.id().toString(), Policies.get(s.policies(), Policies.PORTIONING),
                    Policies.get(s.policies(), Policies.FOOD_ORDER), se.carryServings, se.carryServings, s.foodBalance(),
                    diners(eco, due, dinerBefore, List.of(), null, null, null, null, now), List.of(), List.of(), 0, 0, 0, 0));
            return;
        }
        double[] wants = new double[eaters.size()];
        double total = 0;
        for (int i = 0; i < wants.length; i++) {
            wants[i] = wantList.get(i);
            total += wants[i];
        }

        double carryRaw = se.carryServings;
        if (se.carryServings < 0) se.carryServings = s.foodBalance() / mealPoints();
        double servings = se.carryServings, points = s.foodBalance();
        double carried = servings, carryPoints = points;

        List<Food> foods = new ArrayList<>();
        int spIndex = 0;
        for (Stockpile sp : Meals.stockpiles(level, data, s)) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                double pts = Meals.points(level, e.item());
                if (e.count() > 0 && pts > 0) foods.add(new Food(sp, spIndex, e.item(), e.count(), pts, portion(level, data, s, e.item())));
            }
            spIndex++;
        }
        List<Trace.Food> scanned = null;
        if (tracing) {
            scanned = new ArrayList<>();
            for (Food f : foods) scanned.add(new Trace.Food(f.index(), id(f.item()), f.count(), f.points(), f.portion(), plainness(f.item())));
        }
        List<Trace.Draw> draws = tracing ? new ArrayList<>() : null;
        boolean filling = Policies.get(s.policies(), Policies.FOOD_ORDER).equals("filling");
        foods.sort(filling
                ? Comparator.comparingDouble((Food f) -> -f.points())
                : Comparator.comparingDouble((Food f) -> plainness(f.item())).thenComparingDouble(Food::points));

        Map<String, Long> stock = stock(level, data, s);
        ColonyEcon ce = eco.colony(s.colonyId());
        StringBuilder ate = new StringBuilder();
        for (Food f : foods) {
            if (servings >= total - 1e-9) break;
            int need = (int) Math.min(f.count(), Math.ceil((total - servings) * f.portion() - 1e-9));
            if (need <= 0) continue;
            ItemStack got = f.from().extract(f.item(), need);
            int n = got.getCount();
            if (n <= 0) {
                if (tracing) draws.add(new Trace.Draw(f.index(), id(f.item()), need, n, Double.NaN));
                continue;
            }
            servings += n / f.portion();
            points += n * f.points();
            drew(level.getServer(), s, f.item(), n, EconomyData.MEAL);
            double each = value(level, data, ce, s, stock, id(f.item()));
            if (tracing) draws.add(new Trace.Draw(f.index(), id(f.item()), need, n, each));
            se.mealValue += n * each;
            se.mealMeals += n * f.points() / mealPoints();
            if (ate.length() > 0) ate.append(", ");
            ate.append(n).append(" ").append(got.getHoverName().getString()).append(" (").append(fmt(f.portion())).append("/serving)");
        }

        long[] tenure = new long[eaters.size()];
        double[] fed = new double[eaters.size()];
        for (int i = 0; i < eaters.size(); i++) {
            tenure[i] = now - eaters.get(i).arrivedGameTime();
            fed[i] = Loyalty.foodFactor(eaters.get(i).meals());
        }
        double[] share = Portioning.splitWants(Policies.get(s.policies(), Policies.PORTIONING), tenure, fed, wants, servings);
        double perServing = servings > 0 ? points / servings : 0;
        double given = 0;
        boolean short_ = false;
        StringBuilder shares = new StringBuilder();
        double[] mealsOut = new double[eaters.size()], scores = new double[eaters.size()];
        for (int i = 0; i < eaters.size(); i++) {
            VillagerRecord v = eaters.get(i);
            VillagerEcon ve = eco.villager(v.id());
            double meals = share[i] * perServing / mealPoints();
            ve.hunger = Math.max(p.floor(), ve.hunger - meals);
            double score = Hunger.fed(meals, wants[i]);
            mealsOut[i] = meals;
            scores[i] = score;
            data.setVillagerMeals(v, Loyalty.remember(v.meals(), score, ConcordConfig.MEAL_HISTORY.get()));
            given += share[i];
            if (share[i] < wants[i] - 1e-6) short_ = true;
            if (i > 0) shares.append(", ");
            shares.append(v.name()).append(" ").append(fmt(share[i])).append("/").append(fmt(wants[i])).append(" (")
                    .append(Math.round(score * 100)).append("%)");
        }
        double left = Math.max(0, servings - given);
        se.carryServings = left;
        data.setMealState(s, s.lastMeal(), left * perServing);
        eco.setDirty();
        if (tracing) {
            probe.emit(new Trace.Sitting(now, s.id().toString(), Policies.get(s.policies(), Policies.PORTIONING),
                    Policies.get(s.policies(), Policies.FOOD_ORDER), carryRaw, carried, carryPoints,
                    diners(eco, due, dinerBefore, eaters, share, mealsOut, scores, fed, now), scanned, draws, servings, points, left,
                    left * perServing));
        }
        if (DebugLog.ENABLED) {
            DebugLog.log(level.getServer(), "meal", s.name() + ": " + fmt(total) + " servings for " + eaters.size()
                    + ", had " + fmt(carried) + " carried + ate " + (ate.length() == 0 ? "nothing" : ate)
                    + "; " + Policies.get(s.policies(), Policies.PORTIONING) + " → " + shares
                    + "; " + fmt(left) + " servings carried over");
        }
        if (short_) {
            Villagers.tellOwner(level, data, s, Component.translatable("concord.meals.short", s.name(),
                    Math.round(Math.min(1, given / total) * 100)).withStyle(ChatFormatting.GOLD));
        }
    }

    /** The trace's view of a sitting's diners: everyone due, with what they wanted and (eaters) what they got. */
    private static List<Trace.Diner> diners(EconomyData eco, List<VillagerRecord> due, List<double[]> before, List<VillagerRecord> eaters,
                                            double[] share, double[] meals, double[] scores, double[] fed, long now) {
        List<Trace.Diner> out = new ArrayList<>();
        for (int i = 0; i < due.size(); i++) {
            VillagerRecord v = due.get(i);
            double[] b = before.get(i);
            int e = eaters.indexOf(v);
            long tenure = now - v.arrivedGameTime();
            if (e < 0) {
                out.add(new Trace.Diner(v.id().toString(), b[0], b[1], b[2], tenure, Loyalty.foodFactor(v.meals()), b[3], 0, 0,
                        Double.NaN, b[3]));
            } else {
                out.add(new Trace.Diner(v.id().toString(), b[0], b[1], b[2], tenure, fed[e], b[3], share[e], meals[e], scores[e],
                        eco.villager(v.id()).hunger));
            }
        }
        return out;
    }

    // ---- stock, demand, value ----

    /** Stockpile contents per settlement, re-scanned at most every STOCK_TTL ticks and nudged by known draws and harvests in between. */
    private record StockCache(long at, Map<String, Long> counts) {
    }

    private static final Map<UUID, StockCache> STOCK = new HashMap<>();
    private static final long STOCK_TTL = 200;

    /** What the settlement's stockpiles hold, by item id (cached: may be up to 10 s behind changes made by hand). */
    public static Map<String, Long> stock(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        StockCache c = STOCK.get(s.id());
        if (c != null && now >= c.at() && now - c.at() < STOCK_TTL) return c.counts();
        Map<String, Long> out = new HashMap<>();
        for (Stockpile sp : Meals.stockpiles(level, data, s)) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) out.merge(id(e.item()), e.count(), Long::sum);
        }
        STOCK.put(s.id(), new StockCache(now, out));
        return out;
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
        Double avg = se.stockAvg.get(item);
        return avg != null ? avg : stock.getOrDefault(item, 0L);
    }

    public static double scarcity(SettlementEcon se, Map<String, Long> stock, String item) {
        if (item.equals(RESEARCH)) return 1;
        return Market.scarcity(smoothedStock(se, stock, item), demandPerDay(se, item), ConcordConfig.market());
    }

    /** Hourly: rolls each item's average stock on (an exponential average over about 24 hours). */
    private static void averageStock(SettlementEcon se, Map<String, Long> stock, List<Trace.AvgRow> rows) {
        double w = 2.0 / (24 + 1);
        Set<String> items = new HashSet<>(se.stockAvg.keySet());
        stock.forEach((k, n) -> {
            if (n > 0) items.add(k);
        });
        items.addAll(se.demand.keySet());
        for (String k : items) {
            double now = stock.getOrDefault(k, 0L);
            Double avg = se.stockAvg.get(k);
            double next = avg == null ? now : Market.blend(avg, now, w, false);
            boolean demanded = se.demand.containsKey(k);
            boolean drop = next < 0.01 && now <= 0 && !demanded;
            if (drop) se.stockAvg.remove(k);
            else se.stockAvg.put(k, next);
            if (rows != null) rows.add(new Trace.AvgRow(k, avg == null ? Double.NaN : avg, now, demanded, drop ? Double.NaN : next));
        }
    }

    /** An item's value in labour-hours: its labour per unit times its scarcity here. */
    public static double value(ServerLevel level, ConcordData data, ColonyEcon ce, Settlement s, Map<String, Long> stock, String item) {
        SettlementEcon se = EconomyData.get(level.getServer()).settlement(s.id());
        return labour(level, ce, item) * scarcity(se, stock, item);
    }

    /** Whether villagers' work is behind an item's labour value (rather than a recipe or the base value). */
    public static boolean worked(ColonyEcon ce, String item) {
        double[] l = ce.labour.get(item);
        return l != null && l[1] > 1e-3 && l[0] > 0;
    }

    /** Labour-hours per unit: from villagers' work, else what a recipe's inputs took, else a base value. */
    public static double labour(ServerLevel level, ColonyEcon ce, String item) {
        double v = labour(level, ce, item, new HashSet<>(), 0);
        return Math.max(0, v);
    }

    /** Memoised in the colony's cache (cleared when its day closes); -1 for a recipe loop being followed. */
    private static double labour(ServerLevel level, ColonyEcon ce, String id, Set<String> seen, int depth) {
        Double cached = ce.cache.get(id);
        if (cached != null) return cached;
        if (seen.contains(id)) return -1;
        double v = computeLabour(level, ce, id, seen, depth);
        if (v >= 0) ce.cache.put(id, v);
        return v;
    }

    /** Whether villagers' work is anywhere behind an item's labour value (directly or in its recipe's inputs). */
    public static boolean workedChain(ColonyEcon ce, String id) {
        return worked(ce, id) || ce.cache.containsKey(id + "#worked");
    }

    private static double computeLabour(ServerLevel level, ColonyEcon ce, String id, Set<String> seen, int depth) {
        double[] l = ce.labour.get(id);
        if (l != null && l[1] > 1e-3 && l[0] > 0) return l[0] / l[1];
        if (id.equals(RESEARCH)) return 0;
        Item item = item(id);
        ItemStack stack = new ItemStack(item);
        var food = stack.isEmpty() ? null : stack.get(net.minecraft.core.component.DataComponents.FOOD);
        boolean edible = food != null && Meals.points(level, stack) > 0;
        // Food nobody here made is worth a base value by its full nutrition (so cooking can't make it cheaper).
        double base = edible ? food.nutrition() / mealPoints() * ConcordConfig.BASE_MEAL_HOURS.get() : ConcordConfig.BASE_ITEM_HOURS.get();
        if (depth > 4) return base;
        seen.add(id);
        double best = -1;
        boolean bestWorked = false;
        for (Recipe<?> r : recipesFor(level).getOrDefault(item, List.of())) {
            ItemStack out = r.getResultItem(level.registryAccess());
            if (out.isEmpty()) continue;
            double sum = 0;
            boolean ok = true, worked = false;
            for (Ingredient in : r.getIngredients()) {
                if (in.isEmpty()) continue;
                double cheapest = -1;
                boolean cheapestWorked = false;
                for (ItemStack opt : in.getItems()) {
                    String o = id(opt);
                    double c = labour(level, ce, o, seen, depth + 1);
                    if (c >= 0 && (cheapest < 0 || c < cheapest)) {
                        cheapest = c;
                        cheapestWorked = workedChain(ce, o);
                    }
                }
                if (cheapest < 0) {
                    ok = false;
                    break;
                }
                sum += cheapest;
                worked |= cheapestWorked;
            }
            if (!ok) continue;
            double per = sum / out.getCount();
            if (best < 0 || per < best) {
                best = per;
                bestWorked = worked;
            }
        }
        seen.remove(id);
        if (best < 0) return base;
        if (bestWorked) {
            ce.cache.put(id + "#worked", 1.0);
            return best;
        }
        return edible ? Math.max(best, base) : best;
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
        if (se.mealMeals > 0.05) return se.mealValue / se.mealMeals;
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = stock(level, data, s);
        double value = 0, meals = 0;
        for (Map.Entry<String, Long> e : stock.entrySet()) {
            double pts = Meals.points(level, new ItemStack(item(e.getKey())));
            if (pts <= 0 || e.getValue() <= 0) continue;
            value += e.getValue() * value(level, data, ce, s, stock, e.getKey());
            meals += e.getValue() * pts / mealPoints();
        }
        return meals > 0 ? value / meals : ConcordConfig.BASE_MEAL_HOURS.get();
    }

    // ---- days closing ----

    /** The colony's day closes: labour per unit rolls on, and each worker's value made for the day is counted. */
    private static void closeColonyDay(MinecraftServer server, ConcordData data, EconomyData eco, Colony c, ColonyEcon ce, long day) {
        boolean first = ce.day < 0;
        ce.day = day;
        eco.setDirty();
        Probe probe = Traces.probe();
        boolean tracing = probe.enabled();
        long time = server.overworld().getGameTime();
        if (first) {
            ce.today.clear();
            ce.farms.clear();
            if (tracing) {
                probe.emit(new Trace.ColonyClose(time, c.id().toString(), day, true, ConcordConfig.DEMAND_WEIGHT.get(), List.of(),
                        List.of(), 0, List.of()));
            }
            return;
        }
        Map<Long, Map<String, Double>> farmShares = tracing ? new HashMap<>() : null;
        // Farm hours go to the crops by the mix (load share), so hours spent growing count even without a harvest today.
        for (Map.Entry<Long, FarmDay> e : ce.farms.entrySet()) {
            FarmDay f = e.getValue();
            double hours = f.ticks / 1000.0;
            Map<String, Double> shares = new LinkedHashMap<>();
            for (Settlement s : data.settlementsOf(c)) {
                Map<String, Integer> mix = data.cropMix(s.dimension(), BlockPos.of(e.getKey()));
                if (mix.isEmpty()) continue;
                mix.forEach((seed, pct) -> {
                    if (pct > 0) shares.merge(MAIN.getOrDefault(seed, seed), pct * Patches.load(seed), Double::sum);
                });
                break;
            }
            if (shares.isEmpty()) f.crops.forEach((item, cr) -> shares.put(item, cr[0]));
            if (tracing) farmShares.put(e.getKey(), new LinkedHashMap<>(shares));
            double total = shares.values().stream().mapToDouble(Double::doubleValue).sum();
            if (total > 0) shares.forEach((item, w) -> ce.today.computeIfAbsent(item, k -> new double[2])[0] += hours * w / total);
            f.crops.forEach((item, cr) -> ce.today.computeIfAbsent(item, k -> new double[2])[1] += cr[1]);
        }
        double w = ConcordConfig.DEMAND_WEIGHT.get();
        List<Trace.LabourRow> labourRows = tracing ? new ArrayList<>() : null;
        Set<String> keys = new HashSet<>(ce.labour.keySet());
        keys.addAll(ce.today.keySet());
        for (String k : keys) {
            double[] avg = ce.labour.get(k);
            double[] t = ce.today.getOrDefault(k, new double[2]);
            double[] next = avg == null ? t.clone() : new double[]{Market.blend(avg[0], t[0], w, false), Market.blend(avg[1], t[1], w, false)};
            boolean drop = next[0] < 1e-4 && next[1] < 1e-4;
            if (drop) ce.labour.remove(k);
            else ce.labour.put(k, next);
            if (tracing) {
                double[] today = ce.today.get(k);
                labourRows.add(new Trace.LabourRow(k, avg == null ? null : avg.clone(), today == null ? null : today.clone(),
                        drop ? null : next.clone()));
            }
        }
        ce.cache.clear();

        // Value made today: a farm's output at its labour value, shared by its workers' weighted hours; research likewise.
        ServerLevel any = server.overworld();
        List<Trace.FarmDay> farmRows = tracing ? new ArrayList<>() : null;
        for (Map.Entry<Long, FarmDay> fe : ce.farms.entrySet()) {
            FarmDay f = fe.getValue();
            double value = 0;
            List<Trace.CropRow> cropRows = tracing ? new ArrayList<>() : null;
            for (Map.Entry<String, double[]> cr : f.crops.entrySet()) {
                double lab = labour(any, ce, cr.getKey());
                value += cr.getValue()[1] * lab;
                if (tracing) cropRows.add(new Trace.CropRow(cr.getKey(), cr.getValue()[0], cr.getValue()[1], lab));
            }
            if (tracing) {
                List<Trace.Weighted> workers = new ArrayList<>();
                f.weight.forEach((id, wt) -> workers.add(new Trace.Weighted(id.toString(), wt)));
                farmRows.add(new Trace.FarmDay(fe.getKey(), f.ticks, weighted(farmShares.getOrDefault(fe.getKey(), Map.of())), cropRows,
                        workers, value));
            }
            double weights = f.weight.values().stream().mapToDouble(Double::doubleValue).sum();
            if (weights <= 0) continue;
            for (Map.Entry<UUID, Double> wt : f.weight.entrySet()) eco.villager(wt.getKey()).valueToday += value * wt.getValue() / weights;
        }
        double perPoint = labour(any, ce, RESEARCH);
        List<Trace.ValueRow> valueRows = tracing ? new ArrayList<>() : null;
        for (Settlement s : data.settlementsOf(c)) {
            for (VillagerRecord v : data.villagersOf(s)) {
                VillagerEcon ve = eco.villager(v.id());
                double before = ve.valueMade, fromFarms = ve.valueToday, points = ve.pointsToday;
                ve.valueToday += ve.pointsToday * perPoint;
                ve.valueMade = Market.blend(ve.valueMade, ve.valueToday, w, ve.valueMade < 0);
                ve.valueToday = 0;
                ve.pointsToday = 0;
                if (tracing) valueRows.add(new Trace.ValueRow(v.id().toString(), before, fromFarms, points, ve.valueMade));
            }
        }
        if (tracing) probe.emit(new Trace.ColonyClose(time, c.id().toString(), day, false, w, farmRows, labourRows, perPoint, valueRows));
        ce.today.clear();
        ce.farms.clear();
    }

    /** A settlement's day closes: demand rolls on, then payday. */
    private static void closeDay(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se, boolean payday) {
        double w = ConcordConfig.DEMAND_WEIGHT.get();
        Probe probe = Traces.probe();
        List<Trace.DemandRow> rows = probe.enabled() ? new ArrayList<>() : null;
        Set<String> keys = new HashSet<>(se.demand.keySet());
        keys.addAll(se.today.keySet());
        for (String k : keys) {
            double[] avg = se.demand.get(k);
            double[] t = se.today.getOrDefault(k, new double[3]);
            double[] next = new double[3];
            for (int i = 0; i < 3; i++) next[i] = avg == null ? t[i] : Market.blend(avg[i], t[i], w, false);
            boolean drop = next[0] + next[1] + next[2] < 1e-3;
            if (drop) se.demand.remove(k);
            else se.demand.put(k, next);
            if (rows != null) {
                double[] today = se.today.get(k);
                rows.add(new Trace.DemandRow(k, avg == null ? null : avg.clone(), today == null ? null : today.clone(),
                        drop ? null : next.clone()));
            }
        }
        if (rows != null) probe.emit(new Trace.DemandClose(level.getGameTime(), s.id().toString(), se.day, w, rows));
        if (payday) {
            record(level, data, eco, s, se);
            payday(level, data, eco, s, se);
        }
        se.today.clear();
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
        Map<String, Long> stock = stock(level, data, s);
        Probe probe = Traces.probe();
        List<Trace.AvgRow> avgRows = probe.enabled() ? new ArrayList<>() : null;
        List<Trace.SampleRow> sampleRows = probe.enabled() ? new ArrayList<>() : null;
        averageStock(se, stock, avgRows);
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
            probe.emit(new Trace.StockHour(level.getGameTime(), s.id().toString(), h.lastHour, 2.0 / (24 + 1), avgRows, sampleRows));
        }
    }

    /** The daily point, at the day's close: each tracked item's mean over the day's hourly samples. Items idle for the whole history drop out. */
    private static void record(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) {
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = stock(level, data, s);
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

    /** Their profession, from where they work: "farmer", "scholar", or null without work. */
    public static String profession(ServerLevel level, ConcordData data, VillagerRecord v) {
        List<BlockPos> places = Shifts.placesOf(data, v);
        if (places.isEmpty()) return null;
        BlockPos first = places.get(0);
        if (!level.isLoaded(first)) return null;
        return Research.isDesk(level, first) ? Research.SCHOLAR : Jobs.FARMER;
    }

    public static boolean wanted(String profession, ItemStack stack) {
        if (profession == null) return false;
        return stack.is(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("concord", "wants/" + profession)));
    }

    /** What one villager is owed and gets, before the basket: subsistence, the going wage, and meals' share. */
    public record Owed(double perDay, double subsistence, double going, double meals) {
    }

    public static Owed owed(ServerLevel level, ConcordData data, VillagerRecord v, double mealValue) {
        VillagerEcon ve = EconomyData.get(level.getServer()).villager(v.id());
        double perDay = mealsPerDay(level, data, v);
        double subsistence = perDay * mealValue;
        double going = Market.goingWage(subsistence, Math.max(0, ve.valueMade), ConcordConfig.WAGE_SHARE.get());
        double meals = Math.min(1.2, Loyalty.foodFactor(v.meals())) * subsistence;
        return new Owed(perDay, subsistence, going, meals);
    }

    private static void payday(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) {
        Probe probe = Traces.probe();
        boolean tracing = probe.enabled();
        double drawnValue = se.mealValue, drawnMeals = se.mealMeals;
        double mv = mealValue(level, data, s);
        List<Trace.Pay> pays = tracing ? new ArrayList<>() : null;
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = stock(level, data, s);
        List<Stockpile> stockpiles = Meals.stockpiles(level, data, s);
        List<VillagerRecord> villagers = new ArrayList<>(data.villagersOf(s));
        villagers.sort(Comparator.comparingLong(VillagerRecord::arrivedGameTime)); // longest-serving paid first
        StringBuilder log = new StringBuilder();
        for (VillagerRecord v : villagers) {
            VillagerEcon ve = eco.villager(v.id());
            double[] payBefore = tracing ? ve.pay.clone() : null, mealsHad = tracing ? v.meals() : null;
            Owed o = owed(level, data, v, mv);
            String prof = profession(level, data, v);
            double basket = 0;
            List<Trace.BasketLine> lines = tracing ? new ArrayList<>() : null;
            if (prof != null) {
                for (EconomyData.WageLine line : se.wages.getOrDefault(prof, List.of())) {
                    ItemStack want = new ItemStack(item(line.item()));
                    if (want.isEmpty()) continue;
                    int left = line.count();
                    for (Stockpile sp : stockpiles) {
                        if (left <= 0) break;
                        left -= sp.extract(want, left).getCount();
                    }
                    int got = line.count() - left;
                    drew(level.getServer(), s, want, got, EconomyData.WAGE);
                    double each = value(level, data, ce, s, stock, line.item());
                    boolean isWanted = wanted(prof, want);
                    basket += got * each * (isWanted ? 1 : ConcordConfig.WAGE_UNWANTED.get());
                    if (tracing) lines.add(new Trace.BasketLine(line.item(), line.count(), got, each, isWanted));
                }
            }
            double ratio = Market.payRatio(o.meals() + basket, o.going(), ConcordConfig.PAY_CAP.get());
            ve.pay = Loyalty.remember(ve.pay, ratio, ConcordConfig.PAY_HISTORY.get());
            ve.slip = new EconomyData.Payslip(o.going(), o.meals(), basket);
            if (tracing) {
                double[] h = workHours(level, data, v);
                pays.add(new Trace.Pay(v.id().toString(), v.arrivedGameTime(), prof, h[0], h[1], v.worked(Jobs.FARMER),
                        v.worked(Research.SCHOLAR), ve.valueMade, mealsHad, o.perDay(), o.subsistence(), o.going(), o.meals(),
                        lines, basket, ratio, payBefore, ve.pay.clone()));
            }
            if (log.length() > 0) log.append(", ");
            log.append(v.name()).append(" ").append(fmt(o.meals() + basket)).append("/").append(fmt(o.going())).append(" h");
        }
        eco.setDirty();
        if (tracing) {
            probe.emit(new Trace.Payday(level.getGameTime(), s.id().toString(),
                    new Trace.MealValue(drawnValue, drawnMeals, !(drawnMeals > 0.05), mv), pays));
        }
        DebugLog.log(level.getServer(), "pay", s.name() + ": payday (meal worth " + fmt(mv) + " h) → " + log);
    }

    /** Pay loyalty factor: the average of recent paydays (1 before the first). */
    public static double payFactor(MinecraftServer server, VillagerRecord v) {
        return Market.payFactor(EconomyData.get(server).villager(v.id()).pay);
    }

    public static EconomyData.Payslip slip(MinecraftServer server, VillagerRecord v) {
        return EconomyData.get(server).villager(v.id()).slip;
    }

    /** Servings in store: each food over its portion, plus what's carried over. */
    public static double servingsInStore(ServerLevel level, ConcordData data, Settlement s) {
        SettlementEcon se = EconomyData.get(level.getServer()).settlement(s.id());
        double total = se.carryServings < 0 ? s.foodBalance() / mealPoints() : se.carryServings;
        for (Map.Entry<String, Long> e : stock(level, data, s).entrySet()) {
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
