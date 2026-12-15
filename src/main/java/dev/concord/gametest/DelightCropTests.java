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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.concord.gametest.Yard.Step.until;

/**
 * Another mod's farmland crops on a Concord farm, with Farmer's Delight's (the test server runs
 * with it; without it these pass having done nothing): a cabbage, whose seed isn't what it gives,
 * and an onion, which is its own seed. The mix set to the crop as the Farm screen would, its seed
 * in the stockpile: the farmer sows nine plots; set ripe by hand, they're harvested, the crop
 * hauled, and every plot sown again.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class DelightCropTests {
    private DelightCropTests() {
    }

    private static final BlockPos FARM = new BlockPos(4, 0, 10);
    private static final int X0 = 6, Z0 = 9, SIDE = 3, PLOTS = SIDE * SIDE;

    private static List<BlockPos> plots() {
        List<BlockPos> out = new ArrayList<>();
        for (int x = 0; x < SIDE; x++) for (int z = 0; z < SIDE; z++) out.add(new BlockPos(X0 + x, -1, Z0 + z));
        return out;
    }

    private static void grows(GameTestHelper helper, boolean bodies, String name, String seedId, String cropBlock, String gives) {
        ResourceLocation seedKey = ResourceLocation.fromNamespaceAndPath("farmersdelight", seedId);
        if (!BuiltInRegistries.ITEM.containsKey(seedKey)) {
            helper.succeed();
            return;
        }
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return;
        Item seed = BuiltInRegistries.ITEM.get(seedKey);
        Item given = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("farmersdelight", gives));
        CropBlock crop = (CropBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("farmersdelight", cropBlock));
        for (BlockPos p : plots()) helper.setBlock(p, Blocks.FARMLAND);
        y.place(FARM, ConcordRegistry.FARM.get());
        BlockPos a = y.abs(new BlockPos(X0, -1, Z0)), b = y.abs(new BlockPos(X0 + SIDE - 1, -1, Z0 + SIDE - 1));
        y.data.setMarks(y.dim, y.abs(FARM), List.of(Box.of(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ())));
        y.data.setCropMix(y.dim, y.abs(FARM), Map.of(seedKey.toString(), 100));
        Farms.forget(y.level, y.abs(FARM));
        y.clock(9, 0);
        y.staff(FARM, y.worker());
        y.stock(seed, PLOTS);
        VillagerRecord v = y.worker();
        java.util.function.IntSupplier growing = () -> {
            int n = 0;
            for (BlockPos p : plots()) if (y.level.getBlockState(y.abs(p).above()).is(crop)) n++;
            return n;
        };
        java.util.function.IntSupplier ripe = () -> {
            int n = 0;
            for (BlockPos p : plots()) if (Farms.ripe(y.level, y.abs(p))) n++;
            return n;
        };
        java.util.function.Supplier<String> state = () -> String.format(java.util.Locale.ROOT,
                "%d growing, %d ripe, stockpile %d seed %d crop, %s holds %d, status %s", growing.getAsInt(), ripe.getAsInt(),
                y.stocked(seed), y.stocked(given), v.name(), y.hands(v).carriedCount(), Labour.status(y.level, v, y.abs(FARM)));
        y.run(until("every plot sown", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            return growing.getAsInt() == PLOTS ? null : state.get();
        }).then(() -> {
            for (BlockPos p : plots()) y.level.setBlock(y.abs(p).above(), crop.getStateForAge(crop.getMaxAge()), Block.UPDATE_ALL);
        }), until("harvested, hauled and sown again", 2400, () -> {
            boolean done = ripe.getAsInt() == 0 && growing.getAsInt() == PLOTS && y.stocked(given) > 0 && y.hands(v).carriedCount() == 0;
            return done ? null : state.get();
        }).then(() -> y.log("crop: %s", state.get())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "delight_cabbage", timeoutTicks = 5000)
    public static void aFarmGrowsAnotherModsCropFromItsSeed(GameTestHelper helper) {
        grows(helper, true, "cabbages, body", "cabbage_seeds", "cabbages", "cabbage");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "delight_onion", timeoutTicks = 5000)
    public static void aFarmGrowsAnotherModsCropThatIsItsOwnSeed(GameTestHelper helper) {
        grows(helper, false, "onions, unseen", "onion", "onions", "onion");
    }
}
