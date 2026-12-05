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
            if (b.heatTaken() < 200) helper.fail("the fire gives it only " + b.heatTaken() + " W");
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
}
