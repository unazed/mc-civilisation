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
     * Its water has 3 kg of ammonia in it (1%): the steam leaving is far stronger in it, so it goes
     * out of the drum faster than the water does.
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
            d.absorb(new double[]{0, 3, 0});
            was[0] = d.mass;
            was[1] = d.gauge();
        });
        double[] strongest = new double[1];
        Build.eachTick(helper, () -> {
            var in = dev.concord.liquid.LiquidStores.at(helper.getLevel(), helper.absolutePos(pipe));
            if (in != null) strongest[0] = Math.max(strongest[0], in.share(0));
        });
        helper.runAfterDelay(240, () -> {
            if (!b.formed()) helper.fail("not formed: " + (b.shape() == null ? "no shape" : b.shape().problems()));
            if (was[1] < 300e3) helper.fail("the drum wasn't under pressure: " + was[1] + " Pa");
            double gone = was[0] - b.drum().mass;
            Build.between(helper, "steam blown out in 10 s (kg; 14 on 2026-12-05)", gone, 5, 40);
            if (b.drum().gauge() >= was[1]) helper.fail("its pressure didn't fall as it blew: " + b.drum().gauge() + " Pa");
            // 1% in the water: about a tenth of the steam at first, so a kilogram or two of the 3 has gone with 5 to 40 kg of steam.
            Build.between(helper, "the ammonia share of the steam in the pipe, at most", strongest[0], 0.04, 0.12);
            Build.between(helper, "ammonia left in the drum (kg)", b.drum().volatiles(), 0.3, 2.7);
            helper.succeed();
        });
    }

    /**
     * Blowdown: a hollow boiler with 300 kg of water at 150 °C, 30 kg of salt in it (what steam left
     * behind), an open blowdown valve in its wall under the water and a pipe from it up to a tank. Scaled,
     * less of a fire's heat crosses its plate; the valve lets its water out with the salt in it, no
     * hotter than the boil.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 500)
    public static void aBlowdownValveLetsABoilersSaltOut(GameTestHelper helper) {
        BlockPos front = new BlockPos(2, 3, 3), cock = new BlockPos(4, 3, 3), tank = new BlockPos(5, 5, 3);
        for (int x = 2; x <= 4; x++) for (int y = 2; y <= 4; y++) for (int z = 2; z <= 4; z++) {
            if (x == 3 && y == 3 && z == 3) continue;
            helper.setBlock(new BlockPos(x, y, z), ConcordRegistry.BOILER_SHELL.get().defaultBlockState());
        }
        helper.setBlock(front, ConcordRegistry.BOILER.get().defaultBlockState());
        helper.setBlock(cock, ConcordRegistry.BLOWDOWN_VALVE.get().defaultBlockState().setValue(dev.concord.steam.BlowdownValveBlock.OPEN, true));
        Build.pipe(helper, new BlockPos(5, 3, 3), Direction.WEST, Direction.UP);
        Build.pipe(helper, new BlockPos(5, 4, 3), Direction.DOWN, Direction.UP);
        Build.tank(helper, tank, 0);
        BoilerBlockEntity b = helper.getBlockEntity(front);
        helper.runAfterDelay(40, () -> {
            var d = b.drum();
            d.fill(300, 273.15 + 100);
            d.heat += (300 * dev.concord.sim.flows.Boiler.WATER_HEAT + d.metal) * 50;
            d.settle();
            d.dissolve(new double[]{30});
            Build.between(helper, "its plate's contact, scaled (of clean)", b.contact() / dev.concord.heat.Heat.CONTACT, 0.8, 0.95);
        });
        helper.runAfterDelay(440, () -> {
            if (!b.formed()) helper.fail("not formed: " + (b.shape() == null ? "no shape" : b.shape().problems()));
            var pipe = dev.concord.liquid.LiquidStores.at(helper.getLevel(), helper.absolutePos(new BlockPos(5, 4, 3)));
            double out = Build.water(helper, tank);
            org.slf4j.LoggerFactory.getLogger("concord.gametest").info("blowdown test: {} kg in the tank, {} kg of salt left in the drum, the pipe {} °C with {}% salt",
                    String.format("%.1f", out), String.format("%.2f", b.drum().solids()), pipe == null ? "?" : String.format("%.0f", pipe.kelvin() - 273.15),
                    pipe == null ? "?" : String.format("%.1f", pipe.share(0) * 100));
            // Half a kilogram a second at most, 20 s: its water, a tenth salt (9% in the drum, stronger for what flashed off).
            Build.between(helper, "water blown into the tank (kg)", out, 3, 11);
            Build.between(helper, "salt left in the drum (kg)", b.drum().solids(), 28.5, 29.8);
            if (pipe == null) helper.fail("the pipe's in no network");
            Build.between(helper, "the salt share of what left", pipe.share(0), 0.09, 0.12);
            Build.between(helper, "how warm it left (°C)", pipe.kelvin() - 273.15, 40, 100);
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
        double[] most = new double[1], coldest = {1e9}, wettest = new double[1];
        Build.eachTick(helper, () -> {
            // Spinning its flywheel up it does work, and its steam leaves colder by it.
            dev.concord.steam.CylinderBlockEntity cy = helper.getBlockEntity(new BlockPos(2, 3, 3));
            if (cy.work() > 0) {
                coldest[0] = Math.min(coldest[0], cy.exhaustKelvin());
                wettest[0] = Math.max(wettest[0], cy.wet());
            }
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
            org.slf4j.LoggerFactory.getLogger("concord.gametest").info("engine test: its exhaust as cold as {} °C (in at 170), at most {}% of it water",
                    String.format("%.0f", coldest[0] - 273.15), String.format("%.1f", wettest[0] * 100));
            Build.between(helper, "its coldest exhaust (°C; in at 170)", coldest[0] - 273.15, 95, 165);
            Build.between(helper, "the most of its exhaust that was water", wettest[0], 0, 0.15);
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
        s.carry("ammonia", 0.02); // what it carries comes down into the hotwell with it
        var level = helper.getLevel();
        helper.runAfterDelay(360, () -> {
            var u = dev.concord.steam.Condensers.at(level, helper.absolutePos(shell));
            if (u == null || !u.shape.formed()) helper.fail("not formed: " + (u == null ? "no condenser" : u.shape.problems()));
            Build.between(helper, "vacuum (kPa)", (dev.concord.sim.flows.Fluid.ATMOSPHERE - u.state.pascals) / 1000, 60, 97);
            Build.between(helper, "steam in (kg/h)", u.steam * 3600, 45, 55);
            Build.between(helper, "steam condensed (kg/h)", u.condensed * 3600, 45, 55);
            Build.between(helper, "cooling water through (kg/s)", u.water, 0.3, 0.6);
            Build.between(helper, "cooling water warmed (K)", u.waterOut - u.waterIn, 5, 40);
            // 2% of the steam is ammonia: 18 s at 50 kg/h is a quarter of a kilogram of steam, 5 g of ammonia.
            Build.between(helper, "ammonia come down into its hotwell (g)", u.state.ammonia * 1000, 4, 6);
            helper.succeed();
        });
    }
}
