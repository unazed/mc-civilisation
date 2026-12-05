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
     * A front and three blocks of shell (plate over a firebox, a safety valve on top, a feed valve),
     * a tank of 200 kg a block over the feed valve: the cold drum fills from it by its own weight, and
     * the firebox under the plate warms the water through the shell block it touches, not the front.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 2600)
    public static void aBoilerFillsFromATankAndItsFireWarmsIt(GameTestHelper helper) {
        BlockPos fire = new BlockPos(3, 1, 3), front = new BlockPos(2, 2, 3), plate = new BlockPos(3, 2, 3),
                valve = new BlockPos(3, 3, 3), feed = new BlockPos(4, 2, 3), pipe = new BlockPos(4, 3, 3), tank = new BlockPos(4, 4, 3);
        Build.firebox(helper, fire, Items.COAL, 16);
        helper.setBlock(front, ConcordRegistry.BOILER.get().defaultBlockState());
        helper.setBlock(plate, ConcordRegistry.BOILER_SHELL.get().defaultBlockState());
        helper.setBlock(valve, ConcordRegistry.SAFETY_VALVE.get().defaultBlockState());
        helper.setBlock(feed, ConcordRegistry.BOILER_FEED.get().defaultBlockState());
        Build.pipe(helper, pipe, Direction.UP, Direction.DOWN);
        Build.tank(helper, tank, 200);
        BoilerBlockEntity b = helper.getBlockEntity(front);
        helper.runAfterDelay(2400, () -> {
            if (!b.formed()) helper.fail("not formed: " + (b.shape() == null ? "no shape" : b.shape().problems()));
            Build.between(helper, "shell blocks", b.shape().shell().size(), 4, 4);
            // Fed by gravity while it's cold: the tank's water, less what the pipe holds.
            Build.between(helper, "water in the drum (kg)", b.drum().water(), 180, 201);
            Build.between(helper, "water left in the tank (kg)", Build.water(helper, tank), 0, 20);
            if (b.heatTaken() < 200) helper.fail("the fire gives it only " + b.heatTaken() + " W");
            if (b.drum().kelvin() < 288.15 + 0.02) helper.fail("not warmed: " + (b.drum().kelvin() - 273.15) + " °C");
            helper.succeed();
        });
    }
}
