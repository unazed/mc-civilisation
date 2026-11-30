package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Fatigue;
import dev.concord.sim.Loyalty;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Each villager's productivity: the multiplier on everything their work produces, on top of
 * skill. Loyalty's band times fatigue's efficiency; kept-up overwork also lowers loyalty's work
 * factor (see work). Worked out in the periodic pass for loaded
 * settlements, which also closes villagers' work days (a day here is a day-night cycle, so with
 * the daylight cycle off, days never end and fatigue stands still).
 */
public final class Productivity {
    public record Factors(double loyalty, double fatigue) {
        public double total() {
            return loyalty * fatigue;
        }
    }

    private static final Factors NONE = new Factors(1, 1);
    private static final Map<UUID, Factors> OF = new HashMap<>();

    private Productivity() {
    }

    public static Factors of(VillagerRecord v) {
        return OF.getOrDefault(v.id(), NONE);
    }

    public static double multiplier(VillagerRecord v) {
        return of(v).total();
    }

    /** Loyalty's work factor: 0 without work, else 1 less what sustained overwork (strain) costs. */
    public static double work(ConcordData data, VillagerRecord v) {
        return Shifts.employed(data, v) ? Fatigue.workFactor(v.strainDays(), ConcordConfig.fatigue()) : 0;
    }

    static void update(ServerLevel level, ConcordData data, Settlement s, Homes.Result homes) {
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        Fatigue.Params p = ConcordConfig.fatigue();
        Loyalty.Effects effects = ConcordConfig.loyaltyEffects();
        for (VillagerRecord v : data.villagersOf(s)) {
            data.rollWorkDay(v, day, p);
            double score = Loyalty.score(Loyalty.foodFactor(v.meals()), homes.housing(v.id()), Economy.payFactor(level.getServer(), v), work(data, v));
            OF.put(v.id(), new Factors(Loyalty.productivity(score, effects), Fatigue.efficiency(v.fatigue(), p)));
        }
    }
}
