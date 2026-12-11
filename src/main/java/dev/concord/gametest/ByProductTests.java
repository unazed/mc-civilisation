package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.BeehiveDoorBlock;
import dev.concord.block.BeehiveOvenBlockEntity;
import dev.concord.block.CoalBedBlock;
import dev.concord.block.HeatingWallBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.settlement.Beehives;
import dev.concord.sim.Coking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A by-product coke oven in the world, the whole loop: the beehive test's chamber with an offtake in
 * its roof and a heating wall in its west wall (its own flue up the outside), its offtake piped to a
 * condenser shell (water box fed cold water from above, a hotwell under it and a tar tap under that),
 * a gas outlet against the shell piped round to the heating wall. Its walls hot, its door shut,
 * lit: its raw gas goes to the condenser, tar and liquor fall out, and the clean gas burns in the
 * heating wall. Logs what it measured ("by-product test ...").
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class ByProductTests {
    private ByProductTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    static final BlockPos TOP = new BlockPos(3, 4, 3), OFFTAKE = new BlockPos(3, 4, 2), HEATER = new BlockPos(1, 2, 2),
            SHELL = new BlockPos(3, 4, 0), TAP = SHELL.below(2), BOX = new BlockPos(4, 4, 0), OUTLET = new BlockPos(2, 4, 0);

    static void build(GameTestHelper helper) {
        for (int x = 1; x <= 5; x++) for (int y = 1; y <= 4; y++) for (int z = 1; z <= 5; z++) {
            boolean inside = x >= 2 && x <= 4 && z >= 2 && z <= 4 && y >= 2 && y <= 3;
            helper.setBlock(new BlockPos(x, y, z), !inside ? ConcordRegistry.FIREBRICKS.get().defaultBlockState()
                    : y == 2 ? ConcordRegistry.COAL_BED.get().defaultBlockState().setValue(CoalBedBlock.LAYERS, Coking.FULL) : Blocks.AIR.defaultBlockState());
        }
        helper.setBlock(new BlockPos(1, 3, 3), ConcordRegistry.BEEHIVE_DOOR.get().defaultBlockState().setValue(BeehiveDoorBlock.FACING, Direction.WEST));
        helper.setBlock(TOP, ConcordRegistry.BEEHIVE_OVEN.get().defaultBlockState());
        for (int i = 1; i <= 3; i++) Build.flue(helper, TOP.above(i), Direction.DOWN, Direction.UP);
        // The offtake, and its main over to the shell.
        helper.setBlock(OFFTAKE, ConcordRegistry.OFFTAKE.get().defaultBlockState());
        Build.pipe(helper, new BlockPos(3, 5, 2), Direction.DOWN, Direction.NORTH);
        Build.pipe(helper, new BlockPos(3, 5, 1), Direction.SOUTH, Direction.NORTH);
        Build.pipe(helper, new BlockPos(3, 5, 0), Direction.SOUTH, Direction.DOWN);
        // The condenser: one shell, its water box fed from above (not beside the hotwell: a creative source joins any feed against it), a hotwell and a tar tap under it.
        helper.setBlock(SHELL, ConcordRegistry.CONDENSER.get().defaultBlockState().setValue(dev.concord.steam.CondenserBlock.AXIS, Direction.Axis.X));
        helper.setBlock(BOX, ConcordRegistry.WATER_BOX.get().defaultBlockState().setValue(dev.concord.steam.WaterBoxBlock.AXIS, Direction.Axis.X)
                .setValue(dev.concord.steam.WaterBoxBlock.INLET, Direction.UP));
        BlockPos water = BOX.above();
        helper.setBlock(water, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity w = helper.getBlockEntity(water);
        w.set("water", 1.0, 100e3, 15);
        helper.setBlock(SHELL.below(), ConcordRegistry.HOTWELL.get().defaultBlockState());
        helper.setBlock(SHELL.below(2), ConcordRegistry.TAR_TAP.get().defaultBlockState());
        // The gas outlet, its gas round to the heating wall.
        helper.setBlock(OUTLET, ConcordRegistry.GAS_OUTLET.get().defaultBlockState().setValue(dev.concord.steam.GasOutletBlock.FACING, Direction.EAST));
        Build.pipe(helper, new BlockPos(2, 3, 0), Direction.UP, Direction.DOWN);
        Build.pipe(helper, new BlockPos(2, 2, 0), Direction.UP, Direction.WEST);
        Build.pipe(helper, new BlockPos(1, 2, 0), Direction.EAST, Direction.SOUTH);
        Build.pipe(helper, new BlockPos(1, 2, 1), Direction.NORTH, Direction.SOUTH);
        // The heating wall, its flue up the outside.
        helper.setBlock(HEATER, ConcordRegistry.HEATING_WALL.get().defaultBlockState());
        Build.flue(helper, new BlockPos(0, 2, 2), Direction.EAST, Direction.UP);
        for (int y = 3; y <= 7; y++) Build.flue(helper, new BlockPos(0, y, 2), Direction.DOWN, Direction.UP);
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * 10)
    public static void aSealedOvensGasIsCleanedAndBurntInItsHeatingWall(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos top = helper.absolutePos(TOP);
        ConcordData data = ConcordData.get(level.getServer());
        double[] given = {0}; // the most its heating wall gave the oven's walls (W)
        double[] seen = new double[5]; // most raw gas out (kg/s), tar and liquor held (kg), clean gas out (kg/s), most burnt (kg/s)
        helper.runAfterDelay(60, () -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            k.warm(Coking.IGNITES + 300);
            Beehives.forget(level, top);
            String why = Beehives.light(level, data, top);
            if (why != null) helper.fail("it wouldn't light: " + why);
        });
        helper.succeedWhen(() -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            HeatingWallBlockEntity h = helper.getBlockEntity(HEATER);
            var u = dev.concord.steam.Condensers.at(level, helper.absolutePos(SHELL));
            if (!k.sealed()) helper.fail("not sealed: " + k.offtakes() + " offtakes, " + k.heaters() + " heating walls");
            seen[0] = Math.max(seen[0], k.offtaken());
            if (u != null) {
                seen[1] = Math.max(seen[1], u.state.tar);
                seen[2] = Math.max(seen[2], u.state.water);
                seen[3] = Math.max(seen[3], u.gasOut);
            }
            seen[4] = Math.max(seen[4], h.burnt());
            given[0] = Math.max(given[0], h.giving());
            if (seen[0] < 1e-3 || seen[1] < 0.2 || seen[2] < 0.5 || seen[3] < 1e-3 || seen[4] < 1e-3) {
                helper.fail(String.format("not yet: raw %.1f g/s, tar %.2f kg, liquor %.2f kg, clean %.1f g/s, burnt %.1f g/s, cooling water %.2f kg/s",
                        seen[0] * 1000, seen[1], seen[2], seen[3] * 1000, seen[4] * 1000, u == null ? 0 : u.water));
            }
            LOG.info("by-product test: raw gas {} g/s, tar {} kg, liquor {} kg, clean gas {} g/s at {} °C, heating wall burnt {} g/s, inside {} °C",
                    Math.round(seen[0] * 1000), String.format("%.1f", seen[1]), String.format("%.1f", seen[2]), Math.round(seen[3] * 1000),
                    Math.round(u.state.gasKelvin - 273.15), Math.round(seen[4] * 1000), Math.round(k.temperature() - 273.15));
            // What the heating wall burns heats the oven: it knows whose wall it's in. (Until 2026-12-11 none
            // ever looked, a check that overflowed: every wall burnt its gas and gave its oven nothing.)
            Build.between(helper, "its heating wall gives the oven (kW)", given[0] / 1000, 20, 400);
            // The clean gas comes out cold: the shell's tubes took its heat.
            Build.between(helper, "clean gas (°C)", u.state.gasKelvin - 273.15, 10, 120);
        });
    }

    /**
     * Ten minutes of a sealed charge: all it gave off (its volatiles and water gone) is in an account,
     * piped off or bled at its offtake, once; and its front goes at the pace the pure rules give. (The
     * heat step once asked each body's heat twice a second: the burn went twice as fast, and half of
     * what it gave off was neither piped nor bled.)
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 700)
    public static void allASealedChargeGivesOffIsPipedOrBled(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos top = helper.absolutePos(TOP);
        ConcordData data = ConcordData.get(level.getServer());
        int[] second = {0};
        double[] bled = {0};
        helper.runAfterDelay(60, () -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            k.warm(Coking.IGNITES + 300);
            Beehives.forget(level, top);
            String why = Beehives.light(level, data, top);
            if (why != null) helper.fail("it wouldn't light: " + why);
        });
        Build.eachTick(helper, () -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            if (level.getGameTime() % 20 != 0 || k.burn().phase != Coking.Phase.BURNING) return;
            second[0]++;
            double[] raw = k.raw();
            if (raw != null) bled[0] += Math.max(0, raw[0] - k.offtaken());
        });
        helper.runAfterDelay(20 * 600, () -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            Coking.Burn b = k.burn();
            double[] p = k.piped();
            double gone = b.coal0 * Coking.VOLATILES - b.volatiles + b.water0 - b.water, piped = p[0] + p[1] + p[2];
            LOG.info("sealed charge test: after {} s {}% coked, {} kg given off: {} piped (tar {}), {} bled",
                    second[0], Math.round(b.progress() * 100), String.format("%.1f", gone), String.format("%.1f", piped), String.format("%.1f", p[0]), String.format("%.1f", bled[0]));
            Build.between(helper, "piped and bled, of what it gave off", (piped + bled[0]) / gone, 0.93, 1.07);
            Build.between(helper, "coked after ten minutes (%)", b.progress() * 100, 90, 100);
            helper.succeed();
        });
    }
}
