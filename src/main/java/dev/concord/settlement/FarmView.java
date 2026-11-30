package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.FarmViewPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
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

    public static FarmViewPayload build(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        String dim = SettlementService.dimensionId(level);
        Set<Long> plots = Farms.plots(level, data, dim, farm);
        Set<Long> bad = Farms.unreachable(level, data, farm);
        String problem = "";
        if (data.marks(dim, farm).isEmpty() || plots.isEmpty()) problem = "concord.screen.farm.problem.no_plots";
        else if (!level.getBlockState(Farms.start(farm)).getCollisionShape(level, Farms.start(farm)).isEmpty())
            problem = "concord.screen.farm.problem.top_blocked";
        else if (Meals.stockpiles(level, data, s).isEmpty()) problem = "concord.screen.farm.problem.no_stockpile";

        List<String> workers = new ArrayList<>();
        for (VillagerRecord v : Jobs.workersOf(data, s, farm)) workers.add(v.name());

        // The mix: crops with a target, growing here, or with seeds in the stockpiles.
        Map<String, Integer> mix = Planting.mix(level, data, farm);
        Map<String, Integer> counts = Planting.counts(level, plots);
        Map<String, Long> seeds = Planting.seeds(Meals.stockpiles(level, data, s));
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(mix.keySet());
        ids.addAll(counts.keySet());
        ids.addAll(seeds.keySet());
        int growing = counts.values().stream().mapToInt(Integer::intValue).sum();
        List<FarmViewPayload.CropRow> rows = new ArrayList<>();
        for (String id : ids) {
            rows.add(new FarmViewPayload.CropRow(id, new ItemStack(Planting.item(id)).getHoverName().getString(),
                    mix.getOrDefault(id, 0), dev.concord.sim.CropMix.percent(counts.getOrDefault(id, 0), growing),
                    seeds.getOrDefault(id, 0L)));
        }
        rows.sort(java.util.Comparator.comparing(FarmViewPayload.CropRow::name));
        boolean noSeeds = mix.keySet().stream().noneMatch(seeds::containsKey);

        List<FarmViewPayload.Field> fields = new ArrayList<>();
        Map<Block, String> yields = new LinkedHashMap<>();
        for (List<Long> field : Farms.fields(plots)) {
            List<BlockPos> all = new ArrayList<>();
            List<BlockPos> unreachable = new ArrayList<>();
            int empty = 0;
            Map<Block, int[]> crops = new LinkedHashMap<>(); // plots, ripe, unripe that can grow, unripe that can't
            Map<Block, Long> ticks = new LinkedHashMap<>();
            Map<Block, Boolean> fits = new LinkedHashMap<>();
            for (long p : field) {
                BlockPos plot = Farms.unpack(p);
                all.add(plot);
                if (bad.contains(p)) unreachable.add(plot);
                BlockState st = level.getBlockState(plot.above());
                if (!(st.getBlock() instanceof CropBlock c)) {
                    empty++;
                    continue;
                }
                int[] n = crops.computeIfAbsent(c, k -> new int[4]);
                n[0]++;
                if (c.isMaxAge(st)) {
                    n[1]++;
                } else {
                    long t = Farms.ticksToRipe(level, plot);
                    if (t < 0) {
                        n[3]++;
                    } else {
                        n[2]++;
                        ticks.merge(c, t, Long::sum);
                    }
                }
                fits.computeIfAbsent(c, k -> Jobs.wouldFit(level, data, s, plot));
                yields.computeIfAbsent(c, k -> yieldText(level, plot, c));
            }
            List<FarmViewPayload.Crop> cropRows = new ArrayList<>();
            crops.forEach((c, n) -> {
                int unripe = n[0] - n[1];
                int t = unripe == 0 ? 0 : n[2] == 0 ? -1 : (int) Math.min(Integer.MAX_VALUE, ticks.getOrDefault(c, 0L) / n[2]);
                cropRows.add(new FarmViewPayload.Crop(c.getName().getString(), n[0], n[1], t, yields.get(c), fits.get(c)));
            });
            fields.add(new FarmViewPayload.Field(all, unreachable, empty, empty > 0 && noSeeds, cropRows));
        }
        int wanted = Jobs.wanted(plots.size() - bad.size());
        return new FarmViewPayload(farm, s.name(), problem, new FarmViewPayload.Staff(workers, wanted), rows, fields);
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
