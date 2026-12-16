package dev.concord.settlement;

import dev.concord.sim.Professions;

import java.util.List;

/**
 * A herder's part of the work (WorkPlan has the rest), at a pen (Pens): once its trough is under a
 * day of what its animals eat they fill it from the stockpiles the pen draws from, an armful at a
 * time, up to two days; the rest of their shift they tend the herd. Everything's done from beside
 * the pen's block.
 */
public final class HerderWork extends WorkPlan {
    /** A while with the herd, before a breather. */
    private static final double TEND_TICKS = 600;

    private final List<Duty> duties = List.of(
            HAUL,
            duty("filling", t -> !Pens.low(t.level(), t.data(), t.here()) ? null
                            : Pens.stocked(t.level(), t.data(), t.s(), t.here()) ? by(t) : blocked("no_fodder"),
                    pieces(t -> Pens.FILL_TICKS / skill(t), t -> {
                        if (!Pens.fill(t.level(), t.data(), t.s(), t.here())) return false;
                        t.hands().gesture();
                        return Pens.room(t.level(), t.data(), t.here());
                    })),
            duty("tending", this::by, stay(TEND_TICKS, t -> !Pens.low(t.level(), t.data(), t.here()), (t, ticks) -> { })));

    @Override
    public Professions.Profession profession() {
        return Professions.HERDER;
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    private Access.Destination by(Turn t) {
        return spot(t, t.here(), () -> Pens.destination(t.level(), t.here()));
    }

    private static double skill(Turn t) {
        return t.skill(Professions.HERDER.work());
    }
}
