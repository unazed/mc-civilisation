package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.steam.BoilerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Boilers in the world (steam): the shape found from the front, the feed valve in a water network,
 * and the drum as one heat body over its shell, which the pure tests under src/test can't reach.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class SteamTests {
    private SteamTests() {
    }

    /**
     * A hollow 3 × 3 × 3 boiler (1 m³ inside) on a firebox under its floor, its front, feed valve
     * and safety valve in its walls, a tank of 200 kg over the feed valve: the cold drum fills from it
     * by its own weight, and the fire warms the water through the floor plate it touches.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 2600)
    public static void aBoilerFillsFromATankAndItsFireWarmsIt(GameTestHelper helper) {
        BlockPos fire = new BlockPos(3, 1, 3), front = new BlockPos(2, 3, 3), feed = new BlockPos(4, 3, 3), valve = new BlockPos(3, 4, 3),
                tank = new BlockPos(5, 5, 3);
        for (int x = 2; x <= 4; x++) for (int y = 2; y <= 4; y++) for (int z = 2; z <= 4; z++) {
            if (x == 3 && y == 3 && z == 3) continue;
            helper.setBlock(new BlockPos(x, y, z), ConcordRegistry.BOILER_SHELL.get().defaultBlockState());
        }
        helper.setBlock(front, ConcordRegistry.BOILER.get().defaultBlockState());
        helper.setBlock(feed, ConcordRegistry.BOILER_FEED.get().defaultBlockState());
        helper.setBlock(valve, ConcordRegistry.SAFETY_VALVE.get().defaultBlockState());
        Build.firebox(helper, fire, Items.COAL, 16);
        Build.pipe(helper, new BlockPos(5, 3, 3), Direction.WEST, Direction.UP);
        Build.pipe(helper, new BlockPos(5, 4, 3), Direction.DOWN, Direction.UP);
        Build.tank(helper, tank, 200);
        BoilerBlockEntity b = helper.getBlockEntity(front);
        helper.runAfterDelay(2400, () -> {
            if (!b.formed()) helper.fail("not formed: " + (b.shape() == null ? "no shape" : b.shape().problems()));
            Build.between(helper, "plate", b.shape().shell().size(), 26, 26);
            Build.between(helper, "hollow (m³)", b.shape().inside().size(), 1, 1);
            // Fed by gravity while it's cold: the tank's water, less what the pipes hold.
            Build.between(helper, "water in the drum (kg)", b.drum().water(), 180, 201);
            Build.between(helper, "water left in the tank (kg)", Build.water(helper, tank), 0, 20);
            if (b.heatTaken() < 20_000) helper.fail("the fire gives it only " + b.heatTaken() + " W"); // a square metre of grate
            if (b.drum().kelvin() < 288.15 + 0.02) helper.fail("not warmed: " + (b.drum().kelvin() - 273.15) + " °C");
            helper.succeed();
        });
    }

    /**
     * Steam in pipes: a hollow boiler with 300 kg of water at 150 °C, a steam valve in its roof and a
     * pipe up from it open to the air. The drum blows steam out through it, and cools as it does.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aBoilerBlowsSteamThroughAnOpenPipe(GameTestHelper helper) {
        BlockPos front = new BlockPos(2, 3, 3), valve = new BlockPos(3, 4, 3), pipe = new BlockPos(3, 5, 3);
        for (int x = 2; x <= 4; x++) for (int y = 2; y <= 4; y++) for (int z = 2; z <= 4; z++) {
            if (x == 3 && y == 3 && z == 3) continue;
            helper.setBlock(new BlockPos(x, y, z), ConcordRegistry.BOILER_SHELL.get().defaultBlockState());
        }
        helper.setBlock(front, ConcordRegistry.BOILER.get().defaultBlockState());
        helper.setBlock(valve, ConcordRegistry.STEAM_VALVE.get().defaultBlockState());
        Build.pipe(helper, pipe, Direction.DOWN, Direction.UP);
        BoilerBlockEntity b = helper.getBlockEntity(front);
        double[] was = new double[2];
        helper.runAfterDelay(40, () -> {
            // Heated already (the fire's part is the test above): 300 kg brought to 150 °C.
            var d = b.drum();
            d.fill(300, 273.15 + 100);
            d.heat += (300 * dev.concord.sim.flows.Boiler.WATER_HEAT + d.metal) * 50;
            d.settle();
            was[0] = d.mass;
            was[1] = d.gauge();
        });
        helper.runAfterDelay(240, () -> {
            if (!b.formed()) helper.fail("not formed: " + (b.shape() == null ? "no shape" : b.shape().problems()));
            if (was[1] < 300e3) helper.fail("the drum wasn't under pressure: " + was[1] + " Pa");
            double gone = was[0] - b.drum().mass;
            Build.between(helper, "steam blown out in 10 s (kg; 14 on 2026-12-05)", gone, 5, 40);
            if (b.drum().gauge() >= was[1]) helper.fail("its pressure didn't fall as it blew: " + b.drum().gauge() + " Pa");
            helper.succeed();
        });
    }
    /**
     * A steam engine: two beds along x with a small cylinder standing on each, a governor at 120 rpm
     * on the first, a flywheel at the end and a shaft beyond it; steam at 600 kPa and 170 °C from a
     * creative source, straight into one cylinder and by a pipe into the other. It spins up toward its
     * governor's speed and no further, taking steam as it turns, and drives the shaft.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 500)
    public static void anEngineOnSteamSpinsUpToItsGovernor(GameTestHelper helper) {
        BlockPos bed = new BlockPos(2, 2, 3), source = new BlockPos(2, 3, 2), fly = new BlockPos(4, 2, 3), shaft = new BlockPos(5, 2, 3);
        for (int x = 2; x <= 3; x++) {
            helper.setBlock(new BlockPos(x, 2, 3), ConcordRegistry.ENGINE_BED.get().defaultBlockState()
                    .setValue(dev.concord.steam.EngineBedBlock.AXIS, Direction.Axis.X));
            helper.setBlock(new BlockPos(x, 3, 3), ConcordRegistry.SMALL_CYLINDER.get().defaultBlockState());
        }
        helper.setBlock(new BlockPos(2, 4, 3), ConcordRegistry.GOVERNOR.get().defaultBlockState());
        helper.setBlock(fly, ConcordRegistry.FLYWHEEL.get().defaultBlockState().setValue(dev.concord.power.FlywheelBlock.AXIS, Direction.Axis.X));
        helper.setBlock(shaft, ConcordRegistry.SHAFT.get().defaultBlockState().setValue(dev.concord.power.ShaftBlock.AXIS, Direction.Axis.X));
        helper.setBlock(source, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        Build.pipe(helper, new BlockPos(3, 3, 2), Direction.WEST, Direction.SOUTH);
        dev.concord.block.FeedBlockEntity f = helper.getBlockEntity(source);
        f.set("steam", 1, 600e3, 170);
        var level = helper.getLevel();
        BlockPos lead = helper.absolutePos(bed);
        double[] most = new double[1];
        Build.eachTick(helper, () -> {
            var n = dev.concord.power.Power.networkAt(level, lead);
            if (n != null) most[0] = Math.max(most[0], Math.abs(n.speed(lead.asLong())) * 60 / (2 * Math.PI));
        });
        helper.runAfterDelay(460, () -> {
            var e = dev.concord.steam.Engines.at(level, lead);
            if (e == null || !e.shape.formed()) helper.fail("not formed: " + (e == null ? "no engine" : e.shape.problems()));
            var n = dev.concord.power.Power.networkAt(level, lead);
            if (n == null) helper.fail("the beds are in no shaft network");
            double rpm = Math.abs(n.speed(lead.asLong())) * 60 / (2 * Math.PI);
            Build.between(helper, "engine speed after 23 s (rpm)", rpm, 60, 121);
            Build.between(helper, "fastest it went (rpm)", most[0], 60, 126);
            if (n != dev.concord.power.Power.networkAt(level, helper.absolutePos(shaft))) helper.fail("the shaft beyond the flywheel isn't driven");
            Build.between(helper, "steam it takes (kg/h)", e.steam * 3600, 20, 400);
            helper.succeed();
        });
    }
    /**
     * A condenser: one shell along x, a hotwell under it and a water box on its end, half a kilo a
     * second of water at 15 °C through the box from a creative source, pouring out of the box's outlet; 50 kg/h of steam
     * piped into the shell from above. It pulls a vacuum, condenses what comes in, and warms the water.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aCondenserPullsAVacuumAndCondensesTheSteam(GameTestHelper helper) {
        BlockPos shell = new BlockPos(3, 3, 3), box = new BlockPos(4, 3, 3), steam = new BlockPos(3, 5, 3);
        BlockPos water = new BlockPos(4, 3, 2);
        helper.setBlock(shell, ConcordRegistry.CONDENSER.get().defaultBlockState().setValue(dev.concord.steam.CondenserBlock.AXIS, Direction.Axis.X));
        helper.setBlock(new BlockPos(3, 2, 3), ConcordRegistry.HOTWELL.get().defaultBlockState());
        helper.setBlock(box, ConcordRegistry.WATER_BOX.get().defaultBlockState().setValue(dev.concord.steam.WaterBoxBlock.AXIS, Direction.Axis.X)
                .setValue(dev.concord.steam.WaterBoxBlock.INLET, Direction.NORTH));
        helper.setBlock(water, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        helper.setBlock(steam, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        Build.pipe(helper, new BlockPos(3, 4, 3), Direction.DOWN, Direction.UP);
        dev.concord.block.FeedBlockEntity w = helper.getBlockEntity(water);
        w.set("water", 0.5, 100e3, 15);
        dev.concord.block.FeedBlockEntity s = helper.getBlockEntity(steam);
        s.set("steam", 50 / 3600.0, 600e3, 170);
        var level = helper.getLevel();
        helper.runAfterDelay(360, () -> {
            var u = dev.concord.steam.Condensers.at(level, helper.absolutePos(shell));
            if (u == null || !u.shape.formed()) helper.fail("not formed: " + (u == null ? "no condenser" : u.shape.problems()));
            Build.between(helper, "vacuum (kPa)", (dev.concord.sim.flows.Fluid.ATMOSPHERE - u.state.pascals) / 1000, 60, 97);
            Build.between(helper, "steam in (kg/h)", u.steam * 3600, 45, 55);
            Build.between(helper, "steam condensed (kg/h)", u.condensed * 3600, 45, 55);
            Build.between(helper, "cooling water through (kg/s)", u.water, 0.3, 0.6);
            Build.between(helper, "cooling water warmed (K)", u.waterOut - u.waterIn, 5, 40);
            helper.succeed();
        });
    }
}
