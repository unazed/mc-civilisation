package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Villagers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Optional;

/**
 * A whole settlement, run for days: a smoke test. A Town Hall in a one-room house is founded as the
 * game founds one (through a player), brought up to 32 villagers and left for five days with
 * nothing else built: no food, no beds, no work. It checks only that nothing throws and the
 * settlement is still there, and logs each day's head count and the time a tick took ("colony test
 * ..."), so a slow-down or a die-off shows in the run's log. On the last day it also checks the
 * admin snapshot: built for any page, every settlement's brief is the same, and only the page's own
 * sections are added. The world the tests run in is kept between runs (run/world), so it disbands
 * what it founded, and anything an earlier run left.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class ColonyTests {
    private ColonyTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final int DAY = 24000, DAYS = 5, PEOPLE = 32;
    private static final BlockPos HALL = new BlockPos(3, 1, 3);

    /** A plank box 7 × 7 and three high inside the room, a door in its north wall. */
    private static void house(GameTestHelper helper) {
        for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) for (int y = 0; y <= 4; y++) {
            boolean shell = y == 0 || y == 4 || x == 0 || x == 6 || z == 0 || z == 6;
            if (shell) helper.setBlock(x, y, z, Blocks.OAK_PLANKS);
        }
        helper.setBlock(new BlockPos(3, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(new BlockPos(3, 2, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    private static void leave(ServerLevel level, ServerPlayer player) {
        level.getServer().getPlayerList().remove(player);
    }

    /**
     * The admin snapshot built for the Overview and for each page with sections of its own: the
     * settlement's brief must be the same in all of them, and each must have its page's section.
     * Returns what's wrong, or null.
     */
    private static String snapshots(ServerLevel level, ConcordData data, ServerPlayer player, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        data.setStructureName(dim, s.townHall(), "Test hall");
        AdminSnapshotPayload.SettlementView brief = only(AdminSnapshotPayload.forPlayer(player, "colony/overview"), s);
        if (brief == null) return "the snapshot hasn't the settlement";
        for (String page : new String[]{"people", "economy", "buildings", "logistics"}) {
            AdminSnapshotPayload snap = AdminSnapshotPayload.forPlayer(player, s.id() + "/" + page);
            AdminSnapshotPayload.SettlementView full = only(snap, s);
            if (full == null) return "the " + page + " snapshot hasn't the settlement";
            if (!brief.summary().equals(full.summary()) || !brief.policies().equals(full.policies()) || !brief.jobs().equals(full.jobs())
                    || !brief.stats().beds().equals(full.stats().beds()) || !brief.stats().larder().equals(full.stats().larder())
                    || !brief.stats().births().equals(full.stats().births())) {
                return "the brief differs on the " + page + " page";
            }
            if (brief.villagers().size() != full.villagers().size()) return "the " + page + " page has other villagers";
            for (int i = 0; i < brief.villagers().size(); i++) {
                AdminSnapshotPayload.VillagerView a = brief.villagers().get(i), b = full.villagers().get(i);
                if (!a.id().equals(b.id()) || !a.who().equals(b.who()) || !a.factors().equals(b.factors()) || !a.body().equals(b.body())
                        || !a.output().equals(b.output()) || !a.work().worked().equals(b.work().worked())) {
                    return "villager " + a.name() + " differs on the " + page + " page";
                }
            }
            if (page.equals("buildings") && full.buildings().stream().noneMatch(x -> x.name().equals("Test hall"))) return "the hall isn't listed";
            if (!snap.colony().names().equals(List.of(new AdminSnapshotPayload.NameView(s.townHall(), "Test hall")))) {
                return "the names are " + snap.colony().names() + " on the " + page + " page";
            }
            if (page.equals("people") && full.villagers().stream().anyMatch(v -> v.work().status().isEmpty())) return "People hasn't what they're doing";
        }
        if (!brief.buildings().isEmpty() || brief.villagers().stream().anyMatch(v -> !v.work().status().isEmpty())) {
            return "the Overview's snapshot has a page's sections";
        }
        return null;
    }

    private static AdminSnapshotPayload.SettlementView only(AdminSnapshotPayload snap, Settlement s) {
        return snap.settlements().stream().filter(x -> x.summary().id().equals(s.id())).findFirst().orElse(null);
    }

    @GameTest(template = Build.ROOM, timeoutTicks = DAY * DAYS + 200)
    public static void aSettlementOfThirtyTwoLastsFiveDays(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        BlockPos hall = helper.absolutePos(HALL);
        // Whatever an earlier run left here goes first.
        data.settlementAtHall(dim, hall).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        for (long chunk : SettlementService.startingClaim(hall)) {
            data.claimOwner(dim, chunk).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        }
        house(helper);
        helper.setBlock(HALL, ConcordRegistry.TOWN_HALL.get());
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(hall.getX() + 0.5, hall.getY(), hall.getZ() + 1.5);
        Optional<net.minecraft.network.chat.Component> problem = SettlementService.checkSite(player, level, hall);
        if (problem.isPresent()) {
            leave(level, player);
            helper.fail("the site wasn't taken: " + problem.get().getString());
            return;
        }
        SettlementService.found(player, hall, "Testers", "Testham", List.of());
        Settlement founded = data.settlementAtHall(dim, hall).orElse(null);
        if (founded == null) {
            leave(level, player);
            helper.fail("nothing was founded");
            return;
        }
        Villagers.add(level, data, founded, Math.max(0, PEOPLE - data.villagersOf(founded).size()));
        LOG.info("colony test: founded {} with {} villagers", founded.name(), data.villagersOf(founded).size());
        long[] clock = {System.nanoTime()};
        for (int day = 1; day <= DAYS; day++) {
            int d = day;
            helper.runAfterDelay((long) DAY * day, () -> {
                long now = System.nanoTime();
                Optional<Settlement> s = data.settlementAtHall(dim, hall);
                LOG.info("colony test: day {}: {} villagers, {} ms a tick (with the other tests)", d,
                        s.map(x -> data.villagersOf(x).size()).orElse(-1),
                        String.format(java.util.Locale.ROOT, "%.3f", (now - clock[0]) / 1e6 / DAY));
                clock[0] = now;
                if (d < DAYS) return;
                boolean there = s.isPresent();
                String snapshot = s.map(x -> snapshots(level, data, player, x)).orElse(null);
                s.ifPresent(x -> SettlementService.disband(level.getServer(), x, List.of()));
                leave(level, player);
                if (!there) helper.fail("the settlement was gone after " + DAYS + " days");
                else if (snapshot != null) helper.fail(snapshot);
                else helper.succeed();
            });
        }
    }
}
