package dev.concord.gametest;

import dev.concord.Concord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Liquids in the world: the blocks, Liquids' networks and the tick, which the pure tests under
 * src/test can't reach. Run with {@code gradlew runGameTestServer} (it starts a server, runs every
 * test and stops; exit 0 is clean), or in the game with {@code /test runall}.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class LiquidTests {
    private LiquidTests() {
    }

    private static final BlockPos TANK = new BlockPos(1, 2, 3);

    /** A full tank with a pipe on it that's open only toward the tank: nothing leaves. */
    @GameTest(template = Build.ROOM, timeoutTicks = 200)
    public static void aCappedPipeHoldsItsWater(GameTestHelper helper) {
        Build.tank(helper, TANK, 1000);
        Build.pipe(helper, TANK.east(), Direction.WEST);
        helper.runAfterDelay(100, () -> {
            Build.between(helper, "the tank's water", Build.water(helper, TANK), 995, 1000);
            helper.succeed();
        });
    }

    /** The same pipe with its far side opened: an open end, and the tank runs out through it. */
    @GameTest(template = Build.ROOM, timeoutTicks = 300)
    public static void anOpenEndSpills(GameTestHelper helper) {
        Build.tank(helper, TANK, 1000);
        Build.pipe(helper, TANK.east(), Direction.WEST, Direction.EAST);
        helper.runAfterDelay(200, () -> {
            Build.between(helper, "the tank's water", Build.water(helper, TANK), 400, 990);
            helper.succeed();
        });
    }

    /** A full tank up high piped down to an empty one: the water goes down, and all of it is still there. */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aHighTankFillsALowOne(GameTestHelper helper) {
        BlockPos high = new BlockPos(1, 6, 3), low = new BlockPos(1, 2, 3);
        Build.tank(helper, high, 1000);
        Build.tank(helper, low, 0);
        Build.pipe(helper, high.east(), Direction.WEST, Direction.DOWN);
        for (int y = 5; y >= 3; y--) Build.pipe(helper, new BlockPos(2, y, 3), Direction.UP, Direction.DOWN);
        Build.pipe(helper, low.east(), Direction.UP, Direction.WEST);
        helper.runAfterDelay(300, () -> {
            double up = Build.water(helper, high), down = Build.water(helper, low);
            Build.between(helper, "the low tank's water", down, 50, 1000);
            // What's in the pipes isn't in either tank: a few kilograms.
            Build.between(helper, "the water in both tanks", up + down, 985, 1001);
            helper.succeed();
        });
    }
}
