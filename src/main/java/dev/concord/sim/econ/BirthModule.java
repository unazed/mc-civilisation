package dev.concord.sim.econ;

import dev.concord.sim.Loyalty;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Births. At each day close a settlement weighs its food cover: servings in store over servings
 * eaten a day. Closes in a row at or over the target make a streak. Once the streak is long
 * enough, half the villagers (rounded down, picked at random among those not already expecting)
 * each project the cover over a gestation, by their foresight, ignoring part of a falling trend
 * by their optimism. Those who still see enough food roll the chance, scaled by loyalty. A hit
 * starts a gestation; the birth comes when it ends, whatever the state by then. Newborns wait to
 * come of age before they can check, and a parent rests a while after a birth. Every random draw
 * goes through Dice and into the trace, so a step replays from its record alone.
 */
public final class BirthModule {
    public static final long DAY = 24000;

    public record Rules(boolean enabled, double coverDays, int streakDays, double chance, double gestationDays,
                        double traitNoise, double maturityDays, double recoveryDays) {
    }

    /** A settlement's streak: closes in a row at or over the target, and the cover at the first of them (NaN: none). */
    public interface Streak {
        int days();

        double first();

        void set(int days, double first);
    }

    /** A villager who could check: not already expecting. They can't before restUntil (a game tick; 0: never resting). */
    public interface Adult {
        String id();

        double foresight();

        double optimism();

        double loyalty();

        long restUntil();

        void expect(long due);
    }

    /** Uniform draws in [0, 1). */
    public interface Dice {
        double next();
    }

    private BirthModule() {
    }

    /** The chance's multiplier by loyalty band: thriving 1.25, content 1, unsettled 0.5, restless 0. */
    public static double loyaltyFactor(double score) {
        return switch (Loyalty.band(score)) {
            case THRIVING -> 1.25;
            case CONTENT -> 1;
            case UNSETTLED -> 0.5;
            case RESTLESS -> 0;
        };
    }

    /** Days of food: servings over servings eaten a day (0 with nobody eating). */
    public static double cover(double servings, double perDay) {
        return perDay > 0 ? Math.max(0, servings) / perDay : 0;
    }

    /** Change in cover a day over a streak of `days` closes that began at `first`. */
    public static double trend(double cover, double first, int days) {
        return days > 1 && !Double.isNaN(first) ? (cover - first) / (days - 1) : 0;
    }

    /** What a villager expects the cover to be after a gestation: a falling trend shrunk by optimism. */
    public static double projected(double cover, double trend, double foresight, double optimism, double gestationDays) {
        double seen = trend < 0 ? trend * (1 - optimism) : trend;
        return cover + foresight * seen * gestationDays;
    }

    /** Whether a settlement at this cover and streak lets its villagers check. */
    public static boolean allowed(double cover, int streak, Rules r) {
        return r.enabled() && cover >= r.coverDays() && streak >= r.streakDays();
    }

    /**
     * A day close: rolls the streak on, then, if it's long enough, floor(population / 2) checks
     * among those not resting (sorted by id, then picked by partial shuffle). Each pick draws a
     * roll whether or not it could hit, so the draws line up from run to run.
     */
    public static Trace.BirthCheck close(Streak streak, double servings, double perDay, int population,
                                         List<? extends Adult> eligible, Rules r, Dice dice, long time,
                                         String settlement, long day, Probe probe) {
        double cover = cover(servings, perDay);
        int before = streak.days();
        double firstBefore = streak.first();
        int after;
        double first;
        if (cover >= r.coverDays()) {
            after = before + 1;
            first = before == 0 || Double.isNaN(firstBefore) ? cover : firstBefore;
        } else {
            after = 0;
            first = Double.NaN;
        }
        streak.set(after, first);
        double trend = trend(cover, first, after);
        List<Adult> all = new ArrayList<>(eligible);
        all.sort(Comparator.comparing(Adult::id));
        List<Trace.Prospect> candidates = new ArrayList<>();
        List<Adult> sorted = new ArrayList<>();
        for (Adult a : all) {
            candidates.add(new Trace.Prospect(a.id(), a.foresight(), a.optimism(), a.loyalty(), a.restUntil()));
            if (a.restUntil() <= time) sorted.add(a);
        }
        List<Double> draws = new ArrayList<>();
        List<Trace.Check> checks = new ArrayList<>();
        if (r.enabled() && after >= r.streakDays()) {
            int k = Math.min(population / 2, sorted.size());
            for (int i = 0; i < k; i++) {
                double u = dice.next();
                draws.add(u);
                int j = i + Math.min(sorted.size() - i - 1, (int) (u * (sorted.size() - i)));
                Adult t = sorted.get(i);
                sorted.set(i, sorted.get(j));
                sorted.set(j, t);
            }
            long gestation = Math.round(r.gestationDays() * DAY);
            for (int i = 0; i < k; i++) {
                Adult a = sorted.get(i);
                double p = projected(cover, trend, a.foresight(), a.optimism(), r.gestationDays());
                double chance = p >= r.coverDays() ? r.chance() * loyaltyFactor(a.loyalty()) : 0;
                double roll = dice.next();
                draws.add(roll);
                boolean hit = roll < chance;
                long due = hit ? time + gestation : -1;
                if (hit) a.expect(due);
                checks.add(new Trace.Check(a.id(), p, chance, roll, due));
            }
        }
        Trace.BirthCheck rec = new Trace.BirthCheck(time, settlement, day, servings, perDay, population, r, before,
                firstBefore, after, first, trend, candidates, toArray(draws), checks);
        if (probe.enabled()) probe.emit(rec);
        return rec;
    }

    /**
     * A birth: the child's traits are each parent trait plus uniform noise of up to ±traitNoise,
     * kept to 0..1; the child rests until it comes of age, the parent until it has recovered.
     */
    public static Trace.Born born(String parent, double foresight, double optimism, Dice dice, Rules r, long time,
                                  String settlement, String child, Probe probe) {
        double a = dice.next(), b = dice.next();
        double noise = r.traitNoise();
        double f = clamp(foresight + noise * (2 * a - 1)), o = clamp(optimism + noise * (2 * b - 1));
        long parentRest = time + Math.round(r.recoveryDays() * DAY), childRest = time + Math.round(r.maturityDays() * DAY);
        Trace.Born rec = new Trace.Born(time, settlement, parent, foresight, optimism, r, new double[]{a, b}, child, f, o,
                parentRest, childRest);
        if (probe.enabled()) probe.emit(rec);
        return rec;
    }

    /** Stable traits from an id, for villagers from before traits existed: foresight, optimism. */
    public static double[] traitsOf(UUID id) {
        long h = mix(id.getMostSignificantBits() ^ mix(id.getLeastSignificantBits()));
        return new double[]{(h >>> 11) * 0x1.0p-53, (mix(h) >>> 11) * 0x1.0p-53};
    }

    private static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static double[] toArray(List<Double> l) {
        double[] out = new double[l.size()];
        for (int i = 0; i < out.length; i++) out[i] = l.get(i);
        return out;
    }
}
