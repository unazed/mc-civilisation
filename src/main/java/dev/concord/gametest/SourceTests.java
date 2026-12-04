package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.FeedBlockEntity;
import dev.concord.block.HeatSourceBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The creative test gear in the world: a liquid source and sink on a tank, a gas source up a flue,
 * the heat source's thermostat. Each is set as its screen would set it (the block entity's set).
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class SourceTests {
    private SourceTests() {
    }

    private static final BlockPos TANK = new BlockPos(1, 2, 3), PIPE = new BlockPos(2, 2, 3), FEED = new BlockPos(3, 2, 3);

    private static FeedBlockEntity feed(GameTestHelper helper, BlockPos at, Block block, boolean flow, double rate, double pascals, double celsius) {
        helper.setBlock(at, block);
        FeedBlockEntity f = helper.getBlockEntity(at);
        f.set(f.fluid(), flow, rate, pascals, celsius);
        return f;
    }

    /** An empty tank, a pipe, a liquid source giving 5 kg/s: about 5 kg a second goes in (counted from when it's flowing). */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aLiquidSourceFillsATankAtItsRate(GameTestHelper helper) {
        Build.tank(helper, TANK, 0);
        Build.pipe(helper, PIPE, Direction.WEST, Direction.EAST);
        feed(helper, FEED, ConcordRegistry.LIQUID_SOURCE.get(), true, 5, 0, 15);
        double[] at = new double[1];
        helper.runAfterDelay(100, () -> at[0] = Build.water(helper, TANK));
        helper.runAfterDelay(300, () -> {
            double[] now = dev.concord.liquid.Liquids.feedReading(helper.getLevel(), helper.absolutePos(FEED));
            if (now == null) helper.fail("the source isn't in a network");
            Build.between(helper, "the source's flow (kg/s)", now[0], 4.8, 5.2);
            Build.between(helper, "the tank's water over 10 s (kg)", Build.water(helper, TANK) - at[0], 45, 55);
            helper.succeed();
        });
    }

    /** A full tank, a pipe, a liquid sink taking 5 kg/s: about 5 kg a second goes out. */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aLiquidSinkDrainsATankAtItsRate(GameTestHelper helper) {
        Build.tank(helper, TANK, 1000);
        Build.pipe(helper, PIPE, Direction.WEST, Direction.EAST);
        feed(helper, FEED, ConcordRegistry.LIQUID_SINK.get(), true, 5, 0, 15);
        double[] at = new double[1];
        helper.runAfterDelay(100, () -> at[0] = Build.water(helper, TANK));
        helper.runAfterDelay(300, () -> {
            Build.between(helper, "the tank's water taken over 10 s (kg)", at[0] - Build.water(helper, TANK), 45, 55);
            helper.succeed();
        });
    }

    /** A gas source at 10 g/s under a 4 m chimney: it pushes its flow up and out. */
    @GameTest(template = Build.ROOM, timeoutTicks = 300)
    public static void aGasSourcePushesItsFlowUpAChimney(GameTestHelper helper) {
        BlockPos at = new BlockPos(3, 1, 3);
        feed(helper, at, ConcordRegistry.GAS_SOURCE.get(), true, 0.01, 0, 300);
        for (int i = 1; i <= 4; i++) Build.flue(helper, at.above(i), Direction.DOWN, Direction.UP);
        helper.runAfterDelay(200, () -> {
            double[] now = dev.concord.heat.Flues.feedReading(helper.getLevel(), helper.absolutePos(at));
            if (now == null) helper.fail("the gas source isn't in a flue network");
            Build.between(helper, "the gas source's flow (kg/s)", now[0], 0.0095, 0.0105);
            helper.succeed();
        });
    }

    /** The heat source as a thermostat at 200 °C: it gets there and holds it. */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aHeatSourceHoldsItsThermostat(GameTestHelper helper) {
        BlockPos at = new BlockPos(3, 1, 3);
        helper.setBlock(at, ConcordRegistry.HEAT_SOURCE.get());
        HeatSourceBlockEntity h = helper.getBlockEntity(at);
        h.set(true, 0, 200);
        helper.runAfterDelay(300, () -> {
            Build.between(helper, "the heat source (°C)", h.temperature() - 273.15, 195, 205);
            Build.between(helper, "what it gives to hold it (W)", h.giving(), 1000, 20_000);
            helper.succeed();
        });
    }
}
