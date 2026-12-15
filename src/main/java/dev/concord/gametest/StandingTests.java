package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.data.VillagerRecord;
import dev.concord.room.Box;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Labour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static dev.concord.gametest.Yard.Step.until;

/**
 * Plants that stand from harvest to harvest on a farm (settlement/Standing), three in a row:
 * sugar cane three high is cut down to its base; ripe berry bushes are picked and left; and (with
 * Farmer's Delight, which the test server runs with) tomatoes are sown from the mix, and the vines,
 * set ripe by hand, picked and left standing. What's taken is hauled each time.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class StandingTests {
    private StandingTests() {
    }

    private static final BlockPos FARM = new BlockPos(4, 0, 10);
    private static final int X0 = 6, Z = 9, PLOTS = 3;

    private static BlockPos plot(int i) {
        return new BlockPos(X0 + i, -1, Z);
    }

    /** The yard with a farm marked over the row of plots (set down by the caller first), a farmer on shift. */
    private static Yard farm(GameTestHelper helper, boolean bodies, String name) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return null;
        y.place(FARM, ConcordRegistry.FARM.get());
        BlockPos a = y.abs(plot(0)), b = y.abs(plot(PLOTS - 1));
        y.data.setMarks(y.dim, y.abs(FARM), List.of(Box.of(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ())));
        Farms.forget(y.level, y.abs(FARM));
        y.clock(9, 0);
        y.staff(FARM, y.worker());
        return y;
    }

    private static String state(Yard y, VillagerRecord v, Item given) {
        int ripe = 0;
        for (int i = 0; i < PLOTS; i++) if (Farms.ripe(y.level, y.abs(plot(i)))) ripe++;
        return String.format(java.util.Locale.ROOT, "%d plots, %d ripe, stockpile %d, %s holds %d, status %s",
                Farms.plots(y.level, y.data, y.dim, y.abs(FARM)).size(), ripe, y.stocked(given), v.name(), y.hands(v).carriedCount(),
                Labour.status(y.level, v, y.abs(FARM)));
    }

    /** Cane three high on sand by water: cut to its base, two canes a plot hauled. */
    @GameTest(template = Yard.TEMPLATE, batch = "standing_cane", timeoutTicks = 2600)
    public static void aFarmerCutsTallCaneAndLeavesItsBase(GameTestHelper helper) {
        for (int i = 0; i < PLOTS; i++) {
            helper.setBlock(plot(i), Blocks.SAND);
            helper.setBlock(plot(i).south(), Blocks.WATER);
            for (int h = 1; h <= 3; h++) helper.setBlock(plot(i).above(h), Blocks.SUGAR_CANE);
        }
        Yard y = farm(helper, true, "cane, body");
        if (y == null) return;
        VillagerRecord v = y.worker();
        y.run(until("the cane cut to its base and hauled", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            int bases = 0, above = 0;
            for (int i = 0; i < PLOTS; i++) {
                if (y.level.getBlockState(y.abs(plot(i)).above()).is(Blocks.SUGAR_CANE)) bases++;
                if (!y.level.getBlockState(y.abs(plot(i)).above(2)).isAir()) above++;
            }
            boolean done = bases == PLOTS && above == 0 && y.stocked(Items.SUGAR_CANE) == 2 * PLOTS && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v, Items.SUGAR_CANE) + ", " + bases + " bases, " + above + " uncut";
        }).then(() -> y.log("cane: %s", state(y, v, Items.SUGAR_CANE))));
    }

    /** Ripe berry bushes: picked as a hand would, the bushes left to fruit again. */
    @GameTest(template = Yard.TEMPLATE, batch = "standing_berries", timeoutTicks = 2600)
    public static void aFarmerPicksBerryBushesAndLeavesThem(GameTestHelper helper) {
        for (int i = 0; i < PLOTS; i++) {
            helper.setBlock(plot(i), Blocks.GRASS_BLOCK);
            helper.setBlock(plot(i).above(), Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3));
        }
        Yard y = farm(helper, false, "berries, unseen");
        if (y == null) return;
        VillagerRecord v = y.worker();
        y.run(until("the bushes picked and the berries hauled", 2400, () -> {
            int picked = 0;
            for (int i = 0; i < PLOTS; i++) {
                BlockState st = y.level.getBlockState(y.abs(plot(i)).above());
                if (st.is(Blocks.SWEET_BERRY_BUSH) && st.getValue(SweetBerryBushBlock.AGE) < 3) picked++;
            }
            boolean done = picked == PLOTS && y.stocked(Items.SWEET_BERRIES) >= 2 * PLOTS && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v, Items.SWEET_BERRIES) + ", " + picked + " picked";
        }).then(() -> y.log("berries: %s", state(y, v, Items.SWEET_BERRIES))));
    }

    /** Tomatoes: sown on farmland from the mix; the vines, ripe, are picked and left. */
    @GameTest(template = Yard.TEMPLATE, batch = "standing_tomatoes", timeoutTicks = 5000)
    public static void aFarmerSowsTomatoesAndPicksTheVines(GameTestHelper helper) {
        ResourceLocation seedKey = ResourceLocation.fromNamespaceAndPath("farmersdelight", "tomato_seeds");
        if (!BuiltInRegistries.ITEM.containsKey(seedKey)) {
            helper.succeed();
            return;
        }
        Item seed = BuiltInRegistries.ITEM.get(seedKey);
        Item tomato = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("farmersdelight", "tomato"));
        Block budding = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("farmersdelight", "budding_tomatoes"));
        CropBlock vine = (CropBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("farmersdelight", "tomatoes"));
        for (int i = 0; i < PLOTS; i++) helper.setBlock(plot(i), Blocks.FARMLAND);
        Yard y = farm(helper, true, "tomatoes, body");
        if (y == null) return;
        y.data.setCropMix(y.dim, y.abs(FARM), Map.of(seedKey.toString(), 100));
        y.stock(seed, PLOTS);
        VillagerRecord v = y.worker();
        Supplier<Integer> sown = () -> {
            int n = 0;
            for (int i = 0; i < PLOTS; i++) if (y.level.getBlockState(y.abs(plot(i)).above()).is(budding)) n++;
            return n;
        };
        y.run(until("every plot sown with tomatoes", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            return sown.get() == PLOTS ? null : state(y, v, tomato) + ", " + sown.get() + " sown";
        }).then(() -> {
            for (int i = 0; i < PLOTS; i++) y.level.setBlock(y.abs(plot(i)).above(), vine.getStateForAge(vine.getMaxAge()), Block.UPDATE_ALL);
        }), until("the vines picked and left, the tomatoes hauled", 2400, () -> {
            int standing = 0, ripe = 0;
            for (int i = 0; i < PLOTS; i++) {
                BlockState st = y.level.getBlockState(y.abs(plot(i)).above());
                if (st.is(vine)) standing++;
                if (st.is(vine) && vine.isMaxAge(st)) ripe++;
            }
            boolean done = standing == PLOTS && ripe == 0 && y.stocked(tomato) >= PLOTS && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v, tomato) + ", " + standing + " vines, " + ripe + " ripe";
        }).then(() -> y.log("tomatoes: %s", state(y, v, tomato))));
    }
}
