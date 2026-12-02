package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.MinerWork;
import dev.concord.settlement.Stranded;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;
import java.util.Optional;

/**
 * A miner at work, on foot: walks to the mine and goes down (out of sight while digging), then
 * hauls what comes up. The steps are MinerWork's, shared with miners who have no body (Unseen);
 * this only walks, and hides the body while it's underground.
 */
public class MineWorkGoal extends Goal implements Described {
    private static final double REACH = 2.5;
    private static final int WALK_LIMIT = 400;

    private final ConcordVillager villager;
    private final MinerWork work = new MinerWork();
    private int walking;

    public MineWorkGoal(ConcordVillager villager) {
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
        return work.describe();
    }

    @Override
    public boolean canContinueToUse() {
        return work.target() != null && !villager.isSleeping();
    }

    @Override
    public void start() {
        walking = 0;
    }

    @Override
    public void stop() {
        ctx().ifPresent(c -> work.stop(c.v()));
        villager.getNavigation().stop();
        surface();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private void surface() {
        if (villager.isInvisible()) villager.setInvisible(false);
    }

    private boolean near(Access.Destination d) {
        double best = Double.MAX_VALUE;
        for (BlockPos b : d.blocks()) best = Math.min(best, villager.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
        return best < REACH * REACH;
    }

    @Override
    public void tick() {
        Ctx c = ctx().orElse(null);
        Access.Destination target = work.target();
        if (c == null || target == null) {
            surface();
            return;
        }
        if (!near(target)) {
            surface();
            BlockPos look = target.blocks().get(target.blocks().size() - 1);
            villager.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
            if (++walking > WALK_LIMIT) {
                giveUp(c);
            } else if (villager.getNavigation().isDone() && Access.canPlan(villager)) {
                Path p = Access.path(villager, target);
                if (p == null) giveUp(c);
                else villager.getNavigation().moveTo(p, 0.6);
            }
            return;
        }
        villager.getNavigation().stop();
        boolean digging = work.arrive(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition(), 1) > 0;
        if (digging && work.down()) {
            if (!villager.isInvisible()) villager.setInvisible(true);
            return;
        }
        surface();
        walking = 0;
    }

    private void giveUp(Ctx c) {
        walking = 0;
        villager.getNavigation().stop();
        surface();
        work.giveUp(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition());
    }
}
