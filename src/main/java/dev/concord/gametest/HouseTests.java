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

    /** Whoever lives there lights and feeds it with what the House may burn, and only that. */
    private static void stoked(GameTestHelper helper, boolean bodies, net.minecraft.world.item.Item may, net.minecraft.world.item.Item not) {
        Yard y = Yard.found(helper, bodies, bodies ? "house, stoked" : "house, stoked unseen");
        if (y == null) return;
        Yard.house(helper, 11, 0);
        BlockPos fire = new BlockPos(14, 0, 3), at = new BlockPos(14, 0, 1);
        bed(helper);
        y.place(at, ConcordRegistry.HOUSE.get());
        // As a player sets one down in the House's working space: a machine of a workshop's isn't let in, a firebox is.
        var refused = dev.concord.settlement.Accessories.refusal(y.level, helper.absolutePos(fire), ConcordRegistry.FIREBOX.get());
        if (refused.isPresent()) helper.fail("a firebox was refused: " + refused.get().getString());
        helper.setBlock(fire, ConcordRegistry.FIREBOX.get());
        if (!bodies) dev.concord.data.ConcordData.get(y.level.getServer()).setAllowed(dev.concord.settlement.SettlementService.dimensionId(y.level),
                helper.absolutePos(at), dev.concord.settlement.Groups.FUEL, java.util.List.of(dev.concord.settlement.Planting.id(may)));
        y.stock(may, 40);
        y.stock(not, 40);
        y.clock(9, 0);
        dev.concord.block.FireboxBlockEntity box = helper.getBlockEntity(fire);
        y.run(Yard.Step.until("whoever lives there lights it", 4000, () -> box.lit() && y.stocked(may) == 28 ? null : "lit " + box.lit() + ", fuel " + y.stocked(may)),
                Yard.Step.hold("and nobody brings more than it wants, or what it may not burn", 1500, () -> y.stocked(may) == 28 && y.stocked(not) == 40 ? null
                        : "fuel " + y.stocked(may) + ", the other " + y.stocked(not)));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "house_stoked", timeoutTicks = 6000)
    public static void aHousesFireIsStokedByWhoLivesThere(GameTestHelper helper) {
        stoked(helper, true, net.minecraft.world.item.Items.CHARCOAL, net.minecraft.world.item.Items.OAK_PLANKS);
    }

    @GameTest(template = Yard.TEMPLATE, batch = "house_stoked_unseen", timeoutTicks = 6000)
    public static void aHousesFireIsStokedWithoutABody(GameTestHelper helper) {
        stoked(helper, false, net.minecraft.world.item.Items.OAK_PLANKS, net.minecraft.world.item.Items.CHARCOAL);
    }

    private static void bed(GameTestHelper helper) {
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        helper.setBlock(new BlockPos(12, 0, 2), bed.setValue(BedBlock.PART, BedPart.FOOT));
        helper.setBlock(new BlockPos(12, 0, 1), bed.setValue(BedBlock.PART, BedPart.HEAD));
    }
}
