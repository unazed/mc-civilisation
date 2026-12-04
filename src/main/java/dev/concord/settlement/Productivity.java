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

    /**
     * A villager's loyalty factors as they stand: the one place they're gathered (Loyalty.Factors
     * makes the score). housing comes from the caller's Homes, which is dear to work out.
     */
    public static Loyalty.Factors loyalty(net.minecraft.server.MinecraftServer server, ConcordData data, VillagerRecord v, double housing) {
        return new Loyalty.Factors(Loyalty.foodFactor(v.meals()), housing, Economy.payFactor(server, v), work(data, v), Water.factor(v));
    }

    /** Loyalty's work factor: 0 without work, else 1 less what sustained overwork (strain) and night work cost. */
    public static double work(ConcordData data, VillagerRecord v) {
        if (!Shifts.employed(data, v)) return 0;
        return Fatigue.workFactor(v.strainDays(), nightShare(data, v), ConcordConfig.NIGHT_LOYALTY.get(), ConcordConfig.fatigue());
    }

    /** The night share for someone with work, else 0 (nothing to show). */
    public static double employedNightShare(ConcordData data, VillagerRecord v) {
        return Shifts.employed(data, v) ? nightShare(data, v) : 0;
    }

    /** The share of their work hours that falls in the night's antisocial hours (0 to 1). */
    public static double nightShare(ConcordData data, VillagerRecord v) {
        int mask = Economy.workMask(data, v), all = 0, night = 0;
        for (int h = 0; h < 24; h++) {
            if ((mask >> h & 1) == 0) continue;
            all++;
            if (ConcordConfig.antisocial(h)) night++;
        }
        return all == 0 ? 0 : (double) night / all;
    }

    /**
     * A villager worked a profession for some ticks: their experience grows, and so does their
     * fatigue, by how tiring the work is and whether it's the night's antisocial hours.
     */
    public static void worked(ServerLevel level, ConcordData data, VillagerRecord v, dev.concord.sim.Professions.Profession p, long ticks) {
        data.addWorked(v, p.work().id(), ticks);
        tire(level, data, v, ticks, ConcordConfig.tiring(p));
    }

    /**
     * Some ticks of work tire a villager: tiring an hour, more in the night's antisocial hours, and
     * harder past the baseline since they last slept.
     */
    public static void tire(ServerLevel level, ConcordData data, VillagerRecord v, long ticks, double tiring) {
        if (ticks <= 0) return;
        double f = Fatigue.afterWorking(v.fatigue(), v.awake() / 1000.0, ticks / 1000.0, tiring, ConcordConfig.antisocial(Shifts.hour(level)),
                ConcordConfig.NIGHT_FACTOR.get(), ConcordConfig.OVERTIME_GROWTH.get(), ConcordConfig.fatigue());
        data.setAwake(v, v.awake() + ticks);
        if (f != v.fatigue()) data.rested(v, f);
    }

    public static void update(ServerLevel level, ConcordData data, Settlement s, Homes.Result homes) {
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        Fatigue.Params p = ConcordConfig.fatigue();
        Loyalty.Effects effects = ConcordConfig.loyaltyEffects();
        for (VillagerRecord v : data.villagersOf(s)) {
            data.rollWorkDay(v, day, p);
            double score = loyalty(level.getServer(), data, v, homes.housing(v.id())).score();
            OF.put(v.id(), new Factors(Loyalty.productivity(score, effects), Fatigue.efficiency(v.fatigue(), p)));
        }
    }
}
