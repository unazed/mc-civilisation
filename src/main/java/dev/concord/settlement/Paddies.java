package dev.concord.settlement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;

/**
 * Flooded plots: a farm's plots that are mud under one block of water, for the crops sown in water
 * (the item tag {@code concord:water_seeds}: Farmer's Delight's rice, if it's in the game; with
 * none there are no flooded plots at all). The plant stands in the water on the plot, and what's
 * picked is the crop that grows on top of it: picked, the plant stays and grows another, so a
 * flooded plot is sown once. The water is only there or not: nothing draws on it.
 *
 * <p>A flooded plot is one of the farm's plots (Farms#isPlot) and is walked to, shared out and
 * tended as any other; what differs is here, asked by Planting (what's sown), Jobs#harvest (what's
 * picked) and Labour (what tending hurries).
 */
public final class Paddies {
    public static final TagKey<Item> SEEDS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("concord", "water_seeds"));

    private static List<Item> seeds;

    private Paddies() {
    }

    /** The items sown in water (block items only). Looked up again while there are none: tags load after the game starts. */
    public static List<Item> seeds() {
        if (seeds != null) return seeds;
        List<Item> out = new ArrayList<>();
        for (var h : BuiltInRegistries.ITEM.getTagOrEmpty(SEEDS)) if (h.value() instanceof BlockItem) out.add(h.value());
        if (!out.isEmpty()) seeds = List.copyOf(out);
        return out;
    }

    /** Tags were loaded again. */
    public static void reset() {
        seeds = null;
    }

    public static boolean any() {
        return !seeds().isEmpty();
    }

    /** Whether a block is a water plant's (what a water seed sets). */
    private static boolean plant(BlockState st) {
        for (Item seed : seeds()) if (st.is(((BlockItem) seed).getBlock())) return true;
        return false;
    }

    /** A flooded plot: mud, with one block of still water on it (bare, or a water plant standing in it). */
    public static boolean is(BlockGetter level, BlockPos pos) {
        if (!level.getBlockState(pos).is(Blocks.MUD) || !any()) return false;
        BlockState in = level.getBlockState(pos.above());
        if (!in.getFluidState().isSourceOfType(Fluids.WATER) || !(in.is(Blocks.WATER) || plant(in))) return false;
        return level.getFluidState(pos.above(2)).isEmpty();
    }

    /** A flooded plot with nothing sown in it. */
    public static boolean empty(BlockGetter level, BlockPos plot) {
        return is(level, plot) && level.getBlockState(plot.above()).is(Blocks.WATER);
    }

    /** Where what's picked grows: on top of the plant. */
    public static BlockPos top(BlockPos plot) {
        return plot.above(2);
    }

    /** A flooded plot whose plant has a ripe crop on top. */
    public static boolean ripe(BlockGetter level, BlockPos plot) {
        BlockState st = level.getBlockState(top(plot));
        return st.getBlock() instanceof CropBlock c && c.isMaxAge(st) && is(level, plot);
    }

    /** What a seed sets in the water. */
    public static BlockState planted(Item seed) {
        return ((BlockItem) seed).getBlock().defaultBlockState();
    }

    /** Tending: a random tick for the plant while it's growing, then for the crop on it. */
    public static void tend(ServerLevel level, BlockPos plot) {
        BlockPos up = top(plot);
        BlockState st = level.getBlockState(up);
        if (st.getBlock() instanceof CropBlock c) {
            if (!c.isMaxAge(st)) st.randomTick(level, up, level.random);
            return;
        }
        BlockState in = level.getBlockState(plot.above());
        if (plant(in)) in.randomTick(level, plot.above(), level.random);
    }

    /** The crops standing on a farm's flooded plots, for what they drop. */
    public static List<Block> crops(BlockGetter level, Iterable<Long> plots) {
        List<Block> out = new ArrayList<>();
        if (!any()) return out;
        for (long p : plots) {
            Block b = level.getBlockState(top(Farms.unpack(p))).getBlock();
            if (b instanceof CropBlock && !out.contains(b) && is(level, Farms.unpack(p))) out.add(b);
        }
        return out;
    }
}
