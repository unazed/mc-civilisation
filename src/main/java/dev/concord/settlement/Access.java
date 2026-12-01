package dev.concord.settlement;

import dev.concord.debug.DebugLog;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * How villagers get to things a structure offers: a bed, later a crop or a workstation.
 * <p>
 * Two checks. Structurally, a {@link Destination} is usable only if it has somewhere to stand next
 * to it inside the structure's working space; that needs no villager. Per villager, whether they
 * can actually walk there from where they are, found with a real path and remembered for a while,
 * so a bed a villager can't reach doesn't count as their home. Villagers without a loaded body are
 * judged from the Town Hall: a stand-in walks from its working space ({@link #fromHall}).
 */
public final class Access {
    /** Something to walk to: the block(s) it occupies and the cells you'd stand in to use it. */
    public record Destination(BlockPos key, List<BlockPos> blocks, List<BlockPos> spots) {
    }

    /** How long a reach check is trusted before it's done again. */
    private static final long FRESH_TICKS = 600;

    private record Known(boolean reachable, long at) {
    }

    private static final Map<UUID, Map<BlockPos, Known>> REACH = new HashMap<>();

    private Access() {
    }

    /**
     * A destination occupying {@code blocks}, usable from standable cells inside {@code working}
     * that are beside any of them, level or one up or down (reaching up to a top bunk or a stacked
     * chest, or down to a block set into the floor), or right on top of one. Null if there are none
     * (blocked in, or only reachable from outside the structure).
     */
    public static Destination destination(Level level, BlockPos key, List<BlockPos> blocks, Set<Long> working) {
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos b : blocks) {
            List<BlockPos> near = new ArrayList<>();
            near.add(b.above());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) near.add(b.relative(d).above(dy));
            }
            for (BlockPos c : near) {
                if (blocks.contains(c) || spots.contains(c)) continue;
                if (working.contains(RoomScanner.pack(c.getX(), c.getY(), c.getZ())) && standable(level, c)) spots.add(c.immutable());
            }
        }
        return spots.isEmpty() ? null : new Destination(key.immutable(), List.copyOf(blocks), List.copyOf(spots));
    }

    public static boolean standable(Level level, BlockPos c) {
        return level.getBlockState(c).getCollisionShape(level, c).isEmpty()
                && level.getBlockState(c.above()).getCollisionShape(level, c.above()).isEmpty()
                && level.getBlockState(c.below()).isFaceSturdy(level, c.below(), Direction.UP);
    }

    /**
     * A path for the mob to follow to the nearest reachable spot of {@code d}, planned with its own
     * navigation (so vanilla re-plans it towards the same spot when blocks change along the way),
     * or null. Records the answer for {@link #reachable}; a destination beyond the mob's follow
     * range isn't judged either way.
     */
    public static Path path(PathfinderMob mob, Destination d) {
        return path(mob, mob.getUUID(), d);
    }

    /**
     * Whether a path planned from where the mob is right now means anything. Vanilla won't plan for
     * a mob in mid-air (stepping up a stair, jumping), so asking then gets a false "can't reach".
     */
    public static boolean canPlan(PathfinderMob mob) {
        return mob.onGround() || mob.isInLiquid() || mob.isPassenger();
    }

    /**
     * As {@link #path(PathfinderMob, Destination)}, recording the answer under {@code key}. When the
     * mob's own search gives up short (its node budget ran out), a stand-in at its feet settles
     * whether the spot is reachable, and the mob gets the partial path to start along.
     */
    public static Path path(PathfinderMob mob, UUID key, Destination d) {
        List<BlockPos> spots = spots(mob, d);
        if (spots == null) return null; // not an answer: nothing recorded
        BlockPos partialAt = null;
        for (BlockPos c : spots) {
            Path p = mob.getNavigation().createPath(c, 0);
            if (p != null && p.canReach()) {
                record(mob, key, d, true);
                return p;
            }
            if (p != null && partialAt == null) partialAt = c;
        }
        PathfinderMob planner = planner(mob);
        boolean ok = planner != mob && reaches(planner, spots);
        record(mob, key, d, ok);
        if (!ok || partialAt == null) return null;
        return mob.getNavigation().createPath(partialAt, 0); // again, so its navigation's target is this spot
    }

    /**
     * Whether the mob can get to {@code d} from where it stands (null: can't tell right now),
     * planned by a stand-in so the mob's own navigation is never touched. Records the answer.
     */
    public static Boolean check(PathfinderMob mob, UUID key, Destination d) {
        List<BlockPos> spots = spots(mob, d);
        if (spots == null) return null;
        boolean ok = reaches(planner(mob), spots);
        record(mob, key, d, ok);
        return ok;
    }

    /** The destination's spots, nearest the mob first; null when no answer can be had (mid-air, out of range). */
    private static List<BlockPos> spots(PathfinderMob mob, Destination d) {
        if (!canPlan(mob)) return null;
        double range = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (mob.distanceToSqr(d.key().getX() + 0.5, d.key().getY(), d.key().getZ() + 0.5) > range * range) return null;
        List<BlockPos> spots = new ArrayList<>(d.spots());
        spots.sort(Comparator.comparingDouble(c -> mob.distanceToSqr(c.getX() + 0.5, c.getY(), c.getZ() + 0.5)));
        return spots;
    }

    private static boolean reaches(PathfinderMob planner, List<BlockPos> spots) {
        for (BlockPos c : spots) {
            Path p = planner.getNavigation().createPath(c, 0);
            if (p != null && p.canReach()) return true;
        }
        return false;
    }

    /** Re-checks a destination if the last answer is stale. */
    public static void refresh(PathfinderMob mob, Destination d) {
        refresh(mob, mob.getUUID(), d);
    }

    public static void refresh(PathfinderMob mob, UUID key, Destination d) {
        if (!canPlan(mob)) return;
        Known k = known(key, d.key());
        if (k == null || mob.level().getGameTime() - k.at() > FRESH_TICKS) check(mob, key, d);
    }

    /** Whose reach answers stand in for a settlement's villagers that have no loaded body. */
    public static UUID hallKey(UUID settlement) {
        return UUID.nameUUIDFromBytes(("concord:hall:" + settlement).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The recorded answer, if any: true/false, or null when unknown or stale. */
    public static Boolean answer(UUID key, BlockPos target, long now) {
        Known k = known(key, target);
        return k == null || now - k.at() > FRESH_TICKS * 2 ? null : k.reachable();
    }

    /**
     * A villager that's never added to the world, standing at {@code x, y, z} (the Town Hall's
     * working space), used only to plan paths. Its range covers a whole settlement.
     */
    public static PathfinderMob fromHall(ServerLevel level, double x, double y, double z) {
        return probe(level, x, y, z);
    }

    /** A stand-in villager (never added to the world) at x, y, z, for planning paths from there. */
    public static PathfinderMob probe(ServerLevel level, double x, double y, double z) {
        dev.concord.entity.ConcordVillager probe = dev.concord.ConcordRegistry.VILLAGER.get().create(level);
        if (probe == null) return null;
        var range = probe.getAttribute(Attributes.FOLLOW_RANGE);
        if (range != null) {
            // The pathfinder's node budget was sized from the default range when the mob was made; scale it up to match.
            probe.getNavigation().setMaxVisitedNodesMultiplier((float) (PROBE_RANGE / range.getBaseValue()));
            range.setBaseValue(PROBE_RANGE);
        }
        probe.setPos(x, y, z);
        probe.setOnGround(true); // ground navigation won't plan for a mob in the air
        return probe;
    }

    private static final double PROBE_RANGE = 128;

    /** One stand-in per level that plans on behalf of villagers in the world. */
    private static final Map<ServerLevel, PathfinderMob> PLANNERS = new java.util.WeakHashMap<>();

    /**
     * Who checks reach for mob: for a villager in the world, the level's stand-in moved to its feet.
     * Checking with the villager's own navigation went wrong: vanilla's createPath sets the target
     * its navigation re-plans towards whenever a block changes near its path (crops growing along a
     * farm walk), and hands back the path it's already following when asked for that target again.
     * The stand-in has its own navigation and the probe's larger range and node budget.
     */
    private static PathfinderMob planner(PathfinderMob mob) {
        if (!(mob.level() instanceof ServerLevel sl) || sl.getEntity(mob.getUUID()) != mob) return mob; // a stand-in already
        PathfinderMob p = PLANNERS.computeIfAbsent(sl, l -> probe(l, mob.getX(), mob.getY(), mob.getZ()));
        if (p == null) return mob;
        p.setPos(mob.getX(), mob.getY(), mob.getZ());
        p.setOnGround(true);
        return p;
    }

    /** False only if this villager's body was recently found unable to get there; unknown counts as reachable. */
    public static boolean reachable(UUID body, BlockPos key, long now) {
        Known k = known(body, key);
        return k == null || k.reachable() || now - k.at() > FRESH_TICKS * 2;
    }

    public static void forget(Collection<UUID> bodies) {
        bodies.forEach(REACH::remove);
    }

    private static Known known(UUID body, BlockPos key) {
        Map<BlockPos, Known> m = REACH.get(body);
        return m == null ? null : m.get(key);
    }

    /** Writes down that a destination can't be reached, as found some other way (the building it's in can't be). */
    public static void cutOff(PathfinderMob mob, UUID key, Destination d) {
        record(mob, key, d, false);
    }

    private static void record(PathfinderMob mob, UUID key, Destination d, boolean ok) {
        Known before = REACH.computeIfAbsent(key, u -> new HashMap<>())
                .put(d.key(), new Known(ok, mob.level().getGameTime()));
        if ((before == null ? !ok : before.reachable() != ok) && mob.level() instanceof ServerLevel sl) {
            String who = key.equals(mob.getUUID()) ? mob.getName().getString() : "Town Hall";
            DebugLog.log(sl.getServer(), "reach", who + (ok ? " can reach " : " can't reach ")
                    + d.key().toShortString());
        }
    }
}
