package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.settlement.Claims;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/** A claim growing by itself through the settlement's own pass, toward what its chief wants, and stopping at its most. */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class ClaimTests {
    private ClaimTests() {
    }

    @GameTest(template = Yard.TEMPLATE, batch = "claim_grows", timeoutTicks = 2000)
    public static void aClaimGrowsTowardWhatItsChiefWantsAndStopsAtItsMost(GameTestHelper helper) {
        Yard y = Yard.found(helper, false, "claim, grows");
        if (y == null) return;
        var s = y.settlement;
        ServerPlayer chief = y.level.getServer().getPlayerList().getPlayer(y.data.colony(s.colonyId()).orElseThrow().owner());
        ChunkPos hall = new ChunkPos(s.townHall());
        int start = s.chunkCount(), cap = Claims.cap(y.data, s);
        long wanted = 0;
        ChunkPos way = null;
        for (int[] d : new int[][]{{0, 1}, {1, 0}, {0, -1}, {-1, 0}}) { // a way that's free: other tests' claims are about
            boolean free = true;
            for (int k = 2; k <= 5; k++) free &= y.data.claimOwner(y.dim, ChunkPos.asLong(hall.x + d[0] * k, hall.z + d[1] * k)).isEmpty();
            if (free && way == null) {
                way = new ChunkPos(d[0], d[1]);
                wanted = ChunkPos.asLong(hall.x + d[0] * 5, hall.z + d[1] * 5);
            }
        }
        if (way == null || cap <= start) {
            y.fail("no way free, or no room to grow: " + start + " of " + cap);
            return;
        }
        double five = Claims.ticks(s, ChunkPos.asLong(hall.x + 5, hall.z)), ten = Claims.ticks(s, ChunkPos.asLong(hall.x + 10, hall.z));
        if (five != ten || five <= Claims.ticks(s, ChunkPos.asLong(hall.x + 4, hall.z))) {
            y.fail("five out takes " + five + ", ten " + ten);
            return;
        }
        Claims.want(chief, wanted);
        var path = Claims.path(chief, wanted);
        List<Long> got = new ArrayList<>();
        ChunkPos to = way;
        long want = wanted;
        helper.onEachTick(() -> {
            if (s.chunkCount() > start + got.size()) got.add(s.chunks()[s.chunkCount() - 1]);
            Long next = Claims.next(y.level, y.data, s);
            if (next != null) y.data.setGrown(s, Math.max(s.grown(), Claims.ticks(s, next) - 150)); // two passes off
        });
        helper.runAfterDelay(300 * (cap - start) + 500, () -> {
            boolean toward = !got.isEmpty() && (ChunkPos.getX(got.get(0)) - hall.x) * to.x + (ChunkPos.getZ(got.get(0)) - hall.z) * to.z == 2;
            Yard.LOG.info("claim test: {} to {} of {}, first toward it {}, wanted {}", start, s.chunkCount(), cap, toward, s.wanted());
            if (s.chunkCount() != cap) y.fail("grew to " + s.chunkCount() + ", its most is " + cap);
            else if (!toward) y.fail("its first chunk wasn't toward the one wanted");
            else if (path == null || path.path().isEmpty() || !path.path().get(0).equals(got.get(0))) y.fail("it didn't go the way the map said");
            else if (!s.wanted().contains(want)) y.fail("what was wanted was forgotten before it was claimed");
            else y.succeed();
        });
    }
}
