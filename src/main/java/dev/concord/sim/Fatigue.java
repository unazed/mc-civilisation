package dev.concord.sim;

/**
 * Fatigue. In the game every hour worked adds to it (by how tiring the work is, and more in the
 * antisocial hours of the night) and every hour asleep takes 1 off, so a standard day's work and
 * a night's sleep about cancel out. Efficiency stays 1 until fatigue passes a threshold, then falls
 * to a floor, so a few long days pay off and a run of them doesn't; days that peak over the
 * threshold, kept up, cost loyalty too (strain). Fatigue never goes below 0: underworking gives no
 * bonus. The forecast still rests by the day ({@link #afterDay}). Plain Java, unit tested.
 */
public final class Fatigue {
    /**
     * baselineHours: a day's work before fatigue builds. gainPerHour: fatigue per hour over it.
     * restPerDay, restPerHour: fatigue lost on a day at or under the baseline, plus per hour under.
     * threshold: fatigue before efficiency drops. slope: efficiency lost per point past it.
     * floor: lowest efficiency. max: highest fatigue. strainGrace: days in a row over the threshold
     * before it costs loyalty. strainLoss: work factor lost per strained day past the grace.
     * slackHours: how far over the baseline a day can run and still be a normal day (not a number,
     * as in files from before it existed: none).
     */
    public record Params(double baselineHours, double gainPerHour, double restPerDay, double restPerHour,
                         double threshold, double slope, double floor, double max, int strainGrace, double strainLoss,
                         double slackHours) {
    }

    private Fatigue() {
    }

    /**
     * Fatigue after so many hours of work: gainPerHour an hour, times how tiring the work is
     * (tiring), times nightFactor if it's in the night's antisocial hours, and harder going past
     * the baseline since they last slept (see {@link #effort}; before: hours worked since then).
     * Capped at max.
     */
    public static double afterWorking(double fatigue, double before, double hours, double tiring, boolean night, double nightFactor,
                                      double growth, Params p) {
        double h = Math.max(0, hours), from = Math.max(0, before);
        double add = effort(from, from + h, p.baselineHours(), growth) * Math.max(0, tiring) * p.gainPerHour()
                * (night ? Math.max(0, nightFactor) : 1);
        return Math.max(0, Math.min(p.max(), fatigue + add));
    }

    /**
     * How hard the hours from a to b (hours worked since they last slept) are, in plain hours: one
     * each up to the baseline, then each hour past it harder by growth for every hour already
     * past it (the 1st hour over at 1 + growth/2 on average, the 2nd at 1 + 1.5 growth, ...).
     */
    public static double effort(double a, double b, double baseline, double growth) {
        if (b <= a) return 0;
        double g = Math.max(0, growth);
        double from = Math.max(a, baseline), past = Math.max(0, b - from);
        return (b - a) + g / 2 * ((b - baseline) * (b - baseline) - (from - baseline) * (from - baseline)) * (past > 0 ? 1 : 0);
    }

    /**
     * Sleep: so many hours asleep in one stretch so far. Each whole block of blockHours takes
     * perBlock off. Returns the blocks completed
     * between before and after hours of the stretch.
     */
    public static int blocksSlept(double before, double after, double blockHours) {
        if (blockHours <= 0) return 0;
        return Math.max(0, (int) Math.floor(after / blockHours) - (int) Math.floor(before / blockHours));
    }

    /** Fatigue after so many whole blocks of sleep, perBlock each. */
    public static double afterSleep(double fatigue, int blocks, double perBlock) {
        return Math.max(0, fatigue - blocks * perBlock);
    }

    /**
     * Fatigue after a day with this many hours worked, resting it off by the day: the forecast's
     * stand-in for a night's sleep (the game uses afterWork and sleep).
     */
    public static double afterDay(double fatigue, double hours, Params p) {
        double slack = Double.isNaN(p.slackHours()) ? 0 : Math.max(0, p.slackHours());
        double f = hours > p.baselineHours() + slack
                ? fatigue + (hours - p.baselineHours()) * p.gainPerHour()
                : fatigue - p.restPerDay() - Math.max(0, p.baselineHours() - hours) * p.restPerHour();
        return Math.max(0, Math.min(p.max(), f));
    }

    /** Strained days after a day ending with this fatigue: up one while over the threshold, else down one (the forecast's). */
    public static int strainAfterDay(int strain, double fatigue, Params p) {
        return strainAfterDay(strain, fatigue, 0, p);
    }

    /** Strained days after a day that peaked at this fatigue: up one if it went past the threshold by more than slack, else down one. */
    public static int strainAfterDay(int strain, double peak, double slack, Params p) {
        return peak > p.threshold() + Math.max(0, slack) ? strain + 1 : Math.max(0, strain - 1);
    }

    /** Loyalty's work factor for an employed villager: 1, less for each strained day past the grace. */
    public static double workFactor(int strain, Params p) {
        return Math.max(0, 1 - Math.max(0, strain - p.strainGrace()) * p.strainLoss());
    }

    /**
     * Loyalty's work factor, with antisocial hours: what strain leaves, less nightLoss times the
     * share of their work hours that falls in the night (0 to 1).
     */
    public static double workFactor(int strain, double nightShare, double nightLoss, Params p) {
        double night = Math.max(0, Math.min(1, nightShare)) * Math.max(0, nightLoss);
        return workFactor(strain, p) * Math.max(0, 1 - night);
    }

    public static double efficiency(double fatigue, Params p) {
        if (fatigue <= p.threshold()) return 1;
        return Math.max(p.floor(), 1 - p.slope() * (fatigue - p.threshold()));
    }
}
