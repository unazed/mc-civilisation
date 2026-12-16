package dev.concord.settlement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Plants that stand from one harvest to the next: what's taken leaves the plant growing, so
 * there's no sowing after it. Two kinds, each a block tag:
 *
 * <ul>
 * <li><b>Column crops</b> ({@code concord:column_crops}: sugar cane, bamboo, cactus, kelp): cut above
 * their base once they stand {@link #TALL} high.</li>
 * <li><b>Picked crops</b> ({@code concord:picked_crops}: a sweet berry bush, Farmer's Delight's
 * tomato vine): picked when ripe as a hand would pick them (the block's own use, so what's given
 * and what's left is the block's to say), up a vine as far as it's climbed.</li>
 * </ul>
 *
 * <p>The ground under one, inside a farm's marks, is one of the farm's plots ({@link #is}) for as
 * long as the plant stands: the owner plants it, and the farm keeps it cut or picked (there's no
 * telling bare sand meant for cane from any other). A picked crop that's sown on farmland (a
 * tomato: the item tag {@code concord:farmland_seeds}, seeds whose block isn't a crop block) is in
 * the farm's mix like any seed, and sown by the farmer.
 */
public final class Standing {
    public static final TagKey<Block> COLUMNS = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("concord", "column_crops"));
    public static final TagKey<Block> PICKED = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("concord", "picked_crops"));
    public static final TagKey<Item> SEEDS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("concord", "farmland_seeds"));

    /** How high a column crop stands before it's cut (its base is left). */
    public static final int TALL = 3;
    /** How far up a column or a vine is looked at. */
    private static final int HIGHEST = 24;

    private static List<Item> seeds;

    private Standing() {
    }

    /** Seeds sown on farmland whose block isn't a crop block. Looked up again while there are none (tags load late). */
    public static List<Item> seeds() {
        if (seeds != null) return seeds;
        List<Item> out = new ArrayList<>();
        for (var h : BuiltInRegistries.ITEM.getTagOrEmpty(SEEDS)) if (h.value() instanceof BlockItem) out.add(h.value());
        if (!out.isEmpty()) seeds = List.copyOf(out);
        return out;
    }

    public static void reset() {
        seeds = null;
        PICKED_GOODS.clear();
    }

    public static boolean column(BlockState st) {
        return st.is(COLUMNS);
    }

    public static boolean picked(BlockState st) {
        return st.is(PICKED);
    }

    /** Whether a plot's plant is one of these (whatever the plot: a tomato vine stands on farmland). */
    public static boolean on(BlockGetter level, BlockPos plot) {
        BlockState up = level.getBlockState(plot.above());
        return column(up) || picked(up);
    }

    /** The ground under a standing plant: a plot of its own kind (farmland under one is a plot already). */
    public static boolean is(BlockGetter level, BlockPos pos) {
        if (!on(level, pos)) return false;
        BlockState at = level.getBlockState(pos);
        return !column(at) && !picked(at);
    }

    /**
     * For a column standing in water more than one deep (kelp): the top of the water over it, where
     * it's worked from (nobody stands on the bottom of a pond). Null for anything else.
     */
    public static BlockPos surface(BlockGetter level, BlockPos plot) {
        if (!column(level.getBlockState(plot.above())) || level.getFluidState(plot.above(2)).isEmpty()) return null;
        int h = 1;
        while (h < HIGHEST && !level.getFluidState(plot.above(h + 1)).isEmpty()) h++;
        return plot.above(h).immutable();
    }

    private static int height(BlockGetter level, BlockPos plot) {
        int h = 0;
        while (h < HIGHEST && column(level.getBlockState(plot.above(h + 1)))) h++;
        return h;
    }

    private static boolean ripe(BlockState st) {
        int[] age = age(st);
        return age != null && age[0] >= age[1];
    }

    /** A picked plant's age and the age it's ripe at, or null (no age to it). */
    private static int[] age(BlockState st) {
        if (st.getBlock() instanceof CropBlock c) return new int[]{c.getAge(st), c.getMaxAge()};
        for (Property<?> p : st.getProperties()) {
            if (p instanceof IntegerProperty age && p.getName().equals("age")) {
                int most = 0;
                for (int v : age.getPossibleValues()) most = Math.max(most, v);
                return new int[]{st.getValue(age), most};
            }
        }
        return null;
    }

    /** The plant on a plot as one block, whatever part of it stands there (kelp for a kelp stem, bamboo for a shoot). */
    public static Block kind(net.minecraft.world.level.LevelReader level, BlockPos plot) {
        BlockState st = level.getBlockState(plot.above());
        ItemStack as = st.getBlock().getCloneItemStack(level, plot.above(), st);
        return as.getItem() instanceof BlockItem b ? b.getBlock() : st.getBlock();
    }

    /**
     * How far along a plot's plant is, and the stage it's taken at: a column by its height (up to
     * {@link #TALL}), a picked plant by its age.
     */
    public static int[] stage(BlockGetter level, BlockPos plot) {
        BlockState up = level.getBlockState(plot.above());
        if (column(up)) return new int[]{Math.min(TALL, height(level, plot)) - 1, TALL - 1};
        int[] age = age(up);
        return age == null ? new int[]{0, 1} : new int[]{Math.min(age[0], age[1]), age[1]};
    }

    /** Whether there's something to take: a column grown tall, or a ripe one anywhere up a picked plant. */
    public static boolean ripe(BlockGetter level, BlockPos plot) {
        BlockState up = level.getBlockState(plot.above());
        if (column(up)) return height(level, plot) >= TALL;
        for (int h = 1; h <= HIGHEST && picked(up); up = level.getBlockState(plot.above(++h))) if (ripe(up)) return true;
        return false;
    }

    /** What cutting a tall column would give, top first, with where each comes from. Empty: not tall yet. */
    public static List<BlockPos> toCut(BlockGetter level, BlockPos plot) {
        List<BlockPos> out = new ArrayList<>();
        int h = height(level, plot);
        if (h < TALL) return out;
        for (int i = h; i >= 2; i--) out.add(plot.above(i));
        return out;
    }

    /**
     * Picks every ripe block up a picked plant as a hand would (the block's own use), and gathers
     * what that threw out. The plant's left as the block leaves it.
     */
    public static List<ItemStack> pick(ServerLevel level, BlockPos plot) {
        List<ItemStack> out = new ArrayList<>();
        Player hand = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        for (int h = 1; h <= HIGHEST; h++) {
            BlockPos pos = plot.above(h);
            BlockState st = level.getBlockState(pos);
            if (!picked(st)) break;
            if (!ripe(st)) continue;
            AABB near = new AABB(pos).inflate(1.5);
            Set<Integer> before = new HashSet<>();
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, near)) before.add(e.getId());
            hand.getInventory().clearContent();
            st.useWithoutItem(level, hand, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, near)) {
                if (before.contains(e.getId()) || e.getItem().isEmpty()) continue;
                out.add(e.getItem().copy());
                e.discard();
            }
            // A block that hands what it gives straight to whoever picked it.
            for (int i = 0; i < hand.getInventory().getContainerSize(); i++) {
                ItemStack got = hand.getInventory().getItem(i);
                if (!got.isEmpty()) out.add(got.copy());
            }
            hand.getInventory().clearContent();
        }
        return out;
    }

    /** Tending: a random tick for the top of a column (where it grows), or for each block of a picked plant not yet ripe. */
    public static void tend(ServerLevel level, BlockPos plot) {
        int h = height(level, plot);
        if (h > 0) {
            BlockPos top = plot.above(h);
            level.getBlockState(top).randomTick(level, top, level.random);
            return;
        }
        for (int i = 1; i <= HIGHEST; i++) {
            BlockPos pos = plot.above(i);
            BlockState st = level.getBlockState(pos);
            if (!picked(st)) break;
            if (!ripe(st)) st.randomTick(level, pos, level.random);
        }
    }

    /** What a farm's standing plants give (item ids): a column its own item, a picked plant what it drops ripe. */
    public static Set<String> goods(ServerLevel level, Iterable<Long> plots) {
        Set<String> out = new LinkedHashSet<>();
        Set<Block> seen = new HashSet<>();
        for (long p : plots) {
            BlockPos plot = Farms.unpack(p);
            BlockState up = level.getBlockState(plot.above());
            if (!(column(up) || picked(up)) || !seen.add(up.getBlock())) continue;
            if (column(up)) {
                for (ItemStack d : Block.getDrops(up, level, plot.above(), null)) if (!d.isEmpty()) out.add(Planting.id(d.getItem()));
                continue;
            }
            out.addAll(PICKED_GOODS.computeIfAbsent(up.getBlock(), b -> pickedGoods(level, plot.above(), up)));
        }
        return out;
    }

    /** What each picked plant gives, learnt once (Logistics.ROLLS: a rare by-product learnt afresh each time came and went). */
    private static final Map<Block, List<String>> PICKED_GOODS = new HashMap<>();

    /** Its ripest state's drops over many harvests (what's picked is among what breaking it gives): the usual first, by-products after. */
    private static List<String> pickedGoods(ServerLevel level, BlockPos at, BlockState up) {
        BlockState ripest = up;
        for (BlockState st : up.getBlock().getStateDefinition().getPossibleStates()) if (ripe(st)) ripest = st;
        Map<String, Integer> seen = new java.util.LinkedHashMap<>();
        for (int i = 0; i < Logistics.ROLLS; i++) {
            Set<String> once = new HashSet<>();
            for (ItemStack d : Block.getDrops(ripest, level, at, null)) {
                if (!d.isEmpty() && !seeds().contains(d.getItem()) && once.add(Planting.id(d.getItem()))) seen.merge(Planting.id(d.getItem()), 1, Integer::sum);
            }
        }
        List<String> out = new ArrayList<>();
        seen.forEach((item, n) -> {
            if (n >= Logistics.COMMON) out.add(item);
        });
        seen.forEach((item, n) -> {
            if (n < Logistics.COMMON) out.add(item);
        });
        return List.copyOf(out);
    }
}
