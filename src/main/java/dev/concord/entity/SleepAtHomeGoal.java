package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Homes;
import dev.concord.settlement.Sleep;
import dev.concord.debug.DebugLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;
import java.util.UUID;

/**
 * Resting: at night off shift, or a nap by day while too tired and with nothing on (Sleep). A
 * housed villager walks to their own bed and sleeps in it; an unhoused one (no bed from Homes)
 * lies down where they are (sleeping rough, which rests them more slowly).
 * <p>
 * Walks to floor beside the bed inside its structure's working space, never the bed itself, and
 * only along a complete path ({@link Access}); a path "to the bed" could end outside, behind the
 * wall it's against. Whether the bed can be reached at all is the Town Hall's check (Homes); the
 * villager just paths there from where they stand. With no complete path they try again in a
 * while and it's logged as a fault: a body that can't get to the Town Hall is stranded and
 * doesn't come this far.
 */
public class SleepAtHomeGoal extends Goal implements Described {
    /** From the middle of either half: covers beside it, diagonally, and one block lower (a top bunk). */
    private static final double SLEEP_REACH = 1.9; // beside+below is 1.8; through a wall from outside is over 2
    /** How often whether they should rest is looked at again (it reads their timetable). */
    private static final int CHECK_TICKS = 20;
    private final ConcordVillager villager;
    private Homes.Bed home;
    private BlockPos bed;
    /** Sleeping rough: lying down where they are, no bed. */
    private boolean rough;
    private int checkIn, repath, giveUpUntil;
    private static final int GIVE_UP_TICKS = 200;
    private boolean wants;

    public SleepAtHomeGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public String describe() {
        if (rough) return "sleeping rough";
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
        if (!(st.getBlock() instanceof BedBlock)) return false;
        if (!st.getValue(BedBlock.OCCUPIED) || villager.isSleeping()) return true;
        // Marked occupied: someone else asleep in it doesn't count as free. But a sleeper whose body
        // went without getting up (a reset, a removed villager) leaves the mark behind for good, so
        // with nobody actually in it the mark is taken off.
        boolean someone = !villager.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                new net.minecraft.world.phys.AABB(pos).inflate(2), e -> e.getSleepingPos().filter(pos::equals).isPresent()).isEmpty();
        if (!someone) villager.level().setBlock(pos, st.setValue(BedBlock.OCCUPIED, false), 3);
        return !someone;
    }

    /** Whether they should be resting: looked at every CHECK_TICKS, as it reads their timetable. */
    private boolean wantsRest() {
        if (--checkIn > 0) return wants;
        checkIn = CHECK_TICKS;
        wants = false;
        if (!(villager.level() instanceof ServerLevel sl)) return false;
        ConcordData data = ConcordData.get(sl.getServer());
        VillagerRecord v = villager.recordId().flatMap(data::villager).orElse(null);
        wants = v != null && !dev.concord.settlement.Stranded.is(v.id()) && Sleep.wantsRest(sl, data, v);
        return wants;
    }

    @Override
    public boolean canUse() {
        if (villager.tickCount < giveUpUntil || !wantsRest()) return false;
        home = home();
        rough = home == null; // unhoused: no bed of their own
        if (rough) return villager.onGround();
        bed = home.head();
        return usable(bed);
    }

    @Override
    public boolean canContinueToUse() {
        if (!wantsRest()) return false;
        return rough ? home() == null : usable(bed) && home.equals(home());
    }

    @Override
    public void start() {
        repath = 0;
        if (rough) lieDown();
    }

    private void lieDown() {
        villager.getNavigation().stop();
        villager.setPose(Pose.SLEEPING);
    }

    @Override
    public void tick() {
        if (rough) {
            villager.getNavigation().stop();
            return;
        }
        if (villager.isSleeping()) return;
        double d = Double.MAX_VALUE;
        for (BlockPos half : home.access().blocks()) {
            d = Math.min(d, villager.distanceToSqr(half.getX() + 0.5, half.getY() + 0.5, half.getZ() + 0.5));
        }
        if (d < SLEEP_REACH * SLEEP_REACH) {
            villager.getNavigation().stop();
            villager.startSleeping(bed);
        } else if (--repath <= 0 && Access.canPlan(villager) && Access.spare(villager)) {
            repath = 20;
            Path path = Access.path(villager, home.access());
            if (path == null) {
                giveUpUntil = villager.tickCount + GIVE_UP_TICKS;
                villager.getNavigation().stop();
                if (villager.level() instanceof ServerLevel sl) {
                    // The Town Hall can reach this bed (or it wouldn't be theirs), and a body that can't
                    // reach the Town Hall is stranded and never gets here: so this shouldn't happen.
                    String what = villager.getName().getString() + " found no path to their bed at " + bed.toShortString()
                            + " from " + villager.blockPosition().toShortString() + ", though the Town Hall has one; trying again in "
                            + GIVE_UP_TICKS / 20 + " s";
                    DebugLog.log(sl.getServer(), "sleep", what);
                    dev.concord.Concord.LOGGER.warn(what);
                }
            } else {
                dev.concord.settlement.Access.go(villager, path, 0.6);
            }
        }
    }

    @Override
    public void stop() {
        if (villager.isSleeping()) villager.stopSleeping();
        if (villager.hasPose(Pose.SLEEPING)) villager.setPose(Pose.STANDING);
        rough = false;
        villager.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }
}
