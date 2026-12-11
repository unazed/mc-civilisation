package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Research;
import dev.concord.settlement.Stranded;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;
import java.util.Optional;

/**
 * By day, a scholar walks to their Study Desk and stays there, looking at it. The research
 * itself doesn't depend on it (villagers without a body research too); this is what it looks like.
 */
public class StudyGoal extends Goal implements Described {
    private static final double REACH = 1.9;
    private static final int RETRY_TICKS = 200;

    private final ConcordVillager villager;
    private Access.Destination desk;
    private int retryAt;
    private int checkedAt;
    /** When the walk to the desk was last planned (tick count): planned again a second on, not every tick. */
    private int plannedAt = Integer.MIN_VALUE / 2;

    public StudyGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Optional<VillagerRecord> record(ServerLevel level) {
        return villager.recordId().flatMap(id -> ConcordData.get(level.getServer()).villager(id));
    }

    private Access.Destination findDesk() {
        if (!(villager.level() instanceof ServerLevel level) || villager.isSleeping()) return null;
        Optional<VillagerRecord> v = record(level);
        if (v.isEmpty() || Stranded.is(v.get().id())) return null;
        BlockPos w = dev.concord.settlement.Shifts.workingAt(level, v.get());
        if (w == null || !Research.isDesk(level, w)) return null;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.settlement(v.get().settlementId());
        return s.map(st -> Research.deskDestination(level, data, st, w)).orElse(null);
    }

    @Override
    public String describe() {
        return desk == null ? "study" : "study at " + desk.key().toShortString();
    }

    @Override
    public boolean canUse() {
        if (villager.tickCount < retryAt) return false;
        desk = findDesk();
        if (desk == null) retryAt = villager.tickCount + RETRY_TICKS;
        return desk != null;
    }

    @Override
    public boolean canContinueToUse() {
        if (desk == null) return false;
        // Still day, still their desk? (Not tickCount % 40: goals are only checked every other
        // tick, so that could never come up and they'd study on after being moved to another job.)
        if (villager.tickCount - checkedAt >= 40) {
            checkedAt = villager.tickCount;
            desk = findDesk();
        }
        return desk != null;
    }

    @Override
    public void stop() {
        desk = null;
        villager.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (desk == null) return;
        BlockPos d = desk.key();
        villager.getLookControl().setLookAt(d.getX() + 0.5, d.getY() + 1.0, d.getZ() + 0.5);
        if (villager.distanceToSqr(d.getX() + 0.5, d.getY() + 0.5, d.getZ() + 0.5) < REACH * REACH) {
            villager.getNavigation().stop();
            return;
        }
        if (villager.getNavigation().isDone() && villager.tickCount - plannedAt >= 20 && Access.canPlan(villager) && Access.spare(villager)) {
            plannedAt = villager.tickCount;
            Path p = Access.path(villager, desk);
            if (p == null) {
                retryAt = villager.tickCount + RETRY_TICKS;
                desk = null;
            } else {
                dev.concord.settlement.Access.go(villager, p, 0.6);
            }
        }
    }
}
