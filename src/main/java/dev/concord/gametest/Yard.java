package dev.concord.gametest;

import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.entity.ConcordVillager;
import dev.concord.settlement.Carrier;
import dev.concord.settlement.Jobs;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Unseen;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A small settlement for the work tests (FarmTests, MineTests, WorkshopTests), built in the yard
 * (structure/yard.nbt: 17 × 5 × 17, tools/gametest/empty.py). Everything is founded and placed as
 * the game does it: a Town Hall founded through a mock player, controllers placed by that player
 * (their own setPlacedBy), a worker given the job from the admin menu's path (Jobs.act "assign",
 * so pinned) and the workplace capped at one, so one worker's work is what's watched.
 *
 * <p>With bodies, the founders get theirs as usual; without, the body cap (physicalCap) is 0 for
 * the test, so they work unseen (Unseen) through the same plan. The cap is the game's own way to
 * have villagers without bodies, and it's global: so each work test runs in a batch of its own, and
 * puts the cap back when it ends (a test with bodies sets it back first thing, in case one before
 * it timed out). Every test ends by disbanding and taking its controllers away, as a test before it
 * may have left a settlement or a controller where this one claims.
 *
 * <p>Places are counted from the yard's corner, the ground's top at y -1 (stone), feet at y 0:
 * <pre>
 *   x 0..4, z 0..4    the Town Hall's house (hall at 1 0 1), door at 2 0 4
 *   x 6..10, z 0..4   the stockpile's house (controller 7 0 1, barrels at 9 0 1..3), door at 8 0 4
 *   x 11..15, z 0..4  a workshop's house, when a test builds one
 *   z 5..16           open ground for farms and mines
 * </pre>
 */
final class Yard {
    static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");

    /** The template the work tests are built in. */
    static final String TEMPLATE = "yard";
    /** How often the steps are looked at (ticks). */
    static final int POLL = 10;

    static final BlockPos HALL = new BlockPos(1, 0, 1), STOCKPILE = new BlockPos(7, 0, 1);
    /**
     * The stockpile's containers (barrels: chests side by side would join). A container holds one
     * good at a time, so it has three: with one, a harvest's seed found no room once its wheat had
     * it, and was thrown away.
     */
    static final List<BlockPos> BARRELS = List.of(new BlockPos(9, 0, 1), new BlockPos(9, 0, 2), new BlockPos(9, 0, 3));

    /** The body cap the server started with, kept the first time a test changes it. */
    private static Integer usualCap;

    final GameTestHelper helper;
    final ServerLevel level;
    final ConcordData data;
    final String dim;
    final boolean bodies;
    final String name;
    private final ServerPlayer chief;
    private final List<BlockPos> placed = new ArrayList<>();
    private final BlockPos hall;
    Settlement settlement;
    private boolean over, gone;

    private Yard(GameTestHelper helper, boolean bodies, String name) {
        this.helper = helper;
        this.level = helper.getLevel();
        this.data = ConcordData.get(level.getServer());
        this.dim = SettlementService.dimensionId(level);
        this.bodies = bodies;
        this.name = name;
        this.hall = helper.absolutePos(HALL);
        this.chief = helper.makeMockServerPlayerInLevel();
    }

    /**
     * The Town Hall's house and the stockpile's, founded and stocked with nothing; null (and the
     * test failed) if the site isn't taken.
     */
    static Yard found(GameTestHelper helper, boolean bodies, String name) {
        setCap(bodies ? null : 0);
        Yard y = new Yard(helper, bodies, name);
        y.clearEarlier();
        house(helper, 0, 0);
        house(helper, 6, 0);
        helper.setBlock(HALL, ConcordRegistry.TOWN_HALL.get());
        BlockPos stand = helper.absolutePos(new BlockPos(3, 0, 3));
        y.chief.moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        Optional<net.minecraft.network.chat.Component> problem = SettlementService.checkSite(y.chief, y.level, y.hall);
        if (problem.isPresent()) {
            y.fail("the site wasn't taken: " + problem.get().getString());
            return null;
        }
        SettlementService.found(y.chief, y.hall, "Testers", "Yard", List.of());
        y.settlement = y.data.settlementAtHall(y.dim, y.hall).orElse(null);
        if (y.settlement == null) {
            y.fail("nothing was founded");
            return null;
        }
        y.place(STOCKPILE, ConcordRegistry.STOCKPILE.get());
        for (BlockPos c : BARRELS) helper.setBlock(c, Blocks.BARREL);
        return y;
    }

    /** A settlement or controller an earlier run (or a test that timed out) left on this claim goes first. */
    private void clearEarlier() {
        data.settlementAtHall(dim, hall).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        List<Long> claim = new ArrayList<>();
        for (long chunk : SettlementService.startingClaim(hall)) {
            claim.add(chunk);
            data.claimOwner(dim, chunk).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        }
        for (BlockPos c : data.controllersIn(dim)) {
            if (claim.contains(ChunkPos.asLong(c))) data.forgetStructure(dim, c);
        }
    }

    /** The physical cap: null for the server's own. */
    private static void setCap(Integer cap) {
        if (usualCap == null) usualCap = ConcordConfig.PHYSICAL_CAP.get();
        ConcordConfig.PHYSICAL_CAP.set(cap == null ? usualCap : cap);
    }

    /** A plank box 5 × 5 and three high (inside 3 × 3 × 2) on the ground, a door in its south wall. */
    static void house(GameTestHelper helper, int x0, int z0) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) for (int y = 0; y <= 3; y++) {
            boolean shell = y == 3 || x == 0 || x == 4 || z == 0 || z == 4;
            if (shell) helper.setBlock(x0 + x, y, z0 + z, Blocks.OAK_PLANKS);
        }
        helper.setBlock(new BlockPos(x0 + 2, 0, z0 + 4), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(new BlockPos(x0 + 2, 1, z0 + 4), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    /** A controller set down by the chief, as a player places one (its own setPlacedBy runs). */
    void place(BlockPos at, Block block) {
        helper.setBlock(at, block);
        BlockPos abs = helper.absolutePos(at);
        BlockState state = level.getBlockState(abs);
        block.setPlacedBy(level, abs, state, chief, new ItemStack(block.asItem()));
        placed.add(at);
    }

    BlockPos abs(BlockPos at) {
        return helper.absolutePos(at);
    }

    /** The settlement's longest-serving villager: the one given the job. */
    VillagerRecord worker() {
        return data.villagersOf(settlement).get(0);
    }

    /** The villager's record as it is now (null if they're gone). */
    VillagerRecord now(VillagerRecord v) {
        return data.villager(v.id()).orElse(null);
    }

    /**
     * Gives the villager the job at a workplace from the admin menu's path (pinned), and caps the
     * workplace at one worker, so nobody else joins them.
     */
    void staff(BlockPos at, VillagerRecord v) {
        BlockPos abs = abs(at);
        Jobs.act(chief, settlement.id(), abs, v.id(), "assign");
        for (int i = 0; i < 16 && Jobs.demand(level, data, settlement).getOrDefault(abs, 0) > 1; i++) {
            Jobs.act(chief, settlement.id(), abs, null, "cap-");
        }
    }

    /** The clock, as {@code /concord time set} sets it: today, at this hour. */
    void clock(int hour, int minute) {
        long offset = Math.floorMod(hour - 6, 24) * 1000L + Math.round(minute * 1000 / 60.0);
        for (ServerLevel l : level.getServer().getAllLevels()) {
            long day = Math.floorDiv(l.getDayTime(), 24000L);
            l.setDayTime(day * 24000L + offset);
        }
    }

    /** A villager's hands: their body's, or kept in the settlement's data. */
    Carrier hands(VillagerRecord v) {
        return Unseen.hands(level, data, v);
    }

    int holding(VillagerRecord v, Item item) {
        int n = 0;
        for (ItemStack s : hands(v).carried()) if (s.is(item)) n += s.getCount();
        return n;
    }

    /** The villager's body, or null. */
    ConcordVillager body(VillagerRecord v) {
        VillagerRecord r = now(v);
        if (r == null || r.entity() == null) return null;
        return level.getEntity(r.entity()) instanceof ConcordVillager c && c.isAlive() ? c : null;
    }

    /** How many of an item the stockpile's barrels hold. */
    int stocked(Item item) {
        int n = 0;
        for (BlockPos c : BARRELS) {
            Container barrel = helper.getBlockEntity(c);
            for (int i = 0; i < barrel.getContainerSize(); i++) if (barrel.getItem(i).is(item)) n += barrel.getItem(i).getCount();
        }
        return n;
    }

    /** Puts so many of an item into an empty barrel of the stockpile's (one good to a container). */
    void stock(Item item, int count) {
        for (BlockPos c : BARRELS) {
            Container barrel = helper.getBlockEntity(c);
            if (!barrel.isEmpty()) continue;
            for (int i = 0; i < barrel.getContainerSize() && count > 0; i++) {
                int n = Math.min(count, item.getDefaultMaxStackSize());
                barrel.setItem(i, new ItemStack(item, n));
                count -= n;
            }
            barrel.setChanged();
            return;
        }
        throw new IllegalStateException("no empty barrel for " + item);
    }

    /**
     * Fails unless the worker is as the test means: with a body when it has bodies, and without
     * one (never given one) when it hasn't. Null when they are.
     */
    String embodied(VillagerRecord v) {
        boolean has = body(v) != null;
        if (bodies && !has) return v.name() + " has no body";
        if (!bodies && now(v) != null && now(v).entity() != null) return v.name() + " was given a body";
        return null;
    }

    // ---- steps ----

    /**
     * One stage of a test. Until: done as soon as its check passes (null), failed if it hasn't
     * within its ticks. Hold: its check must pass at every look for all its ticks (nothing that
     * shouldn't happen does). Either way, then runs once it's over.
     */
    record Step(String what, int ticks, boolean hold, Supplier<String> check, Runnable then) {
        static Step until(String what, int ticks, Supplier<String> check) {
            return new Step(what, ticks, false, check, () -> { });
        }

        static Step hold(String what, int ticks, Supplier<String> check) {
            return new Step(what, ticks, true, check, () -> { });
        }

        Step then(Runnable after) {
            return new Step(what, ticks, hold, check, after);
        }
    }

    /** The test's whole budget for these steps (its timeout must be more). */
    static int budget(Step... steps) {
        int n = 0;
        for (Step s : steps) n += s.ticks() + POLL;
        return n;
    }

    /**
     * Runs the steps in order, looked at every POLL ticks (all scheduled now: a task added while
     * the test's tasks run could be lost). Succeeds after the last, and ends the yard either way.
     * The chief has set everything up by now and goes: the mock player's connection takes no mod
     * payloads (a survey's lore for its owner would crash the server), and an owner who isn't
     * online is sent nothing.
     */
    void run(Step... steps) {
        leave();
        int[] at = {0};
        long[] since = {0};
        int total = budget(steps);
        for (int t = POLL; t <= total; t += POLL) {
            long tick = t;
            helper.runAfterDelay(t, () -> {
                if (over || at[0] >= steps.length) return;
                Step s = steps[at[0]];
                long in = tick - since[0];
                String problem;
                try {
                    problem = s.check().get();
                } catch (RuntimeException e) {
                    fail(s.what() + ": " + e);
                    return;
                }
                if (s.hold() ? problem != null : problem != null && in >= s.ticks()) {
                    fail(s.what() + " (after " + in + " ticks): " + problem);
                    return;
                }
                if (s.hold() ? in < s.ticks() : problem != null) return;
                LOG.info("work test {}: {} after {} ticks", name, s.what(), in);
                s.then().run();
                since[0] = tick;
                if (++at[0] == steps.length) succeed();
            });
        }
    }

    /** Logs a line of what's to be compared between bodies and none. */
    void log(String format, Object... args) {
        LOG.info("work test {}: {}", name, String.format(Locale.ROOT, format, args));
    }

    void succeed() {
        end();
        helper.succeed();
    }

    void fail(String why) {
        end();
        helper.fail(why);
    }

    private void leave() {
        if (gone) return;
        gone = true;
        level.getServer().getPlayerList().remove(chief);
    }

    /** Disbands, takes its controllers away, lets the chief go and puts the body cap back. */
    private void end() {
        if (over) return;
        over = true;
        data.settlementAtHall(dim, hall).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        for (BlockPos p : placed) {
            helper.setBlock(p, Blocks.AIR);
            data.forgetStructure(dim, abs(p));
        }
        leave();
        setCap(null);
    }
}
