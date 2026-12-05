package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.power.Power;
import dev.concord.power.PulleyBlock;
import dev.concord.power.Ropes;
import dev.concord.power.TestBenchBlockEntity;
import dev.concord.power.TestEngineBlock;
import dev.concord.power.TestLoadBlock;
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

    private static void load(GameTestHelper helper, double friction) {
        if (helper.getBlockEntity(LOAD) instanceof TestBenchBlockEntity be) be.set(friction, 0, false);
        Power.changed(helper.getLevel(), helper.absolutePos(LOAD));
    }

    private static double speed(GameTestHelper helper, BlockPos at) {
        var n = Power.networkAt(helper.getLevel(), helper.absolutePos(at));
        return n == null ? 0 : n.speed(helper.absolutePos(at).asLong());
    }
}
