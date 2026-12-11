package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.KilnBlockEntity;
import dev.concord.block.KilnVentBlock;
import dev.concord.data.ConcordData;
import dev.concord.settlement.Kilns;
import dev.concord.settlement.SettlementService;
import dev.concord.sim.Kiln;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A charcoal kiln in the world, burnt through the heat model: a brick chamber 3 × 3 × 2 full of
 * logs, two vents, a crown with three flues over it, lit and tended (as its collier would) until
 * it's sealed, cooled and done. Logs what it measured ("kiln test ...").
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class KilnTests {
    private KilnTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final BlockPos CROWN = new BlockPos(3, 4, 3);
    private static final int BURN_AT = 550, MINUTES = 75;

    /** Walls of brick round x, z 1–5, y 1–4; the chamber inside full of oak logs; vents west and east at its floor; the crown and its flue. */
    private static void build(GameTestHelper helper) {
        for (int x = 1; x <= 5; x++) for (int y = 1; y <= 4; y++) for (int z = 1; z <= 5; z++) {
            boolean inside = x >= 2 && x <= 4 && z >= 2 && z <= 4 && y >= 2 && y <= 3;
            helper.setBlock(new BlockPos(x, y, z), inside ? Blocks.OAK_LOG.defaultBlockState() : Blocks.BRICKS.defaultBlockState());
        }
        helper.setBlock(new BlockPos(1, 2, 3), ConcordRegistry.KILN_VENT.get().defaultBlockState().setValue(KilnVentBlock.FACING, Direction.WEST));
        helper.setBlock(new BlockPos(5, 2, 3), ConcordRegistry.KILN_VENT.get().defaultBlockState().setValue(KilnVentBlock.FACING, Direction.EAST));
        helper.setBlock(CROWN, ConcordRegistry.KILN_CROWN.get().defaultBlockState());
        for (int i = 1; i <= 3; i++) Build.flue(helper, CROWN.above(i), Direction.DOWN, Direction.UP);
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES)
    public static void aKilnOfLogsBurnsThroughItsFlueToCharcoal(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos crown = helper.absolutePos(CROWN);
        ConcordData data = ConcordData.get(level.getServer());
        data.setKiln(SettlementService.dimensionId(level), crown, Kiln.Setting.NONE.at(BURN_AT));
        double[] seen = {-273, 0, 0}; // hottest while charring (°C), the second it was sealed, the most air (kg/s)
        int[] second = {0};
        helper.runAfterDelay(60, () -> {
            Kilns.forget(level, crown);
            String why = Kilns.light(level, data, crown);
            if (why != null) helper.fail("it wouldn't light: " + why);
        });
        helper.succeedWhen(() -> {
            KilnBlockEntity k = helper.getBlockEntity(CROWN);
            Kiln.Burn b = k.burn();
            k.tend(40);
            if (level.getGameTime() % 20 == 0) {
                second[0]++;
                if (b.phase == Kiln.Phase.BURNING && !b.drying()) seen[0] = Math.max(seen[0], k.temperature() - 273.15);
                if (b.phase == Kiln.Phase.SEALED && seen[1] == 0) seen[1] = second[0];
                seen[2] = Math.max(seen[2], k.air());
            }
            if (b.phase != Kiln.Phase.DONE) helper.fail("not done yet: " + b.phase + " at " + Math.round(k.temperature() - 273.15) + " °C");
            int items = b.items();
            Measured.record("kiln.burn.seconds", second[0]);
            LOG.info("kiln test: 18 logs at {} °C, hottest {} °C, sealed after {} s, done after {} s, most air {} g/s, {} charcoal",
                    BURN_AT, Math.round(seen[0]), (int) seen[1], second[0], Math.round(seen[2] * 1000), items);
            // A kiln this small is carbonised before it climbs all the way: it chars hot, and never overshoots.
            Build.between(helper, "its hottest charring (°C)", seen[0], 400, BURN_AT + 80);
            // 18 logs, 63 kg dry: charred near 470 °C about 30% is left, less the wood that heats its walls
            // and dries it (measured 2026-12-10, once the heat step asked each body's heat once a second
            // and not twice: 36 at 471 °C at most, sealed after 1780 s, done 2384 s; before, burning its
            // wood twice a second, 26).
            Build.between(helper, "charcoal from 18 logs", items, 22, 38);
        });
    }
}
