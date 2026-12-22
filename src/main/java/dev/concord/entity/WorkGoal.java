package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Rooms;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.Stranded;
import dev.concord.settlement.Walking;
import dev.concord.settlement.WorkPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;
import java.util.Optional;

/**
 * A villager at work on foot, whatever their job: walks to each place their plan (WorkPlan: farm,
 * mine, workshop, or only carrying in a load) picks and does what's done there. The steps are the
 * plan's, shared with villagers who have no body (Unseen); this only walks, and hides the body while
 * the plan has it out of sight (down a mine). A stranded body doesn't walk: its work is done as if
 * it had none. Hauling walks teach how long real walks take (Walking).
 */
public class WorkGoal extends Goal implements Described {
    /**
     * Give up on a walk that gets no closer for this long: a walk across the settlement can take longer
     * than this (it gave up halfway once, back from the Town Hall after the meal hour), one stuck can't.
     */
    private static final int WALK_LIMIT = 400;
    /**
     * Ticks between plans of one walk: a path that ran out short of the target is planned again a
     * second on, not every tick (a search can spend a whole node budget).
     */
    private static final int REPLAN = 20;

    /** A customer's right up at the counter. */
    private static final double AT_COUNTER = 1.3;

    private final ConcordVillager villager;
    private WorkPlan plan;
    /** With no plan to follow, when to look again. */
    private long idleUntil;
    private int walking;
    /** The closest this walk has come to its target (blocks). */
    private double closest = Double.MAX_VALUE;
    /** Ticks since this walk was last planned (REPLAN or more: plan now). */
    private int sincePlan = REPLAN;
    /** The haul walk under way: when it started (-1: none) and its planned length. */
    private int walkStart = -1;
    private double walkBlocks;

    public WorkGoal(ConcordVillager villager) {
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
        long now = c.level().getGameTime();
        if (now < idleUntil || plan != null && plan.resting(c.level())) return false;
        plan = WorkPlan.follow(plan, c.level(), c.data(), c.v(), villager);
        if (plan == null) {
            idleUntil = now + WorkPlan.REST_TICKS;
            return false;
        }
        if (plan.choose(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition())) return true;
        plan.rest(c.level());
        return false;
    }

    @Override
    public String describe() {
        return plan != null && villager.level() instanceof ServerLevel level ? plan.describe(level) : "work";
    }

    @Override
    public boolean canContinueToUse() {
        if (plan == null || plan.target() == null || villager.isSleeping()) return false;
        if (plan.hauling()) return true; // a haul once begun runs to its end
        if (plan.shopping()) return ctx().map(c -> !Stranded.is(c.v().id()) && Shifts.workingAt(c.level(), c.v()) == null).orElse(false);
        return ctx().map(c -> !Stranded.is(c.v().id()) && plan.onShiftAt(c.level(), c.v()) != null).orElse(false);
    }

    @Override
    public void start() {
        walking = 0;
        closest = Double.MAX_VALUE;
        sincePlan = REPLAN;
        walkStart = -1;
    }

    @Override
    public void stop() {
        if (plan != null) ctx().ifPresent(c -> plan.stop(c.v()));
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

    /** Within reach of the target's blocks, or standing on one of its spots (where a plan sends them is there). */
    private boolean near(Access.Destination d) {
        double best = Double.MAX_VALUE;
        for (BlockPos b : d.blocks()) best = Math.min(best, villager.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
        double reach = plan.shopping() ? AT_COUNTER : plan.reach();
        if (best < reach * reach) return true;
        return villager.getNavigation().isDone() && d.spots().contains(villager.blockPosition());
    }

    @Override
    public void tick() {
        Ctx c = ctx().orElse(null);
        Access.Destination target = plan == null ? null : plan.target();
        if (c == null || target == null) {
            surface();
            return;
        }
        BlockPos look = target.blocks().get(target.blocks().size() - 1);
        villager.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
        plan.keep(c.level(), c.v());
        if (!near(target) && !Rooms.inPlace(c.level(), Shifts.workingAt(c.level(), c.v()), target, villager.blockPosition())) {
            surface();
            sincePlan++;
            double far = Math.sqrt(villager.distanceToSqr(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5));
            if (far < closest - 1) { // a block closer: it's getting somewhere
                closest = far;
                walking = 0;
            }
            if (++walking > WALK_LIMIT) {
                giveUp(c);
            } else if (villager.getNavigation().isDone() && sincePlan >= REPLAN && Access.canPlan(villager) && Access.spare(villager)) {
                sincePlan = 0;
                Path p = Access.path(villager, target);
                if (p == null) {
                    giveUp(c);
                } else {
                    dev.concord.settlement.Access.go(villager, p, 0.6);
                    if (plan.hauling() && walkStart < 0) {
                        walkStart = villager.tickCount;
                        walkBlocks = Walking.length(p);
                    }
                }
            }
            return;
        }
        villager.getNavigation().stop();
        if (plan.hauling() && walkStart >= 0) Walking.walked(c.level(), c.v(), walkBlocks, villager.tickCount - walkStart);
        walkStart = -1;
        if (plan.arrive(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition(), 1) > 0) {
            // Staying on: tending, digging (out of sight), turning a quern.
            if (plan.hidden()) {
                if (!villager.isInvisible()) villager.setInvisible(true);
            } else {
                surface();
            }
            return;
        }
        surface();
        walking = 0;
        closest = Double.MAX_VALUE;
        sincePlan = REPLAN;
    }

    private void giveUp(Ctx c) {
        walking = 0; // sincePlan runs on: the next target is planned a second after this one was, not next tick
        closest = Double.MAX_VALUE;
        walkStart = -1;
        villager.getNavigation().stop();
        surface();
        plan.giveUp(c.level(), c.data(), c.s(), c.v(), villager, villager.blockPosition());
    }
}
