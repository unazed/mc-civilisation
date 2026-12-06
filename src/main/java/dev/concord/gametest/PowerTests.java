package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.power.Power;
import dev.concord.power.PulleyBlock;
import dev.concord.power.Ropes;
import dev.concord.power.TestBenchBlockEntity;
import dev.concord.power.TestEngineBlock;
import dev.concord.power.TestLoadBlock;
import dev.concord.sim.kinetics.Rope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Rotational power in the world: blocks, Power's networks and the tick. Run with
 * {@code gradlew runGameTestServer}, or in the game with {@code /test runall}.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class PowerTests {
    private PowerTests() {
    }

    private static final BlockPos ENGINE = new BlockPos(1, 3, 1), DRIVER = new BlockPos(2, 3, 1), DRIVEN = new BlockPos(2, 3, 5),
            LOAD = new BlockPos(3, 3, 5);

    /**
     * An engine turns a pulley, a rope runs 4 m to another, and that one turns a load: a light load
     * goes round with the engine's pulley; made heavier than the rope can grip, the rope slips and
     * the load stands still while the engine's side runs on.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aRopeCarriesALightLoadAndSlipsUnderAHeavyOne(GameTestHelper helper) {
        helper.setBlock(ENGINE, ConcordRegistry.TEST_ENGINE.get().defaultBlockState().setValue(TestEngineBlock.FACING, Direction.EAST));
        helper.setBlock(DRIVER, ConcordRegistry.ROPE_PULLEY.get().defaultBlockState().setValue(PulleyBlock.AXIS, Direction.Axis.X));
        helper.setBlock(DRIVEN, ConcordRegistry.ROPE_PULLEY.get().defaultBlockState().setValue(PulleyBlock.AXIS, Direction.Axis.X));
        helper.setBlock(LOAD, ConcordRegistry.TEST_LOAD.get().defaultBlockState().setValue(TestLoadBlock.FACING, Direction.WEST));
        load(helper, 100);
        String why = Ropes.tie(helper.getLevel(), helper.absolutePos(DRIVER), helper.absolutePos(DRIVEN));
        if (why != null) helper.fail("the rope wouldn't string: " + why);
        helper.runAfterDelay(120, () -> {
            double a = speed(helper, DRIVER), b = speed(helper, DRIVEN);
            Build.between(helper, "the engine's pulley (rad/s)", a, 0.3, 2.1);
            Build.between(helper, "the loaded pulley against the engine's", b / a, 0.98, 1.02);
            load(helper, 1200);
            helper.runAfterDelay(120, () -> {
                double a2 = speed(helper, DRIVER), b2 = speed(helper, DRIVEN);
                if (helper.getBlockState(DRIVER).getValue(PulleyBlock.JOINED)) helper.fail("the rope still grips a load past what it can carry");
                Build.between(helper, "the engine's pulley (rad/s)", a2, 0.3, 2.1);
                Build.between(helper, "the heavy load's pulley (rad/s)", Math.abs(b2), 0, 0.05);
                helper.succeed();
            });
        });
    }

    /** An engine into a step-up gearbox: the shaft out of its fast end turns twice as fast, the same way. */
    @GameTest(template = Build.ROOM, timeoutTicks = 200)
    public static void aStepUpGearboxDoublesTheSpeed(GameTestHelper helper) {
        BlockPos out = new BlockPos(3, 3, 1);
        helper.setBlock(ENGINE, ConcordRegistry.TEST_ENGINE.get().defaultBlockState().setValue(TestEngineBlock.FACING, Direction.EAST));
        helper.setBlock(DRIVER, ConcordRegistry.STEP_UP_GEARBOX.get().defaultBlockState().setValue(dev.concord.power.StepUpGearboxBlock.FAST, Direction.EAST));
        helper.setBlock(out, ConcordRegistry.SHAFT.get().defaultBlockState().setValue(dev.concord.power.ShaftBlock.AXIS, Direction.Axis.X));
        helper.runAfterDelay(100, () -> {
            double slow = speed(helper, DRIVER), fast = speed(helper, out);
            if (Math.abs(slow) < 0.1) helper.fail("the gearbox isn't turning (" + slow + " rad/s)");
            Build.between(helper, "the fast end against the slow", fast / slow, 1.98, 2.02);
            helper.succeed();
        });
    }

    /** A rope from a large pulley to a small one turns the small one twice as fast. */
    @GameTest(template = Build.ROOM, timeoutTicks = 200)
    public static void aLargePulleyToASmallOneDoublesTheSpeed(GameTestHelper helper) {
        helper.setBlock(ENGINE, ConcordRegistry.TEST_ENGINE.get().defaultBlockState().setValue(TestEngineBlock.FACING, Direction.EAST));
        helper.setBlock(DRIVER, ConcordRegistry.LARGE_ROPE_PULLEY.get().defaultBlockState().setValue(PulleyBlock.AXIS, Direction.Axis.X));
        helper.setBlock(DRIVEN, ConcordRegistry.ROPE_PULLEY.get().defaultBlockState().setValue(PulleyBlock.AXIS, Direction.Axis.X));
        helper.setBlock(LOAD, ConcordRegistry.TEST_LOAD.get().defaultBlockState().setValue(TestLoadBlock.FACING, Direction.WEST));
        load(helper, 50);
        String why = Ropes.tie(helper.getLevel(), helper.absolutePos(DRIVER), helper.absolutePos(DRIVEN));
        if (why != null) helper.fail("the rope wouldn't string: " + why);
        helper.runAfterDelay(120, () -> {
            double a = speed(helper, DRIVER), b = speed(helper, DRIVEN);
            if (Math.abs(a) < 0.1) helper.fail("the large pulley isn't turning (" + a + " rad/s)");
            Build.between(helper, "the small pulley against the large", b / a, 1.98, 2.02);
            helper.succeed();
        });
    }

    /** Sneak-use with the wrench on a strung pulley, as a player does it, tightens its rope a step. */
    @GameTest(template = Build.ROOM, timeoutTicks = 100)
    public static void theWrenchTightensARopeFromEitherPulley(GameTestHelper helper) {
        helper.setBlock(DRIVER, ConcordRegistry.ROPE_PULLEY.get().defaultBlockState().setValue(PulleyBlock.AXIS, Direction.Axis.X));
        helper.setBlock(DRIVEN, ConcordRegistry.ROPE_PULLEY.get().defaultBlockState().setValue(PulleyBlock.AXIS, Direction.Axis.X));
        String why = Ropes.tie(helper.getLevel(), helper.absolutePos(DRIVER), helper.absolutePos(DRIVEN));
        if (why != null) helper.fail("the rope wouldn't string: " + why);
        net.minecraft.server.level.ServerPlayer player = helper.makeMockServerPlayerInLevel();
        net.minecraft.world.item.ItemStack wrench = new net.minecraft.world.item.ItemStack(ConcordRegistry.WRENCH.get());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, wrench);
        player.setShiftKeyDown(true);
        for (BlockPos at : new BlockPos[]{DRIVER, DRIVEN}) {
            BlockPos abs = helper.absolutePos(at);
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(abs).add(-0.2, 0, 0), Direction.WEST, abs, false);
            player.gameMode.useItemOn(player, helper.getLevel(), wrench, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        }
        double strung = Ropes.strung(helper.getLevel(), helper.absolutePos(DRIVER));
        if (Math.abs(strung - (Rope.STRUNG + 2 * Rope.TAKE_UP_STEP)) > 1) helper.fail("strung at " + strung + " N after two steps");
        helper.succeed();
    }

    private static void load(GameTestHelper helper, double friction) {
        if (helper.getBlockEntity(LOAD) instanceof TestBenchBlockEntity be) be.set(friction, 0, false);
        Power.changed(helper.getLevel(), helper.absolutePos(LOAD));
    }

    private static double speed(GameTestHelper helper, BlockPos at) {
        var n = Power.networkAt(helper.getLevel(), helper.absolutePos(at));
        return n == null ? 0 : n.speed(helper.absolutePos(at).asLong());
    }
}
