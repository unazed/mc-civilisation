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
 * so a bed a villager can't reach doesn't count as their home.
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
     * A destination occupying {@code blocks}, usable from standable cells beside it that lie in
     * {@code working}; null if there are none (blocked in, or only reachable from outside the structure).
     */
    public static Destination destination(Level level, BlockPos key, List<BlockPos> blocks, Set<Long> working) {
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos b : blocks) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos c = b.relative(d);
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
     * A complete path to the nearest reachable spot of {@code d}, or null. Records the answer for
     * {@link #reachable}; a destination beyond the mob's follow range isn't judged either way.
     */
    public static Path path(PathfinderMob mob, Destination d) {
        double range = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (mob.distanceToSqr(d.key().getX() + 0.5, d.key().getY(), d.key().getZ() + 0.5) > range * range) return null;
        List<BlockPos> spots = new ArrayList<>(d.spots());
        spots.sort(Comparator.comparingDouble(c -> mob.distanceToSqr(c.getX() + 0.5, c.getY(), c.getZ() + 0.5)));
        Path found = null;
        for (BlockPos c : spots) {
            Path p = mob.getNavigation().createPath(c, 0);
            if (p != null && p.canReach()) {
                found = p;
                break;
            }
        }
        record(mob, d, found != null);
        return found;
    }

    /** Re-checks a destination if the last answer is stale. */
    public static void refresh(PathfinderMob mob, Destination d) {
        Known k = known(mob.getUUID(), d.key());
        if (k == null || mob.level().getGameTime() - k.at() > FRESH_TICKS) path(mob, d);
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

    private static void record(PathfinderMob mob, Destination d, boolean ok) {
        Known before = REACH.computeIfAbsent(mob.getUUID(), u -> new HashMap<>())
                .put(d.key(), new Known(ok, mob.level().getGameTime()));
        if ((before == null ? !ok : before.reachable() != ok) && mob.level() instanceof ServerLevel sl) {
            DebugLog.log(sl.getServer(), "reach", mob.getName().getString() + (ok ? " can reach " : " can't reach ")
                    + d.key().toShortString());
        }
    }
}
