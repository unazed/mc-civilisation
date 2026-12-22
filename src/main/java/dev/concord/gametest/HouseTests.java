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

/** What living in a House is worth goes by its lamplight and warmth. */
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
        BlockPos at = new BlockPos(14, 0, 1), head = new BlockPos(12, 0, 1), foot = new BlockPos(12, 0, 2);
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        helper.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT));
        helper.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD));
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
}
