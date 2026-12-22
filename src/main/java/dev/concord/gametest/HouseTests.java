package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.HeatSourceBlockEntity;
import dev.concord.settlement.Homes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** What living in a House is worth goes by its lamplight and warmth, and those living there keep its fire in. */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class HouseTests {
    private HouseTests() {
    }

    private static Homes.House house(Yard y, BlockPos at) {
        return Homes.compute(y.level, y.data, y.settlement).houses().stream().filter(h -> h.controller().equals(y.abs(at))).findFirst().orElse(null);
    }

    private static double best(Yard y) {
        return Homes.compute(y.level, y.data, y.settlement).homes().values().stream().filter(b -> b.house() != null).mapToDouble(Homes.Bed::quality).max().orElse(0);
    }

    @GameTest(template = Yard.TEMPLATE, batch = "house_quality", timeoutTicks = 2400)
    public static void aHouseIsBetterToLiveInLitAndWarm(GameTestHelper helper) {
        Yard y = Yard.found(helper, false, "house, quality");
        if (y == null) return;
        Yard.house(helper, 11, 0);
        BlockPos at = new BlockPos(14, 0, 1);
        bed(helper);
        y.place(at, ConcordRegistry.HOUSE.get());
        helper.runAfterDelay(300, () -> {
            Homes.House dark = house(y, at);
            double before = best(y);
            if (dark == null || dark.living().people() != 1 || dark.living().light() > 1) {
                y.fail("one was to live there in the dark: " + dark);
                return;
            }
            helper.setBlock(new BlockPos(14, 0, 3), Blocks.LANTERN);
            BlockPos fire = new BlockPos(14, 0, 2);
            helper.setBlock(fire, ConcordRegistry.HEAT_SOURCE.get());
            helper.<HeatSourceBlockEntity>getBlockEntity(fire).set(true, 0, 2000); // the walls take most of a day of a fire to warm
            helper.runAfterDelay(1600, () -> {
                Homes.House lit = house(y, at);
                double after = best(y);
                Yard.LOG.info("house test: {} at {} then {} at {}", dark.living(), before, lit == null ? null : lit.living(), after);
                if (lit == null || lit.living().light() < 10) y.fail("it isn't lit: " + lit);
                else if (lit.living().celsius() < dark.living().celsius() + 0.1) y.fail("it isn't warmer: " + lit.living() + " from " + dark.living());
                else if (after < before + 0.14) y.fail("living there went from " + before + " to " + after);
                else y.succeed();
            });
        });
    }

    private static void stoked(GameTestHelper helper, boolean bodies) {
        Yard y = Yard.found(helper, bodies, bodies ? "house, stoked" : "house, stoked unseen");
        if (y == null) return;
        Yard.house(helper, 11, 0);
        BlockPos fire = new BlockPos(14, 0, 3);
        bed(helper);
        helper.setBlock(fire, ConcordRegistry.FIREBOX.get());
        y.place(new BlockPos(14, 0, 1), ConcordRegistry.HOUSE.get());
        y.stock(net.minecraft.world.item.Items.OAK_PLANKS, 40);
        y.stock(net.minecraft.world.item.Items.CHARCOAL, 40);
        y.clock(9, 0);
        dev.concord.block.FireboxBlockEntity box = helper.getBlockEntity(fire);
        y.run(Yard.Step.until("whoever lives there lights it", 4000, () -> box.lit() && y.stocked(net.minecraft.world.item.Items.CHARCOAL) == 28 ? null
                        : "lit " + box.lit() + ", charcoal " + y.stocked(net.minecraft.world.item.Items.CHARCOAL)),
                Yard.Step.hold("and nobody brings more than it wants, or wood", 1500, () -> y.stocked(net.minecraft.world.item.Items.CHARCOAL) == 28
                        && y.stocked(net.minecraft.world.item.Items.OAK_PLANKS) == 40 ? null : "charcoal " + y.stocked(net.minecraft.world.item.Items.CHARCOAL)
                        + ", planks " + y.stocked(net.minecraft.world.item.Items.OAK_PLANKS)));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "house_stoked", timeoutTicks = 6000)
    public static void aHousesFireIsStokedByWhoLivesThere(GameTestHelper helper) {
        stoked(helper, true);
    }

    @GameTest(template = Yard.TEMPLATE, batch = "house_stoked_unseen", timeoutTicks = 6000)
    public static void aHousesFireIsStokedWithoutABody(GameTestHelper helper) {
        stoked(helper, false);
    }

    private static void bed(GameTestHelper helper) {
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        helper.setBlock(new BlockPos(12, 0, 2), bed.setValue(BedBlock.PART, BedPart.FOOT));
        helper.setBlock(new BlockPos(12, 0, 1), bed.setValue(BedBlock.PART, BedPart.HEAD));
    }
}
