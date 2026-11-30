package dev.concord.entity;

import dev.concord.settlement.Homes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;
import java.util.UUID;

/** At night, walk to your own bed and sleep in it; get up in the morning. */
public class SleepAtHomeGoal extends Goal {
    private static final double SLEEP_REACH = 1.6;
    private final ConcordVillager villager;
    private BlockPos bed;
    private int repath;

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
        if (!villager.level().isNight()) return false;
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
            villager.getNavigation().moveTo(bed.getX() + 0.5, bed.getY(), bed.getZ() + 0.5, 0.6);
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
