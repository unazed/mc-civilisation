package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Clamps;
import dev.concord.sim.Charring;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.concord.gametest.Yard.Step.until;

/**
 * A collier's round in a real world, with a body and without one, through the one plan
 * (CollierWork): a stake on the open ground with eight oak logs round it, earthed over (the flue
 * over the stake left open), and eight more logs in the stockpile. The collier lights it and watches
 * it; then the burn is moved on to its end (two days is too long for a test, and the time is all it
 * waits for), and they open it, carry the charcoal in, stack the logs again and light it once more.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class CollierTests {
    private CollierTests() {
    }

    private static final BlockPos STAKE = new BlockPos(8, 0, 10);
    private static final int LOGS = 8;

    private static Yard clamp(GameTestHelper helper, boolean bodies, String name) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return null;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int far = Math.max(Math.abs(dx), Math.abs(dz));
                if (far == 1) {
                    helper.setBlock(STAKE.offset(dx, 0, dz), Blocks.OAK_LOG);
                    helper.setBlock(STAKE.offset(dx, 1, dz), Blocks.DIRT);
                } else if (far == 2 && Math.min(Math.abs(dx), Math.abs(dz)) <= 1) {
                    helper.setBlock(STAKE.offset(dx, 0, dz), Blocks.DIRT);
                }
            }
        }
        y.stock(Items.OAK_LOG, LOGS);
        y.place(STAKE, ConcordRegistry.CLAMP_STAKE.get());
        y.clock(9, 0);
        y.staff(STAKE, y.worker());
        return y;
    }

    private static String state(Yard y, VillagerRecord v) {
        Charring.Clamp c = Clamps.burn(y.level, y.data, y.abs(STAKE));
        return String.format(java.util.Locale.ROOT, "clamp %s (%s, since %d, now %d, %d charred, %d missing), tended %.2f, stockpile %d logs %d charcoal, %s holds %d, status %s",
                c.phase(y.level.getGameTime()), Clamps.state(y.level, y.data, y.abs(STAKE)), c.since(), y.level.getGameTime(),
                Clamps.charred(y.level, y.data, y.abs(STAKE)).size(), Clamps.missing(y.level, y.data, y.abs(STAKE)).size(), c.tended(y.level.getGameTime()),
                y.stocked(Items.OAK_LOG), y.stocked(Items.CHARCOAL), v.name(), y.hands(v).carriedCount(),
                Clamps.status(y.level, v, y.abs(STAKE)));
    }

    private static boolean burning(Yard y) {
        return Clamps.burn(y.level, y.data, y.abs(STAKE)).phase(y.level.getGameTime()) == Charring.Phase.BURNING;
    }

    private static void round(GameTestHelper helper, boolean bodies, String name) {
        Yard y = clamp(helper, bodies, name);
        if (y == null) return;
        VillagerRecord v = y.worker();
        int[] expect = {0};
        y.run(until("lit", 1200, () -> {
                    String e = y.embodied(v);
                    if (e != null) return e;
                    return burning(y) ? null : state(y, v);
                }),
                until("watched", 900, () -> Clamps.burn(y.level, y.data, y.abs(STAKE)).watched() > 0 ? null : state(y, v))
                        .then(() -> {
                            long now = y.level.getGameTime();
                            Charring.Clamp c = Clamps.burn(y.level, y.data, y.abs(STAKE));
                            Charring.Clamp done = new Charring.Clamp(c.kinds(), now - Charring.burnTicks(c.logs()) - Charring.COOL - 1,
                                    c.watched(), c.logs(), -1);
                            y.data.setClamp(y.dim, y.abs(STAKE), done);
                            expect[0] = Charring.yield(done.logs(), done.tended(now)); // the little watched of a two-day burn
                            y.log("burn moved on: %d logs, %d charcoal to expect: %s", c.logs(), expect[0], state(y, v));
                        }),
                until("opened, carried in, stacked again and lit", 3600, () -> {
                    boolean done = y.stocked(Items.CHARCOAL) == expect[0] && y.stocked(Items.OAK_LOG) == 0 && burning(y)
                            && y.hands(v).carriedCount() == 0;
                    return done ? null : state(y, v);
                }).then(() -> y.log("round: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "clamp_body", timeoutTicks = 6000)
    public static void aCollierBurnsOpensAndRestacksAClampWithABody(GameTestHelper helper) {
        round(helper, true, "clamp, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "clamp_unseen", timeoutTicks = 6000)
    public static void aCollierBurnsOpensAndRestacksAClampWithoutABody(GameTestHelper helper) {
        round(helper, false, "clamp, unseen");
    }
}
