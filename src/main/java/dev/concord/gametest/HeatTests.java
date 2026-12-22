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
 * lit on planks and watched for 45 minutes (it's at its hottest after about a quarter of an hour),
 * and its hottest is held to a band. Each test logs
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
            Build.between(helper, "its draught at its hottest (Pa)", fire.draught, 5, 30);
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

    // Bands round heat.md's "where the numbers sit". Measured 2026-12-06 with a square metre of grate, at
    // their hottest after about 20 minutes: 999 bare, 1060 under 5 m at 10 Pa, 622 capped. A
    // retune moves these.
    private static final double LOW_BARE = 850, HIGH_BARE = 1100, LOW_CHIMNEY = 1000, HIGH_CHIMNEY = 1250, LOW_CAPPED = 450, HIGH_CAPPED = 750;

    /** Four fireboxes side by side are one grate: fuel put in one burns across all four, on one store. */
    @GameTest(template = Build.ROOM, timeoutTicks = 1400)
    public static void fireboxesSideBySideAreOneGrate(GameTestHelper helper) {
        BlockPos[] at = {new BlockPos(2, 1, 2), new BlockPos(3, 1, 2), new BlockPos(2, 1, 3), new BlockPos(3, 1, 3)};
        // A settlement an earlier test left over part of the room would split the grate where its claim ends (Grates).
        var data = dev.concord.data.ConcordData.get(helper.getLevel().getServer());
        String dim = dev.concord.settlement.SettlementService.dimensionId(helper.getLevel());
        for (BlockPos p : at) data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(helper.absolutePos(p)))
                .ifPresent(s -> dev.concord.settlement.SettlementService.disband(helper.getLevel().getServer(), s, java.util.List.of()));
        var first = Build.firebox(helper, at[0], Items.OAK_PLANKS, 16);
        for (int i = 1; i < at.length; i++) Build.firebox(helper, at[i], Items.OAK_PLANKS, 0);
        helper.runAfterDelay(1200, () -> {
            if (first.blocks() != 4) helper.fail("a grate of " + first.blocks());
            int stocked = 0;
            for (BlockPos p : at) {
                dev.concord.block.FireboxBlockEntity b = helper.getBlockEntity(p);
                if (b.lead() != first.lead()) helper.fail("two grates");
                if (!b.lit() || b.burning() <= 0) helper.fail("not burning at " + p);
                if (!b.stack(dev.concord.block.FireboxBlockEntity.FUEL).isEmpty()) stocked++;
            }
            if (stocked != 1) helper.fail("fuel kept in " + stocked + " places");
            helper.succeed();
        });
    }
}
