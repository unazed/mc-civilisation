package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.StockpileViewPayload;
import dev.concord.sim.CropMix;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * What a farm plants: each farm has a target mix (seed item to percent), and every empty plot,
 * including one just harvested, gets the crop furthest below its share that has seeds in the
 * stockpiles (see CropMix). Crops are keyed by their seed item's id ("minecraft:carrot").
 */
public final class Planting {
    private static final Random RANDOM = new Random();
    private static List<Item> seedItems;

    private Planting() {
    }

    /** Every item that plants a crop on farmland (vanilla and modded). */
    public static List<Item> seedItems() {
        if (seedItems == null) {
            List<Item> out = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (item instanceof BlockItem bi && bi.getBlock() instanceof CropBlock) out.add(item);
            }
            seedItems = out;
        }
        return seedItems;
    }

    public static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    public static boolean isSeed(String id) {
        return seedItems().contains(item(id));
    }

    /** The seed of whatever is growing on a plot, or empty. */
    public static Optional<String> growing(Level level, BlockPos plot) {
        BlockPos pos = plot.above();
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof CropBlock crop)) return Optional.empty();
        ItemStack seed = crop.getCloneItemStack(level, pos, st);
        return seed.isEmpty() ? Optional.empty() : Optional.of(id(seed.getItem()));
    }

    /** Plots per crop across a farm. */
    public static Map<String, Integer> counts(Level level, Set<Long> plots) {
        Map<String, Integer> out = new HashMap<>();
        for (long p : plots) growing(level, Farms.unpack(p)).ifPresent(c -> out.merge(c, 1, Integer::sum));
        return out;
    }

    /** A farm's mix; a farm without one gets 100% of whatever grows most on it, or wheat. */
    public static Map<String, Integer> mix(ServerLevel level, ConcordData data, BlockPos farm) {
        String dim = SettlementService.dimensionId(level);
        Map<String, Integer> mix = data.cropMix(dim, farm);
        if (!mix.isEmpty()) return mix;
        Map<String, Integer> counts = counts(level, Farms.plots(level, data, dim, farm));
        String most = counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElse("minecraft:wheat_seeds");
        data.setCropMix(dim, farm, Map.of(most, 100));
        return data.cropMix(dim, farm);
    }

    /** Seeds in the stockpiles, per crop. */
    public static Map<String, Long> seeds(List<Stockpile> stockpiles) {
        Map<String, Long> out = new LinkedHashMap<>();
        Set<Item> crops = new HashSet<>(seedItems());
        for (Stockpile sp : stockpiles) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                if (e.count() > 0 && crops.contains(e.item().getItem())) out.merge(id(e.item().getItem()), e.count(), Long::sum);
            }
        }
        return out;
    }

    /** Whether any crop in the farm's mix has seeds to plant. */
    public static boolean canPlant(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        Map<String, Long> seeds = seeds(Logistics.sources(level, data, s, farm));
        return mix(level, data, farm).keySet().stream().anyMatch(seeds::containsKey);
    }

    /** Steps of the mix, in percent. */
    public static final int STEP = 10;

    /** A change from the farm screen: one step up or down for a crop, never past 100% in total. */
    public static void adjust(net.minecraft.server.level.ServerPlayer player, BlockPos farm, String crop, int step) {
        if (!(player.level() instanceof ServerLevel level) || !level.isLoaded(farm) || !Farms.isFarm(level, farm)) return;
        if (player.distanceToSqr(farm.getCenter()) > 16 * 16 || !isSeed(crop) || Math.abs(step) != 1) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(farm));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        Map<String, Integer> mix = new LinkedHashMap<>(mix(level, data, farm));
        int total = mix.values().stream().mapToInt(Integer::intValue).sum();
        int now = mix.getOrDefault(crop, 0);
        int next = Math.max(0, Math.min(100, now + step * STEP));
        if (next - now > 100 - total) return;
        mix.put(crop, next);
        data.setCropMix(dim, farm, mix);
        dev.concord.block.FarmControllerBlock.sendView(player, level, farm, true);
    }

    public static boolean empty(Level level, BlockPos plot) {
        return Farms.isPlot(level, plot) && level.getBlockState(plot.above()).isAir();
    }

    /**
     * Plants an empty plot with the crop the mix needs most, a seed taken from the stockpiles.
     * False if nothing could be planted (no seeds for any crop in the mix).
     */
    public static boolean plant(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos plot) {
        if (!empty(level, plot)) return false;
        String dim = SettlementService.dimensionId(level);
        List<Stockpile> stockpiles = Logistics.sources(level, data, s, farm);
        Map<String, Long> seeds = seeds(stockpiles);
        Set<Long> plots = Farms.plots(level, data, dim, farm);
        String crop = CropMix.choose(mix(level, data, farm), counts(level, plots), plots.size(), seeds.keySet(), RANDOM);
        if (crop == null) return false;
        Item seed = item(crop);
        if (!(seed instanceof BlockItem bi)) return false;
        BlockState state = bi.getBlock().defaultBlockState();
        if (!state.canSurvive(level, plot.above())) return false;
        ItemStack taken = ItemStack.EMPTY;
        for (Stockpile sp : stockpiles) {
            taken = sp.extract(new ItemStack(seed), 1);
            if (!taken.isEmpty()) break;
        }
        if (taken.isEmpty()) return false;
        Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
        level.setBlock(plot.above(), state, Block.UPDATE_ALL);
        return true;
    }
}
