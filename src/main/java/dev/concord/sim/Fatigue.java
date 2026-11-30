package dev.concord.sim;

/**
 * Overwork. Fatigue counts hours worked past a day's baseline; days at or under the baseline
 * rest it off. Efficiency stays 1 until fatigue passes a threshold, then falls to a floor, so a
 * few long days pay off and a run of them doesn't. Fatigue never goes below 0: underworking
 * gives no bonus. Plain Java, unit tested.
 */
public final class Fatigue {
    /**
     * baselineHours: a day's work before fatigue builds. gainPerHour: fatigue per hour over it.
     * restPerDay, restPerHour: fatigue lost on a day at or under the baseline, plus per hour under.
     * threshold: fatigue before efficiency drops. slope: efficiency lost per point past it.
     * floor: lowest efficiency. max: highest fatigue.
     */
    public record Params(double baselineHours, double gainPerHour, double restPerDay, double restPerHour,
                         double threshold, double slope, double floor, double max) {
    }

    private Fatigue() {
    }

    /** Fatigue after a day with this many hours worked. */
    public static double afterDay(double fatigue, double hours, Params p) {
        double f = hours > p.baselineHours()
                ? fatigue + (hours - p.baselineHours()) * p.gainPerHour()
                : fatigue - p.restPerDay() - (p.baselineHours() - hours) * p.restPerHour();
        return Math.max(0, Math.min(p.max(), f));
    }

    public static double efficiency(double fatigue, Params p) {
        if (fatigue <= p.threshold()) return 1;
        return Math.max(p.floor(), 1 - p.slope() * (fatigue - p.threshold()));
    }
}
