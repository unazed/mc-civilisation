package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.ColonyEcon;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.EconomyData.VillagerEcon;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Policies;
import dev.concord.sim.econ.LabourModule;
import dev.concord.sim.econ.LabourValue;
import dev.concord.sim.econ.PayModule;
import dev.concord.sim.forecast.Scenario;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BeetrootBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A live colony as a forecast scenario: the economy's books as they stand, each villager's hours
 * by place, farms plot by plot (crop, age, soil, light, reach), the stockpiles' room, and what the
 * forecast needs to know about items (food values, recipes for labour values) and crops (sampled
 * harvests). Read on the server thread; the scenario is plain data from then on.
 */
public final class ForecastExport {
    /** Harvests sampled per crop. */
    private static final int ROLLS = 256;

    private ForecastExport() {
    }

    public static Scenario of(ServerLevel level, ConcordData data, Colony c, String name) {
        EconomyData eco = EconomyData.get(level.getServer());
        ColonyEcon ce = eco.colony(c.id());
        Economy.RecipeBook book = new Economy.RecipeBook(level, ce);
        Set<String> roots = new LinkedHashSet<>();
        Map<String, Scenario.Crop> crops = new LinkedHashMap<>();
        List<Scenario.Settlement> settlements = new ArrayList<>();
        for (Settlement s : data.settlementsOf(c)) {
            ServerLevel sl = Villagers.levelOf(level.getServer(), s.dimension());
            if (sl == null) continue;
            settlements.add(settlement(sl, data, eco, s, roots, crops));
        }
        roots.addAll(ce.labour.keySet());
        roots.addAll(ce.today.keySet());
        roots.remove(LabourModule.RESEARCH);
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack st = new ItemStack(item);
            if (st.get(DataComponents.FOOD) != null && Meals.points(level, st) > 0) roots.add(Economy.id(item));
        }
        Map<String, Scenario.FarmDay> farms = new LinkedHashMap<>();
        ce.farms.forEach((pos, f) -> {
            Map<String, Double> weight = new LinkedHashMap<>();
            f.weight.forEach((v, w) -> weight.put(v.toString(), w));
            Map<String, double[]> cropDays = new LinkedHashMap<>();
            f.crops.forEach((item, cr) -> cropDays.put(item, cr.clone()));
            farms.put(String.valueOf(pos), new Scenario.FarmDay(f.ticks, weight, cropDays));
        });
        // The forecast runs farms and desks, not workshops: what those make goes in at its whole value, with what went into it.
        Map<String, double[]> labour = copy(ce.labour);
        labour.forEach((item, l) -> {
            if (l[1] > 1e-3 && (ce.inputs.containsKey(item) || book.process(item) != null)) l[0] = l[1] * Economy.labour(level, ce, item);
        });
        Scenario.Colony colony = new Scenario.Colony(c.id().toString(), ce.day, labour, copy(ce.today), farms,
                c.research().pool(), settlements);
        Scenario.Rules rules = new Scenario.Rules(ConcordConfig.fatigue(), ConcordConfig.loyaltyEffects(), ConcordConfig.RESEARCH_BASE.get(),
                ConcordConfig.RESEARCH_DESK.get(), ConcordConfig.FARM_TENDING.get(), ConcordConfig.FARM_PLOTS_PER_WORKER.get());
        return new Scenario(Scenario.VERSION, name, level.getGameTime(), level.getDayTime(),
                level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT), level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING),
                Traces.settings(), rules, new java.util.HashMap<>(eco.mainCrops), items(level, book, roots), crops, List.of(colony));
    }

    private static Scenario.Settlement settlement(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, Set<String> roots,
                                                  Map<String, Scenario.Crop> crops) {
        SettlementEcon se = eco.settlement(s.id());
        String dim = s.dimension();
        Map<String, Long> stock = new LinkedHashMap<>(Economy.stock(level, data, s));
        Homes.Result homes = Homes.compute(level, data, s);

        List<Scenario.Farm> farms = new ArrayList<>();
        BlockPos lootAt = s.townHall();
        for (BlockPos farm : Farms.farmsOf(level, data, s)) {
            Set<Long> all = Farms.plots(level, data, dim, farm);
            Set<Long> bad = Farms.unreachable(level, data, farm);
            List<List<Long>> fields = Farms.fields(all);
            List<Scenario.Plot> plots = new ArrayList<>();
            for (int f = 0; f < fields.size(); f++) {
                for (long p : fields.get(f)) {
                    BlockPos plot = Farms.unpack(p), pos = plot.above();
                    BlockState st = level.getBlockState(pos);
                    String crop = Planting.growing(level, plot).orElse("");
                    int age = st.getBlock() instanceof CropBlock cb ? cb.getAge(st) : 0;
                    plots.add(new Scenario.Plot(plot.getX(), plot.getY(), plot.getZ(), f, crop, age, Farms.soil(level, pos),
                            level.getRawBrightness(pos, 0) >= 9, !bad.contains(p)));
                    if (!crop.isEmpty()) roots.add(crop);
                    lootAt = pos;
                }
            }
            Map<String, Integer> mix = new LinkedHashMap<>(data.cropMix(dim, farm));
            roots.addAll(mix.keySet());
            farms.add(new Scenario.Farm(String.valueOf(farm.asLong()), mix, plots));
        }
        for (String id : stock.keySet()) if (Planting.isSeed(id)) roots.add(id);
        for (String seed : new ArrayList<>(roots)) {
            if (!crops.containsKey(seed) && Planting.isSeed(seed)) crops.put(seed, crop(level, seed, lootAt, roots));
        }

        List<String> desks = new ArrayList<>();
        for (BlockPos d : Research.desks(level, data, s)) desks.add(String.valueOf(d.asLong()));

        List<Scenario.Villager> villagers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            VillagerEcon ve = eco.villager(v.id());
            String[] hours = new String[24];
            for (int h = 0; h < 24; h++) {
                BlockPos at = Shifts.workingAt(level, v, h);
                hours[h] = at == null ? null : String.valueOf(at.asLong());
            }
            double[] work = Economy.workHours(level, data, v);
            villagers.add(new Scenario.Villager(v.id().toString(), v.name(), v.arrivedGameTime(), Shifts.employed(data, v),
                    Arrays.asList(hours), Economy.workMask(data, v), work[0], work[1], Economy.profession(level, data, v),
                    new Scenario.Appetite(ve.hunger, ve.accrued, ve.updated, ve.farmMark, ve.studyMark, ve.lastSitting), v.meals().clone(),
                    ve.pay.clone(), ve.valueMade, ve.valueToday, ve.pointsToday, v.worked(dev.concord.sim.Professions.FARMER.work().id()), v.worked(dev.concord.sim.Professions.SCHOLAR.work().id()),
                    new Scenario.Work(v.fatigue(), v.strainDays(), v.workToday(), v.workDay()), homes.housing(v.id()),
                    Productivity.multiplier(v)));
        }

        Map<String, List<PayModule.Line>> wages = new LinkedHashMap<>();
        se.wages.forEach((prof, lines) -> {
            List<PayModule.Line> out = new ArrayList<>();
            for (EconomyData.WageLine l : lines) {
                out.add(new PayModule.Line(l.item(), l.count()));
                roots.add(l.item());
            }
            wages.put(prof, out);
        });
        roots.addAll(stock.keySet());
        roots.addAll(se.demand.keySet());
        roots.addAll(se.today.keySet());
        roots.addAll(se.stockAvg.keySet());

        Map<String, List<String>> wants = new LinkedHashMap<>();
        for (String prof : Wages.PROFESSIONS) {
            List<String> wanted = new ArrayList<>();
            for (String id : roots) if (Economy.wanted(prof, new ItemStack(Economy.item(id)))) wanted.add(id);
            wants.put(prof, wanted);
        }
        Map<String, Double> portions = new LinkedHashMap<>();
        for (String id : roots) {
            ItemStack st = new ItemStack(Economy.item(id));
            double p = Economy.portion(level, data, s, st), standard = Economy.standardPortion(level, st);
            if (p > 0 && p != standard) portions.put(id, p);
        }

        return new Scenario.Settlement(s.id().toString(), s.name(), se.day, se.hourIndex, se.history.lastHour, se.carryServings,
                s.foodBalance(), Policies.get(s.policies(), Policies.PORTIONING), Policies.get(s.policies(), Policies.FOOD_ORDER), portions,
                copy(se.demand), copy(se.today), new LinkedHashMap<>(se.stockAvg), se.mealValue, se.mealMeals, store(level, data, s, stock, roots),
                wages, wants, villagers, farms, desks);
    }

    /** A crop by its seed: last age, its share of random ticks, and harvests of a ripe one sampled from its loot table. */
    private static Scenario.Crop crop(ServerLevel level, String seed, BlockPos at, Set<String> roots) {
        Item item = Economy.item(seed);
        if (!(item instanceof BlockItem bi) || !(bi.getBlock() instanceof CropBlock c)) return new Scenario.Crop(0, 0, List.of());
        BlockState ripe = c.getStateForAge(c.getMaxAge());
        Map<List<Scenario.Drop>, Integer> outcomes = new LinkedHashMap<>();
        for (int i = 0; i < ROLLS; i++) {
            List<Scenario.Drop> drops = new ArrayList<>();
            for (ItemStack d : Block.getDrops(ripe, level, at, null)) {
                if (d.isEmpty()) continue;
                drops.add(new Scenario.Drop(Economy.id(d), d.getCount()));
                roots.add(Economy.id(d));
            }
            outcomes.merge(drops, 1, Integer::sum);
        }
        List<Scenario.Harvest> harvests = new ArrayList<>();
        outcomes.forEach((drops, n) -> harvests.add(new Scenario.Harvest(n, drops)));
        return new Scenario.Crop(c.getMaxAge(), c instanceof BeetrootBlock ? 2.0 / 3 : 1, harvests);
    }

    /**
     * Counts, and room: each item's spare space in the containers kept for it, and what each empty free
     * container would take of each item (the forecast's storage is a good to a container: a free
     * container with something in it already is left out, so it reads a little short).
     */
    private static Scenario.Store store(ServerLevel level, ConcordData data, Settlement s, Map<String, Long> stock, Set<String> items) {
        List<Stockpile> stockpiles = Stockpile.of(level, data, s);
        Map<String, Long> spare = new LinkedHashMap<>();
        List<Map<String, Long>> free = new ArrayList<>();
        for (String id : items) {
            ItemStack st = new ItemStack(Economy.item(id));
            if (st.isEmpty()) continue;
            long n = 0;
            for (Stockpile sp : stockpiles) n += sp.keptRoom(st);
            if (n > 0) spare.put(id, n);
        }
        for (Stockpile sp : stockpiles) {
            for (Stockpile.Slot slot : sp.emptySlots()) {
                Map<String, Long> cap = new LinkedHashMap<>();
                for (String id : items) {
                    ItemStack st = new ItemStack(Economy.item(id));
                    if (st.isEmpty()) continue;
                    long n = slot.capacity(st);
                    if (n > 0) cap.put(id, n);
                }
                free.add(cap);
            }
        }
        return new Scenario.Store(stock, spare, free);
    }

    /** What the forecast needs to know about items: food values, and recipes a few steps deep for labour values. */
    private static Map<String, Scenario.Item> items(ServerLevel level, Economy.RecipeBook book, Set<String> roots) {
        Map<String, Scenario.Item> out = new LinkedHashMap<>();
        List<String> layer = new ArrayList<>(roots);
        for (int depth = 0; depth <= LabourValue.MAX_DEPTH + 1 && !layer.isEmpty(); depth++) {
            List<String> next = new ArrayList<>();
            for (String id : layer) {
                if (out.containsKey(id)) continue;
                ItemStack st = new ItemStack(Economy.item(id));
                if (st.isEmpty()) continue;
                List<LabourValue.Recipe> recipes = depth <= LabourValue.MAX_DEPTH ? book.recipes(id) : List.of();
                out.put(id, new Scenario.Item(Meals.points(level, st), Economy.plainness(st), st.getMaxStackSize(), book.edible(id),
                        book.base(id), recipes));
                for (LabourValue.Recipe r : recipes) for (List<String> in : r.ingredients()) next.addAll(in);
            }
            layer = next;
        }
        return out;
    }

    private static Map<String, double[]> copy(Map<String, double[]> m) {
        Map<String, double[]> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, v.clone()));
        return out;
    }
}
