package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.FarmerWork;
import dev.concord.settlement.Stranded;
import dev.concord.settlement.Walking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;
import java.util.Optional;

/**
 * A farmer at work, on foot: walks to each place FarmerWork picks and does what's done there. The
 * steps themselves are FarmerWork's, shared with farmers who have no body (Unseen); this only
 * walks. A stranded body doesn't walk: its work is done as if it had none. Their hauling walks
 * teach how long real walks take (Walking).
 */
public class FarmWorkGoal extends Goal implements Described {
    private static final double REACH = 1.9, HAUL_REACH = 2.5;
    /** Give up on a walk that takes longer than this. */
    private static final int WALK_LIMIT = 400;

    private final ConcordVillager villager;
    private final FarmerWork work = new FarmerWork();
    private int walking;
    /** The haul walk under way: when it started (-1: none) and its planned length. */
    private int walkStart = -1;
    private double walkBlocks;

    public FarmWorkGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private record Ctx(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
    }

    private Optional<Ctx> ctx() {
        if (!(villager.level() instanceof ServerLevel level)) return Optional.empty();
        ConcordData data = ConcordData.get(level.getServer());
        VillagerRecord v = villager.recordId().flatMap(data::villager).orElse(null);
        Settlement s = v == null ? null : data.settlement(v.settlementId()).orElse(null);
        return s == null ? Optional.empty() : Optional.of(new Ctx(level, data, s, v));
    }

    @Override
    public boolean canUse() {
        if (villager.isSleeping()) return false;
        Ctx c = ctx().orElse(null);
        if (c == null || Stranded.is(c.v().id())) return false;
        if (work.resting(c.level())) return false;
        if (work.choose(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition())) return true;
        work.rest(c.level());
        return false;
    }

    @Override
    public String describe() {
        return villager.level() instanceof ServerLevel level ? work.describe(level) : "farm work";
    }

    @Override
    public boolean canContinueToUse() {
        if (work.target() == null || villager.isSleeping()) return false;
        if (work.phase() == FarmerWork.Phase.HAUL) return true; // a haul once begun runs to its end
        return ctx().map(c -> !Stranded.is(c.v().id()) && FarmerWork.onShiftAt(c.level(), c.v()) != null).orElse(false);
    }

    @Override
    public void start() {
        walking = 0;
        walkStart = -1;
    }

    @Override
    public void stop() {
        ctx().ifPresent(c -> work.stop(c.v()));
        villager.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean near(Access.Destination d) {
        double best = Double.MAX_VALUE;
        for (BlockPos b : d.blocks()) best = Math.min(best, villager.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
        double reach = work.phase() == FarmerWork.Phase.HAUL ? HAUL_REACH : REACH;
        return best < reach * reach;
    }

    @Override
    public void tick() {
        Ctx c = ctx().orElse(null);
        Access.Destination target = work.target();
        if (c == null || target == null) return;
        BlockPos look = target.blocks().get(target.blocks().size() - 1);
        villager.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
        if (!near(target)) {
            if (++walking > WALK_LIMIT) {
                giveUp(c);
            } else if (villager.getNavigation().isDone() && Access.canPlan(villager)) {
                Path p = Access.path(villager, target);
                if (p == null) {
                    giveUp(c);
                } else {
                    villager.getNavigation().moveTo(p, 0.6);
                    if (work.phase() == FarmerWork.Phase.HAUL && walkStart < 0) {
                        walkStart = villager.tickCount;
                        walkBlocks = Walking.length(p);
                    }
                }
            }
            return;
        }
        villager.getNavigation().stop();
        if (work.phase() == FarmerWork.Phase.HAUL && walkStart >= 0) {
            Walking.walked(c.level(), c.v(), walkBlocks, villager.tickCount - walkStart);
        }
        walkStart = -1;
        if (work.arrive(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition(), 1) > 0) return; // tending: stays
        walking = 0;
    }

    private void giveUp(Ctx c) {
        walking = 0;
        walkStart = -1;
        villager.getNavigation().stop();
        work.giveUp(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition());
    }
}
