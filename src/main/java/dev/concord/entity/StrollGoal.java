package dev.concord.entity;

import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;

/**
 * An idle villager's wander: vanilla's, made cheap. Its walk is to somewhere within ten blocks, but
 * vanilla plans it with the villager's whole reach (48 blocks, 1,920 nodes): a spot it can't get to
 * spends all of that, 20 ms and more, and with a hundred bodies idling the wanders alone were a third
 * of every slow tick (spark, 2026-12-11). So a wander is planned no further than it goes
 * ({@link ConcordVillager.Navigation#STROLL_RANGE}), and only one villager sets off on one in a tick:
 * the next waits for the tick after, which nobody sees.
 */
final class StrollGoal extends WaterAvoidingRandomStrollGoal {
    /** The tick a wander was last begun on (any villager's). */
    private static long begun = Long.MIN_VALUE;

    StrollGoal(ConcordVillager mob, double speed) {
        super(mob, speed);
    }

    @Override
    public boolean canUse() {
        return mob.level().getGameTime() != begun && dev.concord.settlement.Access.spare(mob) && super.canUse();
    }

    @Override
    public void start() {
        begun = mob.level().getGameTime();
        if (!(mob.getNavigation() instanceof ConcordVillager.Navigation nav)) {
            super.start();
            return;
        }
        nav.strolling = true;
        try {
            super.start();
        } finally {
            nav.strolling = false;
        }
    }
}
