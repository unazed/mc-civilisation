package dev.concord.sim;

/**
 * A villager's work without a body, a pass at a time: the pass's time is spent walking to each
 * place their plan picks and at it, as on foot. A walk longer than what's left of a pass carries on
 * into the next; time at a place is given in pieces, so a quern turns and hands fill as on foot; a
 * step at a place that isn't stayed at takes a tick. Pure: the plan and the walks are the game's
 * (settlement/Unseen). One per villager: it remembers the walk under way.
 */
public final class Pass {
    /** Most steps in one pass (a guard: every step uses time, or stops). */
    public static final int STEPS = 64;
    /** Time at a place is given in pieces this long (ticks). */
    public static final double PIECE = 20;

    /** What the pass drives. */
    public interface Plan {
        /** Whether a place to go is picked. */
        boolean going();

        /** Picks the next place; false: nothing to do now, and the pass is spent. */
        boolean choose();

        /** Each step, while a place is picked (claims kept up). */
        default void each() {
        }

        /** Ticks the walk to the place picked takes (0: there already), or NaN when it can't be made. */
        double walk();

        /** The walk can't be made: the plan picks something else (or nothing). */
        void giveUp();

        /** The walk's over: they're at the place. */
        void reached();

        /** At the place with up to ticks of time: the ticks used staying on, or 0 when the visit's done. */
        double arrive(double ticks);
    }

    /** Walking ticks left of the walk under way; NaN: none measured yet. */
    private double walkLeft = Double.NaN;

    /** What's under way is dropped: the next step measures its walk afresh. */
    public void reset() {
        walkLeft = Double.NaN;
    }

    /** Whether they're on the way somewhere. */
    public boolean walking() {
        return walkLeft > 0;
    }

    /** Spends ticks of time on the plan. */
    public void run(Plan plan, double ticks) {
        for (int i = 0; i < STEPS && ticks > 0; i++) {
            if (!plan.going()) {
                if (!plan.choose()) return; // nothing to do, or a breather: this pass is spent
                walkLeft = Double.NaN;
            }
            plan.each();
            if (Double.isNaN(walkLeft)) {
                double walk = plan.walk();
                if (Double.isNaN(walk)) {
                    plan.giveUp();
                    continue;
                }
                walkLeft = Math.max(0, walk);
                if (walkLeft == 0) plan.reached();
            }
            if (walkLeft > 0) {
                double step = Math.min(ticks, walkLeft);
                walkLeft -= step;
                ticks -= step;
                if (walkLeft > 0) return; // still on the way
                plan.reached();
                if (ticks <= 0) return; // got there just as the pass ran out: the work's the next pass's
            }
            double used = plan.arrive(Math.min(ticks, PIECE));
            if (used > 0) {
                ticks -= used; // staying on
            } else {
                ticks -= 1; // a step at a place takes a tick, as on foot
                walkLeft = Double.NaN;
            }
        }
    }
}
