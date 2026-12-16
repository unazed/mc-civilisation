package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.PenBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Pens;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.concord.gametest.Yard.Step.until;

/**
 * A herder's work in a real world, with a body and without one, through the one plan (HerderWork):
 * a fenced pen of nine blocks of grass on the open ground, six cows and two pigs in it, wheat and
 * carrots in the stockpile. The herder fills its trough to two days of each (the cows' 48 wheat,
 * the pigs' 8 carrots); meanwhile the cows graze, and a block of its grass goes to dirt.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class HerderTests {
    private HerderTests() {
    }

    private static final BlockPos PEN = new BlockPos(4, 0, 10);
    private static final int WHEAT = 64, CARROTS = 16;

    private static String state(Yard y, VillagerRecord v) {
        ConcordData.Pen kept = y.data.penOf(y.dim, y.abs(PEN));
        return String.format(java.util.Locale.ROOT, "pen %s, %d grass, herd %s, trough %s, fed %s, stockpile %d wheat %d carrots, %s: %s",
                Pens.state(y.level, y.abs(PEN)), Pens.grass(y.level, y.abs(PEN)).size(), Pens.herd(y.level, y.abs(PEN)).keySet().stream().map(k -> k.id()).toList(),
                kept == null ? "none" : kept.fodder, kept == null ? "none" : kept.fed, y.stocked(Items.WHEAT), y.stocked(Items.CARROT),
                v.name(), Pens.status(y.level, v, y.abs(PEN)));
    }

    private static void round(GameTestHelper helper, boolean bodies, String name) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return;
        // Grass from 4 to 8 by 8 to 12, a fence on its edge, the pen's block in the west side facing in: nine blocks inside.
        for (int x = 4; x <= 8; x++) for (int z = 8; z <= 12; z++) {
            helper.setBlock(new BlockPos(x, -1, z), Blocks.GRASS_BLOCK);
            if (x == 4 || x == 8 || z == 8 || z == 12) helper.setBlock(new BlockPos(x, 0, z), Blocks.OAK_FENCE);
        }
        y.place(PEN, ConcordRegistry.PEN.get());
        helper.setBlock(PEN, ConcordRegistry.PEN.get().defaultBlockState().setValue(PenBlock.FACING, Direction.EAST));
        Pens.forget(y.level, y.abs(PEN));
        for (int i = 0; i < 6; i++) helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(5 + i % 3, 0, 9 + i / 3));
        for (int i = 0; i < 2; i++) helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(5 + i, 0, 11));
        y.stock(Items.WHEAT, WHEAT);
        y.stock(Items.CARROT, CARROTS);
        y.clock(9, 0);
        VillagerRecord v = y.worker();
        y.run(until("the herd's in the pen", 100, () -> Pens.herd(y.level, y.abs(PEN)).size() == 2 ? null : state(y, v))
                        .then(() -> y.staff(PEN, v)),
                until("the trough filled to two days of each", 1500, () -> {
                    String e = y.embodied(v);
                    if (e != null) return e;
                    return y.stocked(Items.WHEAT) == WHEAT - 48 && y.stocked(Items.CARROT) == CARROTS - 8 ? null : state(y, v);
                }),
                until("a block of its grass grazed to dirt", 1500, () -> Pens.grass(y.level, y.abs(PEN)).size() < 9 ? null : state(y, v))
                        .then(() -> y.log("round: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "herder_body", timeoutTicks = 4000)
    public static void aHerderFillsThePensTroughAndItsCowsGrazeWithABody(GameTestHelper helper) {
        round(helper, true, "pen, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "herder_unseen", timeoutTicks = 4000)
    public static void aHerderFillsThePensTroughAndItsCowsGrazeWithoutABody(GameTestHelper helper) {
        round(helper, false, "pen, unseen");
    }
}
