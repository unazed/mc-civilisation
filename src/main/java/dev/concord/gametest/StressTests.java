package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.TickSchedule;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.entity.ConcordVillager;
import dev.concord.network.Allocation;
import dev.concord.room.RoomScanner;
import dev.concord.settlement.Access;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Villagers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Load tests, only run when asked (-PstressTest on runGameTestServer): a thousand villagers, as one
 * settlement and as ten of a hundred, left for some days (-PstressDays, 3) with nothing else built,
 * like the colony test. Each day logs ("stress test ...") the head count, the bodies, the time a
 * tick took (mean, 99th percentile, worst, ticks over 50 ms) and each TickSchedule step's share and worst run.
 * Fails if the mean tick over the run passes the budget (-PstressBudget, 10 ms). Each is a batch of
 * its own, so it's timed alone. The ten are founded as the game founds them: a capital, then each
 * other with settlers moved from it; they stand well apart so their claims don't meet. With
 * -PstressSpark (and spark in run/gametest/mods) each is profiled by spark, saved to a file.
 * <p>
 * The third, rough ground: one settlement on {@link Terrain} (-PstressSeed, else a random one,
 * logged), the body cap raised to -PstressBodies (64) and every villager a body, each put down on
 * a random cell of the claim, an eighth of them in a pit or on a mesa. Some walk straight home,
 * some have far to go or a long way round, some can't. Fails as well if any that started where
 * they couldn't walk to the Town Hall still can't at the end (the stranded rescue should have
 * brought them).
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class StressTests {
    private StressTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final int DAY = 24000, PEOPLE = 1000, SETTLEMENTS = 10;
    private static final BlockPos HALL = new BlockPos(3, 1, 3);
    /** How far from the test the ten start (clear of the other tests' places), along x. */
    private static final int AWAY = 1024;

    @GameTestGenerator
    public static List<TestFunction> stress() {
        if (!Boolean.getBoolean("concord.stress")) return List.of();
        int days = Math.max(1, Integer.getInteger("concord.stressDays", 3));
        double budget = Double.parseDouble(System.getProperty("concord.stressBudget", "10"));
        String structure = Concord.MODID + ":" + Build.ROOM;
        int ticks = DAY * days + 400;
        String seedText = System.getProperty("concord.stressSeed", "");
        long seed = seedText.isBlank() ? new Random().nextLong() : Long.parseLong(seedText.trim());
        int bodies = Math.max(1, Integer.getInteger("concord.stressBodies", 64));
        return List.of(
                new TestFunction("stress_one", "stresstests.onesettlementofathousand", structure, ticks, 0, true,
                        h -> run(h, "one of " + PEOPLE, List.of(h.absolutePos(HALL)), PEOPLE, days, budget, null)),
                new TestFunction("stress_ten", "stresstests.tensettlementsofahundred", structure, ticks, 0, true,
                        h -> run(h, SETTLEMENTS + " of " + PEOPLE / SETTLEMENTS, apart(h), PEOPLE / SETTLEMENTS, days, budget, null)),
                new TestFunction("stress_rough", "stresstests.roughground", structure, ticks, 0, true,
                        h -> run(h, "rough ground", List.of(h.absolutePos(HALL).offset(0, 0, AWAY)), bodies, days, budget,
                                new Rough(seed, bodies))));
    }

    /** The rough ground test's seed and bodies (the body cap for the test, and the settlement's size). */
    private record Rough(long seed, int bodies) {
    }

    /** The ground over the Town Hall's claim, built. */
    private static Terrain ground(ServerLevel level, BlockPos hall, long seed) {
        int r = ConcordConfig.CLAIM_RADIUS.get();
        int x0 = ((hall.getX() >> 4) - r) * 16, z0 = ((hall.getZ() >> 4) - r) * 16, size = (2 * r + 1) * 16;
        Terrain t = Terrain.of(seed, x0, z0, size, hall.getX() - x0, hall.getZ() - z0);
        t.build(level, hall.getY() - 1);
        return t;
    }

    /** Puts every body down on the ground: an eighth in pits and on mesas, taking turns, the rest anywhere off the house. */
    private static String scatter(ServerLevel level, ConcordData data, Settlement s, Terrain t, int floorY, long seed) {
        Random r = new Random(seed ^ 0x5DEECE66DL);
        List<ConcordVillager> mobs = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.entity() != null && level.getEntity(v.entity()) instanceof ConcordVillager mob) mobs.add(mob);
        }
        Collections.shuffle(mobs, r);
        int features = mobs.size() / 8, inPits = 0, onMesas = 0;
        for (int i = 0; i < mobs.size(); i++) {
            int x, z;
            if (i < features && (i % 2 == 0 ? !t.pits.isEmpty() : !t.mesas.isEmpty())) {
                int[] f = i % 2 == 0 ? t.pits.get(r.nextInt(t.pits.size())) : t.mesas.get(r.nextInt(t.mesas.size()));
                x = f[0] + (i % 2 == 0 ? 0 : r.nextInt(3) - 1);
                z = f[1] + (i % 2 == 0 ? 0 : r.nextInt(3) - 1);
                if (i % 2 == 0) inPits++;
                else onMesas++;
            } else {
                do {
                    x = 1 + r.nextInt(t.size - 2);
                    z = 1 + r.nextInt(t.size - 2);
                } while (t.fromHall(x, z) < 6);
            }
            BlockPos at = t.stand(x, z, floorY);
            ConcordVillager mob = mobs.get(i);
            mob.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            mob.getNavigation().stop();
        }
        return mobs.size() + " bodies put down, " + inPits + " in pits and " + onMesas + " on mesas";
    }

    /** Each body that can walk to the Town Hall now (true), can't (false), or can't be asked (absent: mid-air, out of range). */
    private static Map<UUID, Boolean> reach(ServerLevel level, ConcordData data, Settlement s) {
        Map<UUID, Boolean> out = new java.util.HashMap<>();
        Optional<Long> spot = Villagers.hallSpot(level, data, s);
        if (spot.isEmpty()) return out;
        long p = spot.get();
        BlockPos stand = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
        Access.Destination hall = new Access.Destination(s.townHall(), List.of(s.townHall()), List.of(stand));
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.entity() == null || !(level.getEntity(v.entity()) instanceof ConcordVillager mob)) continue;
            Boolean ok = Access.check(mob, mob.getUUID(), hall);
            if (ok != null) out.put(v.id(), ok);
        }
        return out;
    }

    /** The ten Town Halls: in a row along x, far enough apart that their claims leave a chunk between. */
    private static List<BlockPos> apart(GameTestHelper helper) {
        int r = ConcordConfig.CLAIM_RADIUS.get();
        int step = (2 * r + 2) * 16;
        BlockPos first = helper.absolutePos(HALL).offset(AWAY, 0, 0);
        List<BlockPos> out = new ArrayList<>();
        for (int i = 0; i < SETTLEMENTS; i++) out.add(first.offset(i * step, 0, 0));
        return out;
    }

    /** A plank box 7 × 7 and three high inside round a Town Hall (absolute), a door in its north wall, cleared round. */
    private static void house(ServerLevel level, BlockPos hall) {
        BlockPos o = hall.offset(-3, -1, -3);
        for (int x = -2; x < 9; x++) for (int z = -2; z < 9; z++) for (int y = 0; y <= 5; y++) {
            level.setBlock(o.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) for (int y = 0; y <= 4; y++) {
            boolean shell = y == 0 || y == 4 || x == 0 || x == 6 || z == 0 || z == 6;
            if (shell) level.setBlock(o.offset(x, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        }
        level.setBlock(o.offset(3, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        level.setBlock(o.offset(3, 2, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
        level.setBlock(hall, ConcordRegistry.TOWN_HALL.get().defaultBlockState(), 3);
    }

    /** Disbands whatever an earlier run left at a Town Hall or on its claim. */
    private static void clear(ServerLevel level, ConcordData data, String dim, BlockPos hall) {
        data.settlementAtHall(dim, hall).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        for (long chunk : SettlementService.startingClaim(hall)) {
            data.claimOwner(dim, chunk).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        }
    }

    private static void run(GameTestHelper helper, String what, List<BlockPos> halls, int each, int days, double budget, Rough rough) {
        ServerLevel level = helper.getLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        int usualCap = ConcordConfig.PHYSICAL_CAP.get();
        if (rough != null) ConcordConfig.PHYSICAL_CAP.set(Math.min(256, rough.bodies()));
        Runnable restoreCap = () -> ConcordConfig.PHYSICAL_CAP.set(usualCap);
        for (BlockPos hall : halls) clear(level, data, dim, hall);
        Terrain terrain = rough == null ? null : ground(level, halls.get(0), rough.seed());
        for (BlockPos hall : halls) house(level, hall);

        // Founded through a player, as the game founds them: the capital, then the rest with settlers from it.
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        List<Settlement> founded = new ArrayList<>();
        String problem = null;
        for (int i = 0; i < halls.size() && problem == null; i++) {
            BlockPos hall = halls.get(i);
            player.moveTo(hall.getX() + 0.5, hall.getY(), hall.getZ() + 1.5);
            Optional<net.minecraft.network.chat.Component> site = SettlementService.checkSite(player, level, hall);
            if (site.isPresent()) {
                problem = "settlement " + (i + 1) + "'s site wasn't taken: " + site.get().getString();
                break;
            }
            List<Allocation> takes = List.of();
            if (i > 0) {
                Settlement capital = founded.get(0);
                int need = ConcordConfig.SETTLERS_REQUIRED.get();
                int short_ = need - SettlementService.spare(data, capital);
                if (short_ > 0) Villagers.add(level, data, capital, short_);
                takes = List.of(new Allocation(capital.id(), need));
            }
            SettlementService.found(player, hall, "Stressers", "Stress " + (i + 1), takes);
            Optional<Settlement> s = data.settlementAtHall(dim, hall);
            if (s.isEmpty()) problem = "settlement " + (i + 1) + " wasn't founded";
            else founded.add(s.get());
        }
        // Its connection takes no mod payloads, so it goes before the tick runs (a survey's lore would crash it).
        level.getServer().getPlayerList().remove(player);
        if (problem != null) {
            for (Settlement s : founded) SettlementService.disband(level.getServer(), s, List.of());
            restoreCap.run();
            helper.fail(problem);
            return;
        }
        for (Settlement s : founded) Villagers.add(level, data, s, Math.max(0, each - data.villagersOf(s).size()));
        int startHeads = heads(data, founded);
        LOG.info("stress test {}: founded, {} villagers, {} days, budget {} ms a tick", what, startHeads, days, budget);
        Set<UUID> startedStuck = new HashSet<>();
        if (terrain != null) {
            Settlement s = founded.get(0);
            Villagers.embodyMissing(level, data, s);
            String put = scatter(level, data, s, terrain, halls.get(0).getY() - 1, rough.seed());
            helper.runAfterDelay(40, () -> { // on their feet by now
                Map<UUID, Boolean> r = reach(level, data, s);
                r.forEach((id, ok) -> {
                    if (!ok) startedStuck.add(id);
                });
                long yes = r.values().stream().filter(b -> b).count();
                LOG.info("stress test {}: seed {}, {} pits, {} mesas; {}; {} can walk to the Town Hall, {} can't, {} couldn't be asked",
                        what, rough.seed(), terrain.pits.size(), terrain.mesas.size(), put, yes, r.size() - yes,
                        bodies(data, founded) - r.size());
            });
        }

        long[] tick = new long[DAY];
        int[] n = {0};
        long[] last = {0};
        double[] total = {0};
        TickSchedule.measure(true);
        spark(level, "spark profiler start");
        helper.onEachTick(() -> {
            long now = System.nanoTime();
            if (last[0] != 0 && n[0] < tick.length) tick[n[0]++] = now - last[0];
            last[0] = now;
        });
        for (int day = 1; day <= days; day++) {
            int d = day;
            helper.runAfterDelay((long) DAY * day, () -> {
                long[] t = Arrays.copyOf(tick, n[0]);
                n[0] = 0;
                Arrays.sort(t);
                double mean = t.length == 0 ? 0 : Arrays.stream(t).sum() / 1e6 / t.length;
                double p99 = t.length == 0 ? 0 : t[Math.min(t.length - 1, (int) (t.length * 0.99))] / 1e6;
                double worst = t.length == 0 ? 0 : t[t.length - 1] / 1e6;
                long over = Arrays.stream(t).filter(x -> x > 50_000_000L).count();
                total[0] += mean;
                LOG.info("stress test {}: day {}: {} villagers, {} with bodies; a tick {} ms mean, {} ms 99th, {} ms worst, {} over 50 ms; steps {}",
                        what, d, heads(data, founded), bodies(data, founded), f(mean), f(p99), f(worst), over, steps(TickSchedule.takeMeasured()));
                if (d < days) return;
                TickSchedule.measure(false);
                spark(level, "spark profiler stop --save-to-file --comment stress-" + what.replace(' ', '-'));
                boolean there = founded.stream().allMatch(s -> data.settlement(s.id()).isPresent());
                int endHeads = heads(data, founded);
                int stillStuck = 0, unknown = 0;
                if (terrain != null && there) {
                    Map<UUID, Boolean> r = reach(level, data, founded.get(0));
                    for (UUID id : startedStuck) {
                        Boolean ok = r.get(id);
                        if (ok == null) unknown++;
                        else if (!ok) stillStuck++;
                    }
                    long cant = r.values().stream().filter(b -> !b).count();
                    LOG.info("stress test {}: at the end, of the {} that started stuck {} can walk to the Town Hall, {} can't, {} couldn't be asked; {} of all can't",
                            what, startedStuck.size(), startedStuck.size() - stillStuck - unknown, stillStuck, unknown, cant);
                }
                restoreCap.run();
                for (int i = founded.size() - 1; i >= 0; i--) {
                    data.settlement(founded.get(i).id()).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
                }
                double overall = total[0] / days;
                if (!there) helper.fail("a settlement was gone after " + days + " days");
                else if (endHeads < startHeads) helper.fail((startHeads - endHeads) + " villagers died (nothing here should kill anyone in " + days + " days)");
                else if (stillStuck > 0) helper.fail(stillStuck + " of the " + startedStuck.size() + " that started stuck still can't walk to the Town Hall");
                else if (overall > budget) helper.fail("a tick took " + f(overall) + " ms on average, over the " + f(budget) + " ms budget");
                else helper.succeed();
            });
        }
    }

    /** A spark command, if asked for (-PstressSpark, spark in run/gametest/mods): profiles go to run/gametest/config/spark. */
    private static void spark(ServerLevel level, String command) {
        if (!Boolean.getBoolean("concord.stressSpark")) return;
        var server = level.getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    private static int heads(ConcordData data, List<Settlement> ss) {
        int n = 0;
        for (Settlement s : ss) n += data.settlement(s.id()).map(x -> data.villagersOf(x).size()).orElse(0);
        return n;
    }

    private static int bodies(ConcordData data, List<Settlement> ss) {
        int n = 0;
        for (Settlement s : ss) {
            Optional<Settlement> now = data.settlement(s.id());
            if (now.isEmpty()) continue;
            for (VillagerRecord v : data.villagersOf(now.get())) if (v.entity() != null) n++;
        }
        return n;
    }

    /** Each step's mean ms a tick over the day and its worst single run, dearest first. */
    private static String steps(Map<String, long[]> m) {
        List<Map.Entry<String, long[]>> es = new ArrayList<>(m.entrySet());
        es.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, long[]> e : es) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(e.getKey()).append(' ').append(f(e.getValue()[0] / 1e6 / DAY)).append(" (worst ").append(f(e.getValue()[2] / 1e6)).append(')');
        }
        return sb.toString();
    }

    private static String f(double x) {
        return String.format(Locale.ROOT, "%.3f", x);
    }
}
