package dev.concord.sim;

/**
 * Loyalty from its factors. Weights follow the design doc: food 30, housing 25, pay 25,
 * work 10, amenities 10, capped at 110. Amenities don't exist yet and count as fully met, so a
 * fed, housed, paid, employed villager sits at 100. Plain Java, unit tested.
 */
public final class Loyalty {
    public static final double FOOD = 30, HOUSING = 25, PAY = 25, WORK = 10, AMENITIES = 10, CAP = 110;
    /** Factors not built yet, counted as met. */
    public static final double PENDING = AMENITIES;

    public enum Band { THRIVING, CONTENT, UNSETTLED, RESTLESS }

    private Loyalty() {
    }

    /** work: 1 with a job, 0 without (professions and skill come later). Pay counted as met. */
    public static double score(double food, double housing, double work) {
        return score(food, housing, 1, work);
    }

    /** pay: against the going wage (up to 1.25 when overpaid). */
    public static double score(double food, double housing, double pay, double work) {
        return Math.min(CAP, FOOD * food + HOUSING * housing + PAY * pay + WORK * work + PENDING);
    }

    /** Output multipliers by band: content and up, each point over 100, restless. Unsettled is 1. */
    public record Effects(double content, double perPointOver100, double restless) {
    }

    /** Loyalty's share of a villager's productivity. */
    public static double productivity(double score, Effects e) {
        return switch (band(score)) {
            case THRIVING -> e.content() + e.perPointOver100() * (score - 100);
            case CONTENT -> e.content();
            case UNSETTLED -> 1;
            case RESTLESS -> e.restless();
        };
    }

    public static Band band(double score) {
        if (score > 100) return Band.THRIVING;
        if (score >= 80) return Band.CONTENT;
        if (score >= 60) return Band.UNSETTLED;
        return Band.RESTLESS;
    }

    /** Recent food average from a villager's meal history (each 0..1); someone with no meals yet counts as fed. */
    public static double foodFactor(double[] history) {
        if (history.length == 0) return 1.0;
        double sum = 0;
        for (double h : history) sum += h;
        return sum / history.length;
    }

    /** Adds a meal to a history, keeping the most recent `keep` meals. */
    public static double[] remember(double[] history, double meal, int keep) {
        int len = Math.min(keep, history.length + 1);
        double[] out = new double[len];
        System.arraycopy(history, history.length - (len - 1), out, 0, len - 1);
        out[len - 1] = meal;
        return out;
    }
}
