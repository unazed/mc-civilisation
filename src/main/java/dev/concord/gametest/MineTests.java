package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.data.Colony;
import dev.concord.data.VillagerRecord;
import dev.concord.entity.ConcordVillager;
import dev.concord.settlement.Mines;
import dev.concord.sim.mining.Geology;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

import static dev.concord.gametest.Yard.Step.hold;
import static dev.concord.gametest.Yard.Step.until;

/**
 * A miner at work in a real world, with a body (MineWorkGoal) and without one (Unseen.mine),
 * through the one plan (MinerWork); each case twice, the same setup and checks. The mine is set in
 * the ground at 13 -1 13, its 3 × 3 shaft open down to the bedrock, its mix all on one mineral (the
 * chunk's richest the mod has an item for), so whole units come up within the test. The clock is
 * at 09:00. A miner only comes up with full hands (64) or off shift, so once something's been dug
 * the clock is put to 19:00, past the standard shift, as {@code /concord time set} would.
 *
 * <p>"Nothing left to mine" can't happen: a mineral's trace never runs out (mining.md), so a mine
 * always has something to dig. Its "can't work" cases are a blocked shaft and a mine nobody can
 * walk to.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class MineTests {
    private MineTests() {
    }

    private static final BlockPos MINE = new BlockPos(13, -1, 13);

    private record Pit(Yard y, VillagerRecord v, Item item, ChunkPos chunk) {
        int dug() {
            return y.holding(v, item) + y.stocked(item);
        }

        boolean surveyed() {
            Colony c = y.data.colony(y.settlement.colonyId()).orElse(null);
            return c != null && Mines.known(y.level, c, chunk).isPresent();
        }

        String state() {
            return String.format(java.util.Locale.ROOT, "%s holds %d (%d %s), stockpile %d, %s, %s", v.name(), y.hands(v).carriedCount(),
                    y.holding(v, item), item, y.stocked(item), surveyed() ? "surveyed" : "not surveyed",
                    Mines.status(y.level, y.now(v), y.abs(MINE)));
        }
    }

    /** The yard with a mine set in the ground (walled off with glass, if so) and the first villager pinned to it, on shift. */
    private static Pit mine(GameTestHelper helper, boolean bodies, String name, boolean walled) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return null;
        // The shaft: the 3 × 3 under the controller, open down to the bedrock.
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            for (int h = MINE.getY() - 1; h > MINE.getY() - 12; h--) {
                BlockPos p = new BlockPos(MINE.getX() + dx, h, MINE.getZ() + dz);
                if (y.level.getBlockState(y.abs(p)).is(Blocks.BEDROCK)) break;
                helper.setBlock(p, Blocks.AIR);
            }
        }
        if (walled) {
            // Glass three high round the cells miners stand in: nobody can get to the mine.
            for (int x = MINE.getX() - 2; x <= MINE.getX() + 2; x++) for (int z = MINE.getZ() - 2; z <= MINE.getZ() + 2; z++) {
                if (Math.abs(x - MINE.getX()) < 2 && Math.abs(z - MINE.getZ()) < 2) continue;
                for (int h = 0; h <= 2; h++) helper.setBlock(new BlockPos(x, h, z), Blocks.GLASS);
            }
        }
        y.place(MINE, ConcordRegistry.MINE.get());
        ChunkPos chunk = new ChunkPos(y.abs(MINE));
        String mineral = null;
        for (Geology.Lode l : Mines.lodes(y.level, chunk)) {
            if (Mines.item(l.mineral()) != null) {
                mineral = l.mineral();
                break;
            }
        }
        if (mineral == null) {
            y.fail("no mineral here has an item");
            return null;
        }
        y.data.setMineMix(y.dim, y.abs(MINE), Map.of(mineral, 100)); // as the mine screen leaves it with one share at 100%
        y.clock(9, 0);
        VillagerRecord v = y.worker();
        y.staff(MINE, v);
        return new Pit(y, v, Mines.item(mineral), chunk);
    }

    // ---- dig, come up, stock ----

    /**
     * The miner goes down (a body out of sight), digs, and the chunk is surveyed on the first dig;
     * off shift they come up and carry it all to the stockpile.
     */
    private static void digs(GameTestHelper helper, boolean bodies, String name) {
        Pit m = mine(helper, bodies, name, false);
        if (m == null) return;
        Yard y = m.y();
        boolean[] seenDown = {false};
        int[] dug = {0};
        y.run(until("dug underground", 3000, () -> {
            String e = y.embodied(m.v());
            if (e != null) return e;
            ConcordVillager body = y.body(m.v());
            if (body != null && body.isInvisible()) seenDown[0] = true;
            return y.holding(m.v(), m.item()) >= 1 && m.surveyed() ? null : m.state();
        }).then(() -> {
            dug[0] = m.dug();
            y.log("dug: %s", m.state());
            y.clock(19, 0);
        }), until("came up off shift and stocked it", 1500, () -> {
            String e = y.embodied(m.v());
            if (e != null) return e;
            if (bodies && !seenDown[0]) return "the body was never out of sight underground";
            return y.hands(m.v()).carriedCount() == 0 && y.stocked(m.item()) >= dug[0] ? null : m.state();
        }).then(() -> y.log("stocked: %s", m.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "mine_dig_body", timeoutTicks = 4700)
    public static void aMinerDigsAndStocksWithABody(GameTestHelper helper) {
        digs(helper, true, "mine dig, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "mine_dig_unseen", timeoutTicks = 4700)
    public static void aMinerDigsAndStocksWithoutABody(GameTestHelper helper) {
        digs(helper, false, "mine dig, unseen");
    }

    // ---- the shaft blocked ----

    /**
     * Digging, then a block falls into the shaft: nothing more is dug (allowing the unit under way
     * while the shaft's last look holds, 5 s), and the mine, which wants nobody while it can't be
     * worked (Mines.wanted), loses its miner, pinned or not.
     *
     * <p>Then, with a body, what was dug goes to the stockpile: carried by FarmWorkGoal, whose
     * FarmerWork hauls whatever a villager with no farm, mine or workshop holds. Without one it
     * doesn't: Jobs.farmUnseen and Mines.tick both skip a villager with no job, so the load stays in
     * their kept hands for good. DOCUMENTS CURRENT BEHAVIOUR, a bug (bodies and no bodies differ):
     * when it's fixed, the unseen case should end like the body's.
     */
    private static void blocked(GameTestHelper helper, boolean bodies, String name) {
        Pit m = mine(helper, bodies, name, false);
        if (m == null) return;
        Yard y = m.y();
        int[] dug = {0};
        Yard.Step after = bodies
                ? until("what was dug is stocked", 1200, () -> y.hands(m.v()).carriedCount() == 0 && y.stocked(m.item()) >= dug[0]
                        ? null : m.state())
                : hold("what was dug stays in hand (the bug)", 1200, () -> y.holding(m.v(), m.item()) >= 1 && y.stocked(m.item()) == 0
                        ? null : m.state());
        y.run(until("dug underground", 3000, () -> {
            String e = y.embodied(m.v());
            if (e != null) return e;
            return y.holding(m.v(), m.item()) >= 1 ? null : m.state();
        }).then(() -> {
            dug[0] = m.dug();
            y.log("dug before the shaft was blocked: %s", m.state());
            y.helper.setBlock(MINE.below(2), Blocks.STONE);
        }), hold("nothing more dug with the shaft blocked", 600, () -> m.dug() <= dug[0] + 1 ? null : m.state()),
                until("the blocked mine let its miner go", 200, () -> y.now(m.v()).workplace() == null ? null
                        : m.state() + ", job " + y.now(m.v()).workplace()),
                after.then(() -> y.log("blocked: %s", m.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "mine_blocked_body", timeoutTicks = 5300)
    public static void aBlockedShaftStopsTheDiggingWithABody(GameTestHelper helper) {
        blocked(helper, true, "mine blocked, body");
    }

    /** Documents current behaviour, a bug: see {@link #blocked}. */
    @GameTest(template = Yard.TEMPLATE, batch = "mine_blocked_unseen", timeoutTicks = 5300)
    public static void aBlockedShaftStopsTheDiggingWithoutABody(GameTestHelper helper) {
        blocked(helper, false, "mine blocked, unseen");
    }

    // ---- out of reach ----

    /**
     * The mine walled off with glass. With a body, nobody gets down it: nothing is dug, the chunk
     * isn't surveyed, and the miner waits as "unreachable".
     *
     * <p>Without one, the miner digs it anyway. Unseen puts a villager it first takes up at the
     * stand spot nearest their workplace (Walking.standNear), here inside the wall, never asking
     * whether that can be walked to from anywhere; from there the mine is a step away. What comes
     * up can't be carried out (no path to the stockpile), so nothing is stocked. DOCUMENTS CURRENT
     * BEHAVIOUR, a bug (bodies and no bodies differ): when it's fixed, the unseen case should end
     * like the body's.
     */
    private static void walledOff(GameTestHelper helper, boolean bodies, String name) {
        Pit m = mine(helper, bodies, name, true);
        if (m == null) return;
        Yard y = m.y();
        if (bodies) {
            y.run(hold("nothing dug behind the wall", 1200, () -> {
                String e = y.embodied(m.v());
                if (e != null) return e;
                if (!y.abs(MINE).equals(y.now(m.v()).workplace())) return m.v().name() + " lost the job";
                return m.dug() == 0 && !m.surveyed() ? null : m.state();
            }).then(() -> y.log("walled: %s", m.state())));
            return;
        }
        y.run(until("dug behind the wall all the same (the bug)", 2400, () -> {
            String e = y.embodied(m.v());
            if (e != null) return e;
            return m.surveyed() && y.holding(m.v(), m.item()) >= 1 ? null : m.state();
        }), hold("and none of it stocked", 600, () -> y.stocked(m.item()) == 0 ? null : m.state())
                .then(() -> y.log("walled: %s", m.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "mine_walled_body", timeoutTicks = 1400)
    public static void aWalledOffMineIsLeftAloneWithABody(GameTestHelper helper) {
        walledOff(helper, true, "mine walled, body");
    }

    /** Documents current behaviour, a bug: see {@link #walledOff}. */
    @GameTest(template = Yard.TEMPLATE, batch = "mine_walled_unseen", timeoutTicks = 3200)
    public static void aWalledOffMineIsStillDugWithoutABody(GameTestHelper helper) {
        walledOff(helper, false, "mine walled, unseen");
    }
}
