package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.TickSchedule;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.ClaimPathPayload;
import dev.concord.network.ClaimsPayload;
import dev.concord.sim.ClaimGrowth;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A settlement's claim growing by itself, a chunk at a time up to what its people allow, while its owner's online:
 * toward the chunks its chief wants (marked on the claim map), then ore the colony has found (only what a pick or a mine
 * has read: an edge that crept toward the rest would give it away). Which chunk is sim/ClaimGrowth's; how long one takes
 * rises with how far from the Town Hall it is.
 */
public final class Claims {
    /** How far from a Town Hall a chunk can be wanted (chunks), and how many at once. */
    public static final int REACH = 24, MOST_WANTED = 32;
    /** Chunks from the Town Hall past which one takes no longer than at this. */
    private static final int SLOWEST = 5;
    /** The most chunks a path to one that's wanted is worked out over. */
    private static final int LONGEST = 400;
    /** How long the next chunk picked stands before it's looked at again (ticks), if nothing here changed it sooner. */
    private static final int FRESH = 1200;

    private record Next(Long chunk, long at) {
    }

    private static final Map<UUID, Next> NEXT = new HashMap<>();

    private Claims() {
    }

    public static void clear() {
        NEXT.clear();
    }

    /** The claim changed, or what's wanted: the next chunk is picked again when asked. */
    static void changed(Settlement s) {
        NEXT.remove(s.id());
    }

    /** The most chunks it grows to: what it was founded on, and one for so many people. */
    public static int cap(ConcordData data, Settlement s) {
        return start() + data.villagersOf(s).size() / ConcordConfig.CLAIM_PEOPLE.get();
    }

    /** How many chunks a claim starts with. */
    private static int start() {
        int side = 2 * ConcordConfig.CLAIM_RADIUS.get() + 1;
        return side * side;
    }

    /** The chunk it's growing into, or null: at its most, or with nowhere to go. */
    public static Long next(ServerLevel level, ConcordData data, Settlement s) {
        if (s.chunkCount() >= cap(data, s)) return null;
        long now = level.getGameTime();
        Next k = NEXT.get(s.id());
        if (k != null && now >= k.at() && now - k.at() < FRESH && (k.chunk() == null || data.claimOwner(s.dimension(), k.chunk()).isEmpty())) return k.chunk();
        Land l = land(data, s);
        Long c = ClaimGrowth.next(l.claimed(), l.hall(), l.wanted(), x -> free(level, data, s, theirs(x)), l.rich());
        Long chunk = c == null ? null : theirs(c);
        NEXT.put(s.id(), new Next(chunk, now));
        return chunk;
    }

    /** What a claim's growth goes by, in ClaimGrowth's own chunks. */
    private record Land(Set<Long> claimed, long hall, Set<Long> wanted, Map<Long, Double> rich) {
    }

    private static Land land(ConcordData data, Settlement s) {
        Set<Long> claimed = new HashSet<>(), wanted = new HashSet<>();
        for (long c : s.chunks()) claimed.add(ours(c));
        for (long c : wanted(data, s)) wanted.add(ours(c));
        Map<Long, Double> rich = new HashMap<>();
        // Its best mineral, as far as the colony knows.
        data.colony(s.colonyId()).ifPresent(colony -> data.surveys(colony, s.dimension()).forEach((chunk, survey) -> {
            double most = 0;
            for (double a : survey.abundance().values()) most = Math.max(most, a);
            if (most > 0) rich.put(ours(chunk), Math.min(1, most));
        }));
        return new Land(claimed, ours(ChunkPos.asLong(s.townHall())), wanted, rich);
    }

    /** How the player's claim would grow to a chunk they want and those wanted touching it (ClaimGrowth.group), as things are now; null if none of theirs wants it. */
    public static ClaimPathPayload path(ServerPlayer player, long chunk) {
        ServerLevel level = player.serverLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Colony colony = data.colonyOf(player.getUUID()).orElse(null);
        if (colony == null) return null;
        for (Settlement s : data.settlementsOf(colony)) {
            if (!s.dimension().equals(dim) || !s.wanted().contains(chunk)) continue;
            Land l = land(data, s);
            Set<Long> group = ClaimGrowth.group(l.wanted(), ours(chunk));
            Map<Long, Boolean> free = new HashMap<>();
            List<Long> path = ClaimGrowth.path(l.claimed(), l.hall(), l.wanted(), x -> free.computeIfAbsent(x, c -> free(level, data, s, theirs(c))),
                    l.rich(), group, LONGEST).stream().map(Claims::theirs).toList();
            double ticks = -s.grown();
            for (long c : path) ticks += ticks(s, c);
            int people = (s.chunkCount() + path.size() - start()) * ConcordConfig.CLAIM_PEOPLE.get();
            return new ClaimPathPayload(group.stream().map(Claims::theirs).toList(), path, Math.max(0, (long) ticks), Math.max(0, cap(data, s) - s.chunkCount()), Math.max(0, people));
        }
        return null;
    }

    /** The chunks wanted that are still free: one another settlement has taken since pulls no more. */
    private static List<Long> wanted(ConcordData data, Settlement s) {
        return s.wanted().stream().filter(c -> data.claimOwner(s.dimension(), c).isEmpty()).toList();
    }

    private static long ours(long chunk) {
        return ClaimGrowth.at(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
    }

    private static long theirs(long c) {
        return ChunkPos.asLong(ClaimGrowth.x(c), ClaimGrowth.z(c));
    }

    private static boolean free(ServerLevel level, ConcordData data, Settlement s, long chunk) {
        return data.claimOwner(s.dimension(), chunk).isEmpty() && level.getWorldBorder().isWithinBounds(new ChunkPos(chunk));
    }

    /** Ticks a chunk takes to claim: the same for the first ring past where it was founded, then longer for each further out, up to SLOWEST. */
    public static double ticks(Settlement s, long chunk) {
        ChunkPos hall = new ChunkPos(s.townHall());
        int out = Math.max(Math.abs(ChunkPos.getX(chunk) - hall.x), Math.abs(ChunkPos.getZ(chunk) - hall.z));
        return 24000 * ConcordConfig.CLAIM_DAYS.get() * Math.pow(ConcordConfig.CLAIM_FAR.get(), Math.max(0, Math.min(out, SLOWEST) - ConcordConfig.CLAIM_RADIUS.get() - 1));
    }

    /** Each pass: its next chunk comes that much closer. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        Colony colony = data.colony(s.colonyId()).orElse(null);
        ServerPlayer owner = colony == null ? null : level.getServer().getPlayerList().getPlayer(colony.owner());
        if (owner == null) return;
        Long chunk = next(level, data, s);
        if (chunk == null) return;
        double grown = s.grown() + TickSchedule.PASS_TICKS;
        if (grown < ticks(s, chunk)) {
            data.setGrown(s, grown);
            return;
        }
        data.setGrown(s, 0);
        if (!SettlementService.claim(level, s, chunk, true)) return;
        data.log(s, "claimed", s.name());
        owner.sendSystemMessage(Component.translatable("concord.claim.grew", s.name(), s.chunkCount()).withStyle(ChatFormatting.GRAY));
    }

    /** A chief wants a chunk, or no longer does: for the nearest of their settlements in reach of it. */
    public static void want(ServerPlayer player, long chunk) {
        ServerLevel level = player.serverLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Colony colony = data.colonyOf(player.getUUID()).orElse(null);
        if (colony == null) return;
        for (Settlement s : data.settlementsOf(colony)) {
            if (s.dimension().equals(dim) && data.want(s, chunk, false)) {
                changed(s);
                return;
            }
        }
        if (data.claimOwner(dim, chunk).isPresent()) return;
        Settlement best = null;
        int near = REACH + 1;
        for (Settlement s : data.settlementsOf(colony)) {
            ChunkPos hall = new ChunkPos(s.townHall());
            int d = Math.max(Math.abs(hall.x - ChunkPos.getX(chunk)), Math.abs(hall.z - ChunkPos.getZ(chunk)));
            if (s.dimension().equals(dim) && d < near) {
                near = d;
                best = s;
            }
        }
        if (best == null || wanted(data, best).size() >= MOST_WANTED) return;
        data.want(best, chunk, true);
        changed(best);
    }

    /** What the claim map shows its chief of a settlement's growth. */
    public static ClaimsPayload.Growth view(ServerLevel level, ConcordData data, Settlement s, int owner) {
        Long next = next(level, data, s);
        int left = next == null ? -1 : (int) Math.max(0, ticks(s, next) - s.grown());
        return new ClaimsPayload.Growth(owner, s.chunkCount(), cap(data, s), wanted(data, s), next == null ? 0 : next, left);
    }
}
