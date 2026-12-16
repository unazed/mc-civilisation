package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.entity.ConcordVillager;
import dev.concord.settlement.Access;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/** Where a villager's body will and won't walk. */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class WalkTests {
    private WalkTests() {
    }

    /**
     * A counter with a cutting board on it (Farmer's Delight's: the test server runs with it) under a
     * ceiling two blocks above the counter: a villager fits on the counter's bare edge and not on
     * the board, which vanilla's pathfinder doesn't see. One standing on that edge walks off to a
     * spot on the floor; planning from the board's cell, it pushed against it for good, and every
     * villager whose path began there joined it (three stood at a workshop's board, found in play).
     */
    @GameTest(template = Yard.TEMPLATE, timeoutTicks = 200)
    public static void aVillagerOnACountersEdgeUnderALowCeilingWalksOff(GameTestHelper helper) {
        BlockPos counter = new BlockPos(8, 0, 10), spot = new BlockPos(5, 0, 10);
        var board = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "cutting_board"));
        if (board.isEmpty()) {
            helper.succeed();
            return;
        }
        helper.setBlock(counter, Blocks.SPRUCE_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP)
                .setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.EAST));
        helper.setBlock(counter.above(), board.get());
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) helper.setBlock(counter.offset(dx, 3, dz), Blocks.SPRUCE_PLANKS);
        ConcordVillager body = helper.spawn(ConcordRegistry.VILLAGER.get(), counter.getX() - 0.24f, 1f, counter.getZ() + 0.5f);
        Access.Destination to = new Access.Destination(helper.absolutePos(spot), List.of(helper.absolutePos(spot)), List.of(helper.absolutePos(spot)));
        helper.onEachTick(() -> {
            if (body.tickCount % 20 != 5 || !Access.canPlan(body)) return;
            Path p = Access.path(body, to);
            if (p != null) Access.go(body, p, 0.6);
        });
        helper.succeedWhen(() -> {
            if (!body.blockPosition().equals(helper.absolutePos(spot))) {
                helper.fail("the villager is at " + body.position() + ", not the spot on the floor");
            }
        });
    }
}
