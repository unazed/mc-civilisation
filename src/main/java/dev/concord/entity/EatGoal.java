package dev.concord.entity;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Economy;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.Stranded;
import dev.concord.settlement.Walking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

/**
 * At each of their sittings (on waking, the meal hour, after work) a villager walks to the Town
 * Hall and eats there; at the meal hour they stay until it's over. The meal itself is the
 * economy's sitting; this is the walk and the time it takes. Their walks teach how long real walks
 * take (Walking). With the daylight cycle off, sittings run on a timer and nobody walks to them.
 */
public class EatGoal extends Goal implements Described {
    /** Give up on a walk to the Hall that takes longer than this. */
    private static final int WALK_LIMIT = 1200;
    private static final double REACH = 2.0;

    private final ConcordVillager villager;
    private Access.Destination hall;
    /** The sitting being gone to (the clock's hour index), and the last one eaten at. */
    private long slot = -1, ate = Long.MIN_VALUE;
    /** Whether this sitting is the meal hour (they stay till it ends). */
    private boolean meal;
    private int walking, eating, walkStart = -1;
    /** Ticks since the walk was last planned: planned again a second on, not every tick (WorkGoal's REPLAN). */
    private int sincePlan = 20;
    private double walkBlocks;

    public EatGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Optional<ServerLevel> server() {
        return villager.level() instanceof ServerLevel sl ? Optional.of(sl) : Optional.empty();
    }

    private static long hourIndex(ServerLevel level) {
        return Math.floorDiv(level.getDayTime(), 1000L);
    }

    @Override
    public boolean canUse() {
        ServerLevel level = server().orElse(null);
        if (level == null || villager.isSleeping() || !level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) return false;
        long idx = hourIndex(level);
        if (idx == ate) return false;
        ConcordData data = ConcordData.get(level.getServer());
        VillagerRecord v = villager.recordId().flatMap(data::villager).orElse(null);
        if (v == null || Stranded.is(v.id())) return false;
        int hour = Shifts.hour(level);
        List<Integer> slots = Economy.slots(data, v);
        if (!slots.contains(hour)) return false;
        Settlement s = data.settlement(v.settlementId()).orElse(null);
        BlockPos stand = s == null ? null : Walking.hallSpot(level, data, s);
        if (stand == null) return false;
        hall = new Access.Destination(s.townHall(), List.of(s.townHall()), List.of(stand));
        slot = idx;
        meal = hour == Math.floorMod(Shifts.of(data, v).meal(), 24);
        return true;
    }

    @Override
    public void start() {
        walking = 0;
        sincePlan = 20;
        eating = 0;
        walkStart = -1;
    }

    @Override
    public boolean canContinueToUse() {
        ServerLevel level = server().orElse(null);
        if (level == null || hall == null) return false;
        if (ate != slot) return walking <= WALK_LIMIT;
        return meal && hourIndex(level) == slot; // the meal hour: stay at the Hall till it ends
    }

    @Override
    public void stop() {
        villager.getNavigation().stop();
        if (ate != slot) ate = slot; // gave up or was interrupted: don't keep trying this sitting
        hall = null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        ServerLevel level = server().orElse(null);
        if (level == null || hall == null) return;
        BlockPos look = hall.key();
        villager.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
        if (ate == slot) return; // lingering at the meal hour
        if (!near()) {
            walking++;
            sincePlan++;
            if (villager.getNavigation().isDone() && sincePlan >= 20 && Access.canPlan(villager) && Access.spare(villager)) {
                sincePlan = 0;
                Path p = Access.path(villager, hall);
                if (p == null) {
                    ate = slot; // can't get there: skip this sitting's walk
                    return;
                }
                dev.concord.settlement.Access.go(villager, p, 0.6);
                if (walkStart < 0) {
                    walkStart = villager.tickCount;
                    walkBlocks = Walking.length(p);
                }
            }
            return;
        }
        villager.getNavigation().stop();
        if (walkStart >= 0) {
            ConcordData data = ConcordData.get(level.getServer());
            villager.recordId().flatMap(data::villager).ifPresent(v -> Walking.walked(level, v, walkBlocks, villager.tickCount - walkStart));
            walkStart = -1;
        }
        if (++eating >= ConcordConfig.EAT_TICKS.get()) {
            ate = slot;
            villager.swing(InteractionHand.MAIN_HAND);
        }
    }

    private boolean near() {
        BlockPos s = hall.spots().get(0);
        return villager.distanceToSqr(s.getX() + 0.5, s.getY(), s.getZ() + 0.5) < REACH * REACH;
    }

    @Override
    public String describe() {
        if (hall == null) return "eating";
        return ate == slot ? "at the Town Hall for the meal hour" : eating > 0 ? "eating at the Town Hall" : "walking to the Town Hall to eat";
    }
}
