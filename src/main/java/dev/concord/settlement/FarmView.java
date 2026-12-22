package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.FarmViewPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Builds a farm's screen: each field's plots and crops, with growth, yield and reach. */
public final class FarmView {
    /** Loot rolls averaged for the yield estimate. */
    private static final int ROLLS = 16;

    private FarmView() {
    }

    /** A farm's fields: its plots in connected groups, as the Farm screen numbers them. */
    public static List<List<Long>> fields(ServerLevel level, ConcordData data, BlockPos farm) {
        return Farms.fields(Farms.plots(level, data, SettlementService.dimensionId(level), farm));
    }

    /** What a farmer is carrying, most of first, and how much they can hold. */
    private static FarmViewPayload.Hands hands(ServerLevel level, VillagerRecord v) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new FarmViewPayload.Held(item, n)));
        held.sort(java.util.Comparator.comparingInt(FarmViewPayload.Held::count).reversed());
        return new FarmViewPayload.Hands(dev.concord.ConcordConfig.FARM_CARRY.get(), held);
    }

    /** One farmer at a farm: their patch (fields, plots, crop shares), load, what they can carry, and what they're doing. */
    public static FarmViewPayload.Worker worker(ServerLevel level, VillagerRecord v, BlockPos farm, Labour.Plan plan,
                                                List<List<Long>> fieldPlots) {
        List<dev.concord.sim.Patches.Plot> patch = plan.patches().getOrDefault(v.id(), List.of());
        Map<Integer, Integer> perField = new java.util.TreeMap<>();
        Map<String, Integer> crops = new LinkedHashMap<>();
        List<BlockPos> at = new ArrayList<>();
        for (dev.concord.sim.Patches.Plot p : patch) {
            perField.merge(p.field(), 1, Integer::sum);
            crops.merge(p.crop(), 1, Integer::sum);
            at.add(Farms.unpack(p.pos()));
        }
        List<String> fieldNames = new ArrayList<>();
        perField.forEach((f, n) -> fieldNames.add((f + 1) + (f < fieldPlots.size() && n < fieldPlots.get(f).size() ? "*" : "")));
        List<String> mixText = new ArrayList<>();
        crops.forEach((crop, n) -> mixText.add((crop.isEmpty() ? Component.translatable("concord.screen.farm.empty_plots").getString()
                : new ItemStack(Planting.item(crop)).getHoverName().getString()) + " " + Math.round(100.0 * n / patch.size()) + "%"));
        Labour.Capacity c = plan.why().getOrDefault(v.id(), new Labour.Capacity(0, 1, 0, 1, 1));
        return new FarmViewPayload.Worker(v.name(), dev.concord.sim.Techs.skill(v.worked(dev.concord.sim.Professions.FARMER.work().id())).name().toLowerCase(Locale.ROOT),
                new FarmViewPayload.Patch(fieldNames, at, mixText), Labour.Plan.load(patch),
                new FarmViewPayload.Capacity(c.base(), c.skill(), c.dayShare(), c.productivity(), hands(level, v), Toolkits.view(level, ConcordData.get(level.getServer()), v, farm)),
                Labour.status(level, v, farm));
    }

    public static FarmViewPayload build(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        String dim = SettlementService.dimensionId(level);
        Set<Long> plots = Farms.plots(level, data, dim, farm);
        Set<Long> bad = Farms.unreachable(level, data, farm);
        String problem = "";
        if (data.marks(dim, farm).isEmpty() || plots.isEmpty()) problem = "concord.screen.farm.problem.no_plots";
        else if (!level.getBlockState(Farms.start(farm)).getCollisionShape(level, Farms.start(farm)).isEmpty())
            problem = "concord.screen.farm.problem.top_blocked";
        else if (Stockpile.places(level, data, s).isEmpty()) problem = "concord.screen.farm.problem.no_stockpile";

        // Each farmer's patch, and who tends each field.
        Labour.Plan plan = Labour.plan(level, data, s, farm);
        List<List<Long>> fieldPlots = Farms.fields(plots);
        Map<Integer, List<String>> tenders = new HashMap<>();
        Set<Long> tended = new HashSet<>();
        List<FarmViewPayload.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : Jobs.workersOf(data, s, farm)) {
            for (dev.concord.sim.Patches.Plot p : plan.patches().getOrDefault(v.id(), List.of())) {
                tended.add(p.pos());
                List<String> names = tenders.computeIfAbsent(p.field(), k -> new ArrayList<>());
                if (!names.contains(v.name())) names.add(v.name());
            }
            workers.add(worker(level, v, farm, plan, fieldPlots));
        }
        // Seed in the workers' hands that the farm keeps for itself: as good as seed in a stockpile.
        Map<String, Long> inHand = new java.util.HashMap<>();
        for (FarmViewPayload.Worker w : workers) {
            for (FarmViewPayload.Held h : w.carry().hands().held()) {
                if (Planting.isSeed(h.item()) && Logistics.keeps(level, data, s, farm, h.item())) inHand.merge(h.item(), (long) h.count(), Long::sum);
            }
        }

        // The mix: crops with a target, growing here, or with seeds in the stockpiles and somewhere here they'd grow.
        Map<String, Integer> mix = Planting.mix(level, data, farm);
        Map<String, Integer> counts = Planting.counts(level, plots);
        Map<String, Long> seeds = Planting.seeds(level, data, s, farm);
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(seeds.keySet());
        ids.addAll(inHand.keySet());
        ids = Planting.fitAny(level, plots, ids);
        ids.addAll(mix.keySet());
        ids.addAll(counts.keySet());
        int growing = counts.values().stream().mapToInt(Integer::intValue).sum();
        List<FarmViewPayload.CropRow> rows = new ArrayList<>();
        for (String id : ids) {
            rows.add(new FarmViewPayload.CropRow(id, new ItemStack(Planting.item(id)).getHoverName().getString(),
                    mix.getOrDefault(id, 0), dev.concord.sim.CropMix.percent(counts.getOrDefault(id, 0), growing),
                    seeds.getOrDefault(id, 0L), inHand.getOrDefault(id, 0L)));
        }
        rows.sort(java.util.Comparator.comparing(FarmViewPayload.CropRow::name));
        boolean noSeeds = mix.keySet().stream().noneMatch(c -> seeds.containsKey(c) || inHand.containsKey(c));

        List<FarmViewPayload.Field> fields = new ArrayList<>();
        Map<Block, String> yields = new LinkedHashMap<>();
        double boost = (dev.concord.ConcordConfig.FARM_TENDING.get() + 1) / 2; // on average over a day, tended
        for (int fi = 0; fi < fieldPlots.size(); fi++) {
            List<Long> field = fieldPlots.get(fi);
            List<BlockPos> all = new ArrayList<>();
            List<BlockPos> unreachable = new ArrayList<>();
            int empty = 0;
            Map<Block, int[]> crops = new LinkedHashMap<>(); // plots, ripe, unripe that can grow, unripe that can't
            Map<Block, Long> ticks = new LinkedHashMap<>();
            Map<Block, Boolean> fits = new LinkedHashMap<>();
            Map<Block, int[]> stages = new LinkedHashMap<>();
            Set<Block> standing = new HashSet<>();
            for (long p : field) {
                BlockPos plot = Farms.unpack(p);
                all.add(plot);
                if (bad.contains(p)) unreachable.add(plot);
                // A flooded plot's crop is the one on its plant. A plot with a plant that isn't a crop block
                // (rice with no panicles yet, cane, a berry bush) is neither a crop here nor empty.
                BlockState st = level.getBlockState(Paddies.is(level, plot) ? Paddies.top(plot) : plot.above());
                if (!(st.getBlock() instanceof CropBlock c)) {
                    if (Standing.on(level, plot)) {
                        // A plant that stands (cane, kelp, a berry bush): by height or age, with no telling when it's next ready.
                        Block kind = Standing.kind(level, plot);
                        int[] at = Standing.stage(level, plot);
                        int[] n = crops.computeIfAbsent(kind, k -> new int[4]);
                        n[0]++;
                        if (at[0] >= at[1]) n[1]++;
                        stages.computeIfAbsent(kind, k -> new int[at[1] + 1])[at[0]]++;
                        standing.add(kind);
                        fits.putIfAbsent(kind, true);
                        yields.computeIfAbsent(kind, k -> Standing.column(st) ? columnYield(level, plot, st) : "");
                    } else if (Planting.empty(level, plot)) empty++;
                    continue;
                }
                int[] n = crops.computeIfAbsent(c, k -> new int[4]);
                n[0]++;
                int[] byAge = stages.computeIfAbsent(c, k -> new int[c.getMaxAge() + 1]);
                byAge[Math.min(c.getMaxAge(), c.getAge(st))]++;
                if (c.isMaxAge(st)) {
                    n[1]++;
                } else {
                    long t = Farms.ticksToRipe(level, plot);
                    if (t > 0 && tended.contains(p)) t = Math.round(t / boost);
                    if (t < 0) {
                        n[3]++;
                    } else {
                        n[2]++;
                        ticks.merge(c, t, Long::sum);
                    }
                }
                fits.computeIfAbsent(c, k -> Jobs.wouldFit(level, data, s, farm, plot));
                yields.computeIfAbsent(c, k -> yieldText(level, plot, c));
            }
            List<FarmViewPayload.Crop> cropRows = new ArrayList<>();
            crops.forEach((c, n) -> {
                int unripe = n[0] - n[1];
                int t = unripe == 0 ? 0 : standing.contains(c) ? FarmViewPayload.Growth.GROWING : n[2] == 0 ? -1 : (int) Math.min(Integer.MAX_VALUE, ticks.getOrDefault(c, 0L) / n[2]);
                List<Integer> byAge = new ArrayList<>();
                for (int a : stages.get(c)) byAge.add(a);
                cropRows.add(new FarmViewPayload.Crop(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(
                        c.getCloneItemStack(level, Farms.unpack(field.get(0)).above(), c.defaultBlockState()).getItem()).toString(), c.getName().getString(), n[0], new FarmViewPayload.Growth(byAge, t),
                        yields.get(c), fits.get(c)));
            });
            fields.add(new FarmViewPayload.Field(all, unreachable, empty, empty > 0 && noSeeds, cropRows,
                    new FarmViewPayload.Care(tenders.getOrDefault(fi, List.of()), Soils.reading(level, all))));
        }
        int wanted = Labour.wanted(level, data, farm);
        return new FarmViewPayload(farm, Naming.place(level, farm), problem, new FarmViewPayload.Staff(workers, wanted, Labour.staffingLoad(level, data, farm), Toolkits.choices(level, data, s, farm)),
                new FarmViewPayload.Land(rows, fields), Logistics.sharing(level, data, s, farm));
    }

    /** What cutting one column gives on average: every block above its base, at the height it's cut at. */
    private static String columnYield(ServerLevel level, BlockPos plot, BlockState st) {
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (int i = 0; i < ROLLS; i++) {
            for (ItemStack d : Block.getDrops(st, level, plot.above(), null)) totals.merge(d.getHoverName().getString(), d.getCount() * (Standing.TALL - 1), Integer::sum);
        }
        List<String> parts = new ArrayList<>();
        totals.forEach((name, n) -> {
            if (n > 0) parts.add(String.format(Locale.ROOT, "%.1f %s", n / (double) ROLLS, name));
        });
        return String.join(", ", parts);
    }

    /** What one harvest gives on average, after a seed is kept back to replant. */
    private static String yieldText(ServerLevel level, BlockPos plot, CropBlock c) {
        BlockState ripe = c.getStateForAge(c.getMaxAge());
        BlockPos pos = plot.above();
        ItemStack seed = c.getCloneItemStack(level, pos, ripe);
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (int i = 0; i < ROLLS; i++) {
            boolean kept = false;
            for (ItemStack d : Block.getDrops(ripe, level, pos, null)) {
                int n = d.getCount();
                if (!kept && !seed.isEmpty() && ItemStack.isSameItem(d, seed)) {
                    n--;
                    kept = true;
                }
                totals.merge(d.getHoverName().getString(), n, Integer::sum);
            }
        }
        List<String> parts = new ArrayList<>();
        totals.forEach((name, n) -> {
            if (n > 0) parts.add(String.format(Locale.ROOT, "%.1f %s", n / (double) ROLLS, name));
        });
        return String.join(", ", parts);
    }
}
