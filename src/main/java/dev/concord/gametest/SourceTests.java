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

    private static FeedBlockEntity feed(GameTestHelper helper, BlockPos at, Block block, double rate, double pascals, double celsius) {
        helper.setBlock(at, block);
        FeedBlockEntity f = helper.getBlockEntity(at);
        f.set(f.fluid(), rate, pascals, celsius);
        return f;
    }

    /** An empty tank, a pipe, a liquid source giving 5 kg/s: about 5 kg a second goes in (counted from when it's flowing). */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aLiquidSourceFillsATankAtItsRate(GameTestHelper helper) {
        Build.tank(helper, TANK, 0);
        Build.pipe(helper, PIPE, Direction.WEST, Direction.EAST);
        feed(helper, FEED, ConcordRegistry.LIQUID_SOURCE.get(), 5, 1_000_000, 15);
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
        feed(helper, FEED, ConcordRegistry.LIQUID_SINK.get(), 5, 1_000_000, 15);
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
        feed(helper, at, ConcordRegistry.GAS_SOURCE.get(), 0.01, 5000, 300);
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

    /** A 5 × 5 × 3 room of planks with a heat source in it; a place in its air. */
    private static BlockPos heated(GameTestHelper helper, boolean thermostat, double watts, double celsius) {
        for (BlockPos p : BlockPos.betweenClosed(0, 0, 0, 6, 4, 6)) {
            boolean edge = p.getX() % 6 == 0 || p.getY() % 4 == 0 || p.getZ() % 6 == 0;
            helper.setBlock(p.immutable(), edge ? net.minecraft.world.level.block.Blocks.OAK_PLANKS : net.minecraft.world.level.block.Blocks.AIR);
        }
        BlockPos at = new BlockPos(3, 1, 3);
        helper.setBlock(at, ConcordRegistry.HEAT_SOURCE.get());
        helper.<HeatSourceBlockEntity>getBlockEntity(at).set(thermostat, watts, celsius);
        return helper.absolutePos(new BlockPos(1, 2, 1));
    }

    private static double air(GameTestHelper helper, BlockPos at) {
        return dev.concord.heat.Heat.roomTemperature(helper.getLevel(), at) - 273.15;
    }

    /** 10 kW warms a room's air within a minute or two, and it cools again once that's gone: the walls have hardly warmed. */
    @GameTest(template = Build.ROOM, timeoutTicks = 4200)
    public static void aHeatedRoomIsFeltSoon(GameTestHelper helper) {
        BlockPos at = heated(helper, false, 10_000, 0);
        double before = air(helper, at);
        helper.runAfterDelay(2000, () -> {
            double warm = air(helper, at);
            Yard.LOG.info("room test: {} C, {} C after 100 s of 10 kW", before, warm);
            Build.between(helper, "warmed by (K)", warm - before, 4, 12);
            helper.setBlock(new BlockPos(3, 1, 3), net.minecraft.world.level.block.Blocks.AIR);
            helper.runAfterDelay(2000, () -> {
                double after = air(helper, at);
                Yard.LOG.info("room test: {} C 100 s after", after);
                Build.between(helper, "still warmer by (K)", after - before, 0.05, (warm - before) * 0.6);
                helper.succeed();
            });
        });
    }

    /** Indoors the thermostat's the room's. */
    @GameTest(template = Build.ROOM, timeoutTicks = 1300)
    public static void aThermostatHoldsItsRoom(GameTestHelper helper) {
        BlockPos at = heated(helper, true, 0, 25);
        helper.runAfterDelay(400, () -> {
            Build.between(helper, "the room (°C) after 20 s", air(helper, at), 24.5, 25.5);
            helper.runAfterDelay(800, () -> {
                Yard.LOG.info("room test: held at {} C with {} W", air(helper, at), helper.<HeatSourceBlockEntity>getBlockEntity(new BlockPos(3, 1, 3)).giving());
                Build.between(helper, "the room (°C) after a minute", air(helper, at), 24.8, 25.2);
                helper.succeed();
            });
        });
    }
}
