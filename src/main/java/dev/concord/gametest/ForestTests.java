package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.data.VillagerRecord;
import dev.concord.room.Box;
import dev.concord.settlement.Forests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SaplingBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static dev.concord.gametest.Yard.Step.until;

/**
 * A forester at work in a real world, with a body and without one, through the one plan
 * (ForesterWork). A lodge where the farm tests put a farm, the ground east of it marked, and so one
 * stand on its grid (every third block from the lodge) with a grown oak on it, built by hand (four
 * logs, a crown of leaves) as random ticks are off in a test world. Oak saplings in the stockpile;
 * no Logistics, so the stand is planted again from there.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class ForestTests {
    private ForestTests() {
    }

    private static final BlockPos LODGE = new BlockPos(4, 0, 10), STAND = new BlockPos(7, -1, 10);
    private static final int LOGS = 4;

    private static Yard lodge(GameTestHelper helper, boolean bodies, String name) {
        return lodge(helper, bodies, name, false);
    }

    private static Yard lodge(GameTestHelper helper, boolean bodies, String name, boolean coppice) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return null;
        helper.setBlock(STAND, Blocks.DIRT);
        for (int h = 0; h < LOGS; h++) helper.setBlock(STAND.above(1 + h), Blocks.OAK_LOG);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int h = 2; h <= 4; h++) {
                    if (dx == 0 && dz == 0 && h < LOGS) continue;
                    if (h == 4 && (Math.abs(dx) > 1 || Math.abs(dz) > 1)) continue;
                    helper.setBlock(STAND.offset(dx, 1 + h, dz), Blocks.OAK_LEAVES);
                }
            }
        }
        y.stock(Items.OAK_SAPLING, 4);
        y.place(LODGE, ConcordRegistry.FORESTER_LODGE.get());
        BlockPos a = y.abs(new BlockPos(6, -1, 9)), b = y.abs(new BlockPos(8, -1, 11));
        y.data.setMarks(y.dim, y.abs(LODGE), List.of(Box.of(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ())));
        if (coppice) y.data.setCoppice(y.dim, y.abs(LODGE), "minecraft:oak_sapling", true);
        Forests.forget(y.level, y.abs(LODGE));
        y.clock(9, 0);
        y.staff(LODGE, y.worker());
        return y;
    }

    private static String state(Yard y, VillagerRecord v) {
        return String.format(java.util.Locale.ROOT, "stand %s, stockpile %d logs %d saplings, %s holds %d, status %s",
                Forests.holds(y.level, y.abs(STAND)), y.stocked(Items.OAK_LOG), y.stocked(Items.OAK_SAPLING), v.name(),
                y.hands(v).carriedCount(), Forests.status(y.level, v, y.abs(LODGE)));
    }

    /** The oak is felled whole (no log left standing), its four logs hauled in, and a sapling planted on its stand. */
    private static void fells(GameTestHelper helper, boolean bodies, String name) {
        Yard y = lodge(helper, bodies, name);
        if (y == null) return;
        VillagerRecord v = y.worker();
        y.run(until("felled, hauled and planted again", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            for (int h = 0; h < LOGS; h++) if (y.level.getBlockState(y.abs(STAND.above(1 + h))).is(Blocks.OAK_LOG)) return state(y, v);
            boolean done = y.level.getBlockState(y.abs(STAND).above()).getBlock() instanceof SaplingBlock
                    && y.stocked(Items.OAK_LOG) == LOGS && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v);
        }).then(() -> y.log("fell: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "forest_fell_body", timeoutTicks = 2600)
    public static void aForesterFellsHaulsAndPlantsWithABody(GameTestHelper helper) {
        fells(helper, true, "forest fell, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "forest_fell_unseen", timeoutTicks = 2600)
    public static void aForesterFellsHaulsAndPlantsWithoutABody(GameTestHelper helper) {
        fells(helper, false, "forest fell, unseen");
    }

    /** A coppiced oak (the owner's lodge): felled to a stool, its logs hauled in. */
    private static void coppices(GameTestHelper helper, boolean bodies, String name) {
        Yard y = lodge(helper, bodies, name, true);
        if (y == null) return;
        VillagerRecord v = y.worker();
        y.run(until("felled to a stool and hauled", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            boolean done = y.level.getBlockState(y.abs(STAND).above()).getBlock() instanceof dev.concord.block.CoppiceStoolBlock
                    && y.stocked(Items.OAK_LOG) == LOGS && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v);
        }).then(() -> y.log("coppice: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "forest_coppice_body", timeoutTicks = 2600)
    public static void aForesterFellsACoppicedOakToAStoolWithABody(GameTestHelper helper) {
        coppices(helper, true, "forest coppice, body");
    }
}
