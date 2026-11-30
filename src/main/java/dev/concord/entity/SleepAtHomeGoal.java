package dev.concord.entity;

import dev.concord.settlement.Access;
import dev.concord.settlement.Homes;
import dev.concord.debug.DebugLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;
import java.util.UUID;

/**
 * At night, walk to your own bed and sleep in it; get up in the morning.
 * <p>
 * Walks to floor beside the bed inside its structure's working space, never the bed itself, and
 * only along a complete path ({@link Access}); a path "to the bed" could end outside, behind the
 * wall it's against. With no complete path the villager gives up for a while, and Homes may give
 * the bed to someone who can reach it.
 */
public class SleepAtHomeGoal extends Goal implements Described {
    /** From the middle of either half: covers beside it, diagonally, and one block lower (a top bunk). */
    private static final double SLEEP_REACH = 1.9; // beside+below is 1.8; through a wall from outside is over 2
    private final ConcordVillager villager;
    private Homes.Bed home;
    private BlockPos bed;
    private static final int GIVE_UP_TICKS = 200;
    private int repath;
    private int giveUpUntil;

    public SleepAtHomeGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public String describe() {
        if (bed == null) return "sleep";
        return (villager.isSleeping() ? "asleep at " : "going to bed at ") + bed.toShortString();
    }

    private Homes.Bed home() {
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
        if (villager.recordId().map(dev.concord.settlement.Stranded::is).orElse(false)) return false;
        if (onShift()) return false;
        home = home();
        bed = home == null ? null : home.head();
        return usable(bed);
    }

    @Override
    public boolean canContinueToUse() {
        return villager.level().isNight() && !onShift() && usable(bed) && home.equals(home());
    }

    /** Working a late shift: no bed yet. */
    private boolean onShift() {
        if (!(villager.level() instanceof ServerLevel sl)) return false;
        return villager.recordId().flatMap(id -> dev.concord.data.ConcordData.get(sl.getServer()).villager(id))
                .map(v -> dev.concord.settlement.Shifts.workingAt(sl, v) != null).orElse(false);
    }

    @Override
    public void start() {
        repath = 0;
    }

    @Override
    public void tick() {
        if (villager.isSleeping()) return;
        double d = Double.MAX_VALUE;
        for (BlockPos half : home.access().blocks()) {
            d = Math.min(d, villager.distanceToSqr(half.getX() + 0.5, half.getY() + 0.5, half.getZ() + 0.5));
        }
        if (d < SLEEP_REACH * SLEEP_REACH) {
            villager.getNavigation().stop();
            villager.startSleeping(bed);
        } else if (--repath <= 0 && Access.canPlan(villager)) {
            repath = 20;
            Path path = Access.path(villager, home.access());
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
