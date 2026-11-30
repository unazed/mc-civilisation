package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Techs;

/**
 * Hunger building up: brought up to date every pass (the game's is every 100 ticks) from the
 * time since the last update, split into farm, study and free time by how much farm and study
 * work the villager logged meanwhile. A gap over FROZEN ticks (their Town Hall wasn't loaded:
 * time stood still) or a first look only starts the count.
 */
public final class HungerModule {
    public static final long FROZEN = 2000;

    private HungerModule() {
    }

    /** farm and study: the villager's total farm and study ticks worked so far. */
    public static void accrue(HungerState v, long now, long farm, long study, Hunger.Params p, Probe probe,
                              String settlement, String villager) {
        long updated0 = v.updated(), farmMark0 = v.farmMark(), studyMark0 = v.studyMark();
        double hunger0 = v.hunger(), accrued0 = v.accrued();
        if (updated0 >= 0 && now - updated0 <= FROZEN && now > updated0) {
            long elapsed = now - updated0;
            long df = Math.max(0, Math.min(elapsed, farm - farmMark0));
            long ds = Math.max(0, Math.min(elapsed - df, study - studyMark0));
            long free = elapsed - df - ds;
            double more = Hunger.amount(df / 1000.0, ds / 1000.0, free / 1000.0,
                    Techs.skill(farm).multiplier, Techs.skill(study).multiplier, p);
            v.setHunger(Hunger.bound(hunger0 + more, p));
            v.setAccrued(Math.min(p.cap(), accrued0 + more));
        }
        v.mark(now, farm, study);
        if (probe.enabled()) {
            probe.emit(new Trace.HungerStep(now, settlement, villager, updated0, farm, farmMark0, study, studyMark0, hunger0,
                    accrued0, v.hunger(), v.accrued()));
        }
    }
}
