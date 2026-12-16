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

    /** A villager left standing in an open gate with nowhere to go walks on to the ground beside it (the first try crashed the server: found in play). */
    @GameTest(template = Yard.TEMPLATE, timeoutTicks = 200)
    public static void aVillagerStoppedInAFenceGateStepsOffIt(GameTestHelper helper) {
        BlockPos gate = new BlockPos(4, 0, 10);
        helper.setBlock(gate.north(), Blocks.OAK_FENCE);
        helper.setBlock(gate.south(), Blocks.OAK_FENCE);
        helper.setBlock(gate, Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FenceGateBlock.FACING, net.minecraft.core.Direction.EAST)
                .setValue(net.minecraft.world.level.block.FenceGateBlock.OPEN, true));
        ConcordVillager body = helper.spawn(ConcordRegistry.VILLAGER.get(), 4.5f, 0f, 10.5f);
        helper.succeedWhen(() -> {
            if (body.blockPosition().equals(helper.absolutePos(gate))) {
                var path = body.getNavigation().getPath();
                helper.fail("the villager is still standing in the gate: at " + body.position() + ", " + body.getPose() + ", facing " + body.getDirection()
                        + ", path " + (path == null ? "none" : path.getNextNodeIndex() + "/" + path.getNodeCount() + " to " + path.getTarget())
                        + ", time " + helper.getLevel().getDayTime() % 24000 + ", alive " + body.isAlive() + ", ticks " + body.tickCount);
            }
        });
    }

    /** A fenced yard with its gate standing open: a cow inside finds no way out through it (AnimalGateMixin), though the way is clear. */
    @GameTest(template = Yard.TEMPLATE, timeoutTicks = 100)
    public static void anAnimalPlansNoWalkThroughAnOpenFenceGate(GameTestHelper helper) {
        BlockPos gate = new BlockPos(4, 0, 10), outside = new BlockPos(2, 0, 10);
        for (int x = 4; x <= 8; x++) for (int z = 8; z <= 12; z++) {
            if (x == 4 || x == 8 || z == 8 || z == 12) helper.setBlock(new BlockPos(x, 0, z), Blocks.OAK_FENCE);
        }
        helper.setBlock(gate, Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FenceGateBlock.FACING, net.minecraft.core.Direction.EAST)
                .setValue(net.minecraft.world.level.block.FenceGateBlock.OPEN, true));
        var cow = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.COW, new BlockPos(6, 0, 10));
        ConcordVillager body = helper.spawn(ConcordRegistry.VILLAGER.get(), 6.5f, 0f, 11.5f);
        helper.runAfterDelay(20, () -> {
            Path out = cow.getNavigation().createPath(helper.absolutePos(outside), 0);
            if (out != null && out.canReach()) helper.fail("the cow found a way out through the open gate");
            Path theirs = body.getNavigation().createPath(helper.absolutePos(outside), 0);
            if (theirs == null || !theirs.canReach()) helper.fail("a villager beside it found no way out through the same gate");
            helper.succeed();
        });
    }

    /**
     * A fenced yard with a shut gate in it: a villager outside walks to a spot inside, opening the
     * gate on the way and shutting it behind them. Vanilla calls a shut gate a fence and its door
     * goal only knows doors, so no path went through one (found in play, at a pen).
     */
    @GameTest(template = Yard.TEMPLATE, timeoutTicks = 300)
    public static void aVillagerWalksThroughAFenceGateAndShutsIt(GameTestHelper helper) {
        BlockPos gate = new BlockPos(4, 0, 10), spot = new BlockPos(6, 0, 10);
        for (int x = 4; x <= 8; x++) for (int z = 8; z <= 12; z++) {
            if (x == 4 || x == 8 || z == 8 || z == 12) helper.setBlock(new BlockPos(x, 0, z), Blocks.OAK_FENCE);
        }
        helper.setBlock(gate, Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FenceGateBlock.FACING, net.minecraft.core.Direction.EAST));
        // A crowded yard, twelve cows on its nine blocks, free to wander and shoving each other: none gets through the gate while it's open.
        List<net.minecraft.world.entity.animal.Cow> cows = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) cows.add(helper.spawn(net.minecraft.world.entity.EntityType.COW, 5.5f + i % 3, 0f, 9.5f + i / 3 % 3));
        ConcordVillager body = helper.spawn(ConcordRegistry.VILLAGER.get(), 2.5f, 0f, 10.5f);
        Access.Destination to = new Access.Destination(helper.absolutePos(spot), List.of(helper.absolutePos(spot)), List.of(helper.absolutePos(spot)));
        helper.onEachTick(() -> {
            if (body.tickCount % 20 != 5 || !Access.canPlan(body) || body.blockPosition().equals(helper.absolutePos(spot))) return;
            Path p = Access.path(body, to);
            if (p != null) Access.go(body, p, 0.6);
        });
        helper.succeedWhen(() -> {
            if (!body.blockPosition().equals(helper.absolutePos(spot))) helper.fail("the villager is at " + body.position() + ", not inside the fence");
            if (helper.getBlockState(gate).getValue(net.minecraft.world.level.block.FenceGateBlock.OPEN)) helper.fail("the gate was left open");
            BlockPos corner = helper.absolutePos(new BlockPos(5, 0, 9));
            for (var cow : cows) {
                if (cow.getBlockX() < corner.getX() || cow.getBlockX() > corner.getX() + 2 || cow.getBlockZ() < corner.getZ() || cow.getBlockZ() > corner.getZ() + 2) {
                    helper.fail("a cow got out, to " + cow.position());
                }
            }
        });
    }
}
