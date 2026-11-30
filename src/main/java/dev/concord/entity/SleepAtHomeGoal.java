package dev.concord.entity;

import dev.concord.settlement.Homes;
import dev.concord.debug.DebugLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * At night, walk to your own bed and sleep in it; get up in the morning.
 * <p>
 * Walks to a free floor cell beside the bed, never the bed itself: a bed isn't somewhere you can
 * stand, so a path "to the bed" ends wherever the pathfinder gets closest, which can be outside,
 * behind the wall the bed is against. Partial paths are ignored for the same reason; with no full
 * path the villager gives up for a while instead of hugging the wall.
 */
public class SleepAtHomeGoal extends Goal {
    private static final double SLEEP_REACH = 1.6;
    private final ConcordVillager villager;
    private BlockPos bed;
    private static final int GIVE_UP_TICKS = 200;
    private int repath;
    private int giveUpUntil;

    public SleepAtHomeGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    private BlockPos home() {
        UUID id = villager.recordId().orElse(null);
        return id == null ? null : Homes.homeOf(id);
    }

    private boolean usable(BlockPos pos) {
        if (pos == null) return false;
        BlockState st = villager.level().getBlockState(pos);
        // Someone else asleep in it doesn't count as free.
        return st.getBlock() instanceof BedBlock && (!st.getValue(BedBlock.OCCUPIED) || villager.isSleeping());
    }

    @Override
    public boolean canUse() {
        if (!villager.level().isNight() || villager.tickCount < giveUpUntil) return false;
        bed = home();
        return usable(bed);
    }

    @Override
    public boolean canContinueToUse() {
        return villager.level().isNight() && usable(bed) && bed.equals(home());
    }

    @Override
    public void start() {
        repath = 0;
    }

    @Override
    public void tick() {
        if (villager.isSleeping()) return;
        double d = villager.distanceToSqr(bed.getX() + 0.5, bed.getY() + 0.5, bed.getZ() + 0.5);
        if (d < SLEEP_REACH * SLEEP_REACH) {
            villager.getNavigation().stop();
            villager.startSleeping(bed);
        } else if (--repath <= 0) {
            repath = 20;
            Path path = pathBeside();
            if (path == null) {
                giveUpUntil = villager.tickCount + GIVE_UP_TICKS;
                villager.getNavigation().stop();
                if (villager.level() instanceof ServerLevel sl) {
                    DebugLog.log(sl.getServer(), "sleep", villager.getName().getString() + " can't reach their bed at "
                            + bed.toShortString() + ", trying again in " + GIVE_UP_TICKS / 20 + " s");
                }
            } else {
                villager.getNavigation().moveTo(path, 0.6);
            }
        }
    }

    /** A complete path to a standable cell next to either half of the bed, nearest first; null if there's none. */
    private Path pathBeside() {
        Level level = villager.level();
        BlockState st = level.getBlockState(bed);
        List<BlockPos> halves = new ArrayList<>(List.of(bed));
        if (st.getBlock() instanceof BedBlock) halves.add(bed.relative(BedBlock.getConnectedDirection(st)));
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos half : halves) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos c = half.relative(d);
                if (!halves.contains(c) && standable(level, c)) spots.add(c);
            }
        }
        spots.sort(Comparator.comparingDouble(c -> villager.distanceToSqr(c.getX() + 0.5, c.getY(), c.getZ() + 0.5)));
        for (BlockPos c : spots) {
            Path path = villager.getNavigation().createPath(c, 0);
            if (path != null && path.canReach()) return path;
        }
        return null;
    }

    private static boolean standable(Level level, BlockPos c) {
        return level.getBlockState(c).getCollisionShape(level, c).isEmpty()
                && level.getBlockState(c.above()).getCollisionShape(level, c.above()).isEmpty()
                && level.getBlockState(c.below()).isFaceSturdy(level, c.below(), Direction.UP);
    }

    @Override
    public void stop() {
        if (villager.isSleeping()) villager.stopSleeping();
        villager.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }
}
