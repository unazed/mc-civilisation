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
        crops.addAll(Paddies.seeds());
        for (Stockpile sp : stockpiles) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                if (e.count() > 0 && crops.contains(e.item().getItem())) out.merge(id(e.item().getItem()), e.count(), Long::sum);
            }
        }
        return out;
    }

    /** Seeds a farm can draw: in the stockpiles it takes from, each from those whose links give it. */
    public static Map<String, Long> seeds(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, farm)) {
            Stockpile.open(level, c).ifPresent(sp -> seeds(List.of(sp)).forEach((seed, n) -> {
                if (Logistics.provides(level, data, farm, c, seed)) out.merge(seed, n, Long::sum);
            }));
        }
        return out;
    }

    /** Seeds a sower has on them (a farmer's load, a harvest's drops), planted before any from the stockpiles. */
    public interface Hand {
        List<ItemStack> holding();

        /** Takes one of a seed; false if there's none. */
        boolean useUp(Item seed);
    }

    /** A harvest's drops as a hand: seed used comes out of the list. */
    public static Hand hand(List<ItemStack> drops) {
        return new Hand() {
            @Override
            public List<ItemStack> holding() {
                return drops;
            }

            @Override
            public boolean useUp(Item seed) {
                for (ItemStack d : drops) {
                    if (d.isEmpty() || !d.is(seed)) continue;
                    d.shrink(1);
                    return true;
                }
                return false;
            }
        };
    }

    /** The seeds among some items, per crop. */
    public static Map<String, Long> seedsIn(List<ItemStack> items) {
        Map<String, Long> out = new LinkedHashMap<>();
        Set<Item> crops = new HashSet<>(seedItems());
        for (ItemStack it : items) {
            if (!it.isEmpty() && crops.contains(it.getItem())) out.merge(id(it.getItem()), (long) it.getCount(), Long::sum);
        }
        return out;
    }

    /**
     * Of some seeds or saplings (item ids), those that would grow sown at a place now: all of them
     * unless a seasons mod is in the game (compat/Seasons). Nothing's sown out of its season: what's
     * already in the ground is the mod's to slow.
     */
    public static Set<String> inSeason(Level level, BlockPos at, Set<String> ids) {
        if (!dev.concord.compat.Seasons.present() || ids.isEmpty()) return ids;
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String id : ids) {
            if (!(item(id) instanceof BlockItem bi) || dev.concord.compat.Seasons.fertile(level, at, bi.getBlock())) out.add(id);
        }
        return out;
    }

    /** Where a farm's season is judged for the whole of it: over its first plot (the controller may be under a roof). */
    private static BlockPos spot(ServerLevel level, ConcordData data, BlockPos farm) {
        if (!dev.concord.compat.Seasons.present()) return farm;
        for (long p : Farms.plots(level, data, SettlementService.dimensionId(level), farm)) return Farms.unpack(p).above();
        return farm.above();
    }

    /** Whether any crop in the farm's mix has seeds to plant. */
    public static boolean canPlant(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        return canPlant(level, data, s, farm, null);
    }

    /** As above, counting what the sower has on them (null: nothing). */
    public static boolean canPlant(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, Hand hand) {
        Set<String> mix = inSeason(level, spot(level, data, farm), mix(level, data, farm).keySet());
        if (hand != null && seedsIn(hand.holding()).keySet().stream().anyMatch(mix::contains)) return true;
        // The settlement's cached stock first: with none of the mix anywhere, no stockpile is opened.
        Map<String, Long> stock = Economy.stock(level, data, s);
        if (mix.stream().noneMatch(id -> stock.getOrDefault(id, 0L) > 0)) return false;
        Map<String, Long> seeds = seeds(level, data, s, farm);
        return mix.stream().anyMatch(seeds::containsKey);
    }

    /**
     * The seed a farm's empty plots are waiting for, per crop, out of the crops there's seed for:
     * what the mix would plant on each in turn. Plots its workers can't reach don't count.
     */
    public static Map<String, Long> wanted(ServerLevel level, ConcordData data, BlockPos farm, Set<String> have) {
        Map<String, Long> out = new LinkedHashMap<>();
        have = inSeason(level, spot(level, data, farm), have);
        if (have.isEmpty()) return out;
        Set<Long> plots = Farms.plots(level, data, SettlementService.dimensionId(level), farm);
        Set<Long> bad = Farms.unreachable(level, data, farm);
        Map<String, Integer> mix = mix(level, data, farm);
        Map<String, Integer> counts = counts(level, plots);
        Random ties = new Random(farm.asLong()); // the same answer each time it's asked: a haul plans more than once
        for (long p : plots) {
            if (bad.contains(p) || !empty(level, Farms.unpack(p)) || Paddies.is(level, Farms.unpack(p))) continue; // flooded plots aren't the mix's
            String crop = CropMix.choose(mix, counts, plots.size(), have, ties);
            if (crop == null) break;
            counts.merge(crop, 1, Integer::sum);
            out.merge(crop, 1L, Long::sum);
        }
        return out;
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

    /** A plot with nothing on it: bare farmland, or a flooded plot with nothing sown in its water. */
    public static boolean empty(Level level, BlockPos plot) {
        return level.getBlockState(plot).getBlock() instanceof net.minecraft.world.level.block.FarmBlock
                ? level.getBlockState(plot.above()).isAir() : Paddies.empty(level, plot);
    }

    /**
     * Whether there's seed to sow a farm's flooded plots with: a water seed in season that the
     * stockpiles have. They're not the mix's: a flooded plot takes whichever water seed there is.
     */
    public static boolean canFlood(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        if (!Paddies.any()) return false;
        Map<String, Long> stock = Economy.stock(level, data, s);
        Set<String> have = new java.util.LinkedHashSet<>();
        for (Item seed : Paddies.seeds()) if (stock.getOrDefault(id(seed), 0L) > 0) have.add(id(seed));
        return !have.isEmpty() && !inSeason(level, spot(level, data, farm), have).isEmpty();
    }

    /** Sows a flooded plot with the first water seed in season that the farm's stockpiles have. */
    private static boolean flood(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos plot) {
        Set<String> stocked = seeds(level, data, s, farm).keySet(), have = new java.util.LinkedHashSet<>();
        for (Item seed : Paddies.seeds()) if (stocked.contains(id(seed))) have.add(id(seed));
        for (String crop : inSeason(level, plot.above(), have)) {
            Item seed = item(crop);
            BlockState state = Paddies.planted(seed);
            if (!state.canSurvive(level, plot.above())) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, farm, crop)) {
                ItemStack taken = sp.extract(new ItemStack(seed), 1);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
                level.setBlock(plot.above(), state, Block.UPDATE_ALL);
                return true;
            }
        }
        return false;
    }

    /**
     * Plants an empty plot with the crop the mix needs most, a seed taken from the stockpiles.
     * False if nothing could be planted (no seeds for any crop in the mix).
     */
    public static boolean plant(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos plot) {
        return plant(level, data, s, farm, plot, null);
    }

    /** As above, with the sower's own seed (null: none) counted and used before the stockpiles'. */
    public static boolean plant(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos plot, Hand hand) {
        if (!empty(level, plot)) return false;
        if (Paddies.is(level, plot)) return flood(level, data, s, farm, plot);
        String dim = SettlementService.dimensionId(level);
        Set<String> seeds = new HashSet<>(seeds(level, data, s, farm).keySet());
        if (hand != null) seeds.addAll(seedsIn(hand.holding()).keySet());
        seeds = new HashSet<>(inSeason(level, plot.above(), seeds));
        Set<Long> plots = Farms.plots(level, data, dim, farm);
        String crop = CropMix.choose(mix(level, data, farm), counts(level, plots), plots.size(), seeds, RANDOM);
        if (crop == null) return false;
        Item seed = item(crop);
        if (!(seed instanceof BlockItem bi)) return false;
        BlockState state = bi.getBlock().defaultBlockState();
        if (!state.canSurvive(level, plot.above())) return false;
        if (hand != null && hand.useUp(seed)) {
            // Their own seed: nothing is drawn from the stockpiles, so it makes no demand.
            level.setBlock(plot.above(), state, Block.UPDATE_ALL);
            return true;
        }
        ItemStack taken = ItemStack.EMPTY;
        for (Stockpile sp : Logistics.sources(level, data, s, farm, crop)) {
            taken = sp.extract(new ItemStack(seed), 1);
            if (!taken.isEmpty()) break;
        }
        if (taken.isEmpty()) return false;
        Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
        level.setBlock(plot.above(), state, Block.UPDATE_ALL);
        return true;
    }
}
