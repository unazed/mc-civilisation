package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.entity.ConcordVillager;
import dev.concord.room.RoomScanner;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Villagers whose body can't walk back to the Town Hall. After a few failed checks in a row they're
 * stranded: the owner is told, it shows in their status, and they stop trying to head home. If
 * nobody frees them within the grace period, they make their own way back (a teleport). No loyalty
 * cost: simulated villagers can't get stuck, so it would only ever hit bodies. While stranded,
 * their bed is judged from the Town Hall like a simulated villager's.
 */
public final class Stranded {
    /**
     * Each body is checked every this many ticks, each on its own tick (by id), so a settlement's
     * checks are spread over every tick: all of them on one pass took 40 ms with 64 bodies, a third
     * of them a pass still 7.
     */
    private static final int CHECK_EVERY = 300;
    private static final int FAILS_TO_STRAND = 3;

    public record State(long since, BlockPos at) {
    }

    private static final Map<UUID, Integer> FAILS = new HashMap<>();
    private static final Map<UUID, State> STRANDED = new HashMap<>();

    /**
     * Where a body last walked back to the Town Hall from, and when. A body still within
     * {@link #STILL} blocks of there isn't asked again (a path is the dear part) until
     * {@link #RECHECK} ticks have passed, in case it was walled in while standing still. A body that
     * moved is asked as before: walking somewhere can take it where it can't walk back from.
     */
    private record Seen(BlockPos at, long when) {
    }

    private static final Map<UUID, Seen> SEEN = new HashMap<>();
    private static final int STILL = 3;
    private static final long RECHECK = 3000;

    /** What's kept here belongs to one world (Concord clears it when the server stops). */
    public static void clear() {
        FAILS.clear();
        STRANDED.clear();
        SEEN.clear();
    }

    private Stranded() {
    }

    public static boolean is(UUID villager) {
        return STRANDED.containsKey(villager);
    }

    public static Optional<State> state(UUID villager) {
        return Optional.ofNullable(STRANDED.get(villager));
    }

    /** Game ticks until a stranded villager makes their own way back. */
    public static long ticksLeft(State st, long now) {
        return Math.max(0, ConcordConfig.STRANDED_GRACE.get() - (now - st.since()));
    }

    /** Called from a loaded settlement's pass (TickSchedule). */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        BlockPos stand = null;
        Access.Destination hall = null;
        for (VillagerRecord v : data.villagersOf(s)) {
            if (Math.floorMod(v.id().hashCode() + now, CHECK_EVERY) != 0) continue; // not this one's tick
            if (hall == null) {
                stand = Walking.hallSpot(level, data, s); // kept a minute: the room round the Town Hall isn't scanned a tick
                if (stand == null) return;
                hall = new Access.Destination(s.townHall(), List.of(s.townHall()), List.of(stand));
            }
            if (v.entity() == null || !(level.getEntity(v.entity()) instanceof ConcordVillager mob) || mob.isSleeping()) continue;
            if (!Access.canPlan(mob) || !Access.spare(level)) continue; // mid-step, or the tick's searches are spent: ask next time
            State st = STRANDED.get(v.id());
            if (st != null && now - st.since() >= ConcordConfig.STRANDED_GRACE.get()) {
                mob.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
                mob.getNavigation().stop();
                clear(v, mob, s);
                tell(level, data, s, Component.translatable("concord.stranded.rescued", v.name(), s.name()), false);
                continue;
            }
            // Too far to plan a path isn't the same as stuck; leave it for when they're closer.
            double range = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            if (mob.distanceToSqr(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5) > range * range) continue;
            Seen seen = SEEN.get(v.id());
            if (st == null && seen != null && now - seen.when() < RECHECK
                    && mob.blockPosition().distSqr(seen.at()) <= STILL * STILL) continue; // still where it could walk back from
            boolean ok = Boolean.TRUE.equals(Access.check(mob, mob.getUUID(), hall));
            if (ok) SEEN.put(v.id(), new Seen(mob.blockPosition(), now));
            else SEEN.remove(v.id());
            if (ok) {
                FAILS.remove(v.id());
                if (st != null) {
                    clear(v, mob, s);
                    tell(level, data, s, Component.translatable("concord.stranded.freed", v.name(), s.name()), false);
                }
            } else if (st == null && FAILS.merge(v.id(), 1, Integer::sum) >= FAILS_TO_STRAND) {
                BlockPos at = mob.blockPosition();
                STRANDED.put(v.id(), new State(now, at));
                mob.clearRestriction(); // stop the walk-home goal thrashing
                mob.getNavigation().stop();
                long minutes = Math.max(1, Math.round(ConcordConfig.STRANDED_GRACE.get() / 1200.0));
                tell(level, data, s, Component.translatable("concord.stranded.start", v.name(), s.name(),
                        at.toShortString(), minutes), true);
            }
        }
    }

    private static void clear(VillagerRecord v, ConcordVillager mob, Settlement s) {
        STRANDED.remove(v.id());
        FAILS.remove(v.id());
        SEEN.remove(v.id());
        mob.bind(v, s); // restores the leash to the Town Hall
    }

    private static void tell(ServerLevel level, ConcordData data, Settlement s, Component msg, boolean warn) {
        DebugLog.log(level.getServer(), "stranded", msg.getString());
        data.colony(s.colonyId()).ifPresent(c -> {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(c.owner());
            if (owner != null) owner.sendSystemMessage(msg.copy().withStyle(warn ? ChatFormatting.GOLD : ChatFormatting.GREEN));
        });
    }
}
