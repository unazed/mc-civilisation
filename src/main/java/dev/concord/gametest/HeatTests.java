package dev.concord.gametest;

import dev.concord.Concord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Fireboxes and flues in the world, measured against where heat.md says the numbers sit: a fire is
 * lit on planks and watched for 45 minutes (a firebox is slow: at 8 minutes it's at 300 °C of its
 * 440), and its hottest is held to a band. Each test logs
 * what it measured ("heat test ..."), so a retune can be read off a run.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class HeatTests {
    private HeatTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final BlockPos FIRE = new BlockPos(3, 1, 3);
    private static final int MINUTES = 45;

    /** A chimney of so many flues over the fire, the top one open above or capped. */
    private static void chimney(GameTestHelper helper, int height, boolean open) {
        for (int i = 1; i <= height; i++) {
            if (i < height || open) Build.flue(helper, FIRE.above(i), Direction.DOWN, Direction.UP);
            else Build.flue(helper, FIRE.above(i), Direction.DOWN);
        }
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES + 100)
    public static void aBareFireboxBurnsPlanks(GameTestHelper helper) {
        var box = Build.firebox(helper, FIRE, Items.OAK_PLANKS, 64);
        Build.watch(helper, box, 60 * MINUTES, fire -> {
            LOG.info("heat test bare: {}", fire);
            if (!fire.lit) helper.fail("it never lit");
            Build.between(helper, "a bare firebox's hottest (°C)", fire.peak, LOW_BARE, HIGH_BARE);
            helper.succeed();
        });
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES + 100)
    public static void aChimneyDrawsAndBurnsHotter(GameTestHelper helper) {
        var box = Build.firebox(helper, FIRE, Items.OAK_PLANKS, 64);
        chimney(helper, 5, true);
        Build.watch(helper, box, 60 * MINUTES, fire -> {
            LOG.info("heat test 5 m chimney: {}", fire);
            if (!fire.lit) helper.fail("it never lit");
            Build.between(helper, "its draught at its hottest (Pa)", fire.draught, 20, 80);
            Build.between(helper, "its hottest under 5 m of chimney (°C)", fire.peak, LOW_CHIMNEY, HIGH_CHIMNEY);
            helper.succeed();
        });
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES + 100)
    public static void aCappedChimneyChokesTheFire(GameTestHelper helper) {
        var box = Build.firebox(helper, FIRE, Items.OAK_PLANKS, 64);
        chimney(helper, 5, false);
        Build.watch(helper, box, 60 * MINUTES, fire -> {
            LOG.info("heat test capped chimney: {}", fire);
            Build.between(helper, "its hottest with its chimney capped (°C)", fire.peak, LOW_CAPPED, HIGH_CAPPED);
            helper.succeed();
        });
    }

    // Bands round heat.md's "where the numbers sit" (450 °C bare, 500 under 5 m). Measured 2026-12-04, after
    // 45 minutes and still creeping up: 437 bare, 493 under 5 m at 38 Pa, 172 capped. A retune moves these.
    private static final double LOW_BARE = 380, HIGH_BARE = 520, LOW_CHIMNEY = 440, HIGH_CHIMNEY = 580, LOW_CAPPED = 50, HIGH_CAPPED = 300;
}
