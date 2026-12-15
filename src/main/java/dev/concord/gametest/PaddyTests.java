package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.data.VillagerRecord;
import dev.concord.room.Box;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Labour;
import dev.concord.settlement.Paddies;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

import static dev.concord.gametest.Yard.Step.until;

/**
 * A farm's flooded plots (settlement/Paddies), with Farmer's Delight's rice (the test server runs
 * with it: build.gradle's testMods; without it these pass having done nothing). A basin three by
 * three, mud under one block of water, so the middle plot is only reached by wading. First the
 * farmer sows it from the rice in the stockpile; then, the plants set grown with ripe panicles on
 * them by hand (random ticks are off in a test world), they pick the panicles and haul them, and
 * every plant is left standing.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class PaddyTests {
    private PaddyTests() {
    }

    private static final BlockPos FARM = new BlockPos(4, 0, 10);
    private static final int X0 = 6, Z0 = 9, SIDE = 3, PLOTS = SIDE * SIDE;

    private static Block block(String path) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("farmersdelight", path));
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("farmersdelight", path));
    }

    private static List<BlockPos> plots() {
        List<BlockPos> out = new ArrayList<>();
        for (int x = 0; x < SIDE; x++) for (int z = 0; z < SIDE; z++) out.add(new BlockPos(X0 + x, -2, Z0 + z));
        return out;
    }

    private static int count(Yard y, int up, Block of) {
        int n = 0;
        for (BlockPos p : plots()) if (y.level.getBlockState(y.abs(p).above(up)).is(of)) n++;
        return n;
    }

    private static void paddy(GameTestHelper helper, boolean bodies, String name) {
        if (!Paddies.any()) {
            helper.succeed(); // no water crop in the game: nothing to test
            return;
        }
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return;
        Block rice = block("rice"), panicles = block("rice_panicles");
        Item seed = item("rice"), panicle = item("rice_panicle");
        for (BlockPos p : plots()) {
            helper.setBlock(p, Blocks.MUD);
            helper.setBlock(p.above(), Blocks.WATER);
        }
        y.place(FARM, ConcordRegistry.FARM.get());
        BlockPos a = y.abs(new BlockPos(X0, -2, Z0)), b = y.abs(new BlockPos(X0 + SIDE - 1, -2, Z0 + SIDE - 1));
        y.data.setMarks(y.dim, y.abs(FARM), List.of(Box.of(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ())));
        Farms.forget(y.level, y.abs(FARM));
        y.clock(9, 0);
        y.staff(FARM, y.worker());
        y.stock(seed, PLOTS);
        VillagerRecord v = y.worker();
        java.util.function.Supplier<String> state = () -> String.format(java.util.Locale.ROOT,
                "%d plots, %d sown, %d ripe, stockpile %d rice %d panicles, %s holds %d, status %s",
                Farms.plots(y.level, y.data, y.dim, y.abs(FARM)).size(), count(y, 1, rice), count(y, 2, panicles), y.stocked(seed),
                y.stocked(panicle), v.name(), y.hands(v).carriedCount(), Labour.status(y.level, v, y.abs(FARM)));
        y.run(until("every flooded plot sown", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            return count(y, 1, rice) == PLOTS && y.stocked(seed) == 0 ? null : state.get();
        }).then(() -> {
            // Grown by hand: the plants full grown, ripe panicles on them.
            IntegerProperty age = (IntegerProperty) rice.getStateDefinition().getProperty("age");
            for (BlockPos p : plots()) {
                BlockPos in = y.abs(p).above();
                BlockState grown = y.level.getBlockState(in);
                for (int i : age.getPossibleValues()) if (i > grown.getValue(age)) grown = grown.setValue(age, i);
                y.level.setBlock(in, grown, Block.UPDATE_ALL);
                CropBlock top = (CropBlock) panicles;
                y.level.setBlock(in.above(), top.getStateForAge(top.getMaxAge()), Block.UPDATE_ALL);
            }
        }), until("the panicles picked and hauled, the plants left standing", 2400, () -> {
            boolean done = count(y, 2, panicles) == 0 && count(y, 1, rice) == PLOTS && y.stocked(panicle) == PLOTS && y.hands(v).carriedCount() == 0;
            return done ? null : state.get();
        }).then(() -> y.log("paddy: %s", state.get())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "paddy_body", timeoutTicks = 5000)
    public static void aFarmerSowsAndPicksAFloodedFieldWithABody(GameTestHelper helper) {
        paddy(helper, true, "paddy, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "paddy_unseen", timeoutTicks = 5000)
    public static void aFarmerSowsAndPicksAFloodedFieldWithoutABody(GameTestHelper helper) {
        paddy(helper, false, "paddy, unseen");
    }
}
