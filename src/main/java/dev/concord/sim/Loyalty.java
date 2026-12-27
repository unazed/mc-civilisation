package dev.concord.sim;

/**
 * Loyalty from its factors. Weights follow the design doc: food 30, housing 25, finances 25,
 * work 10, amenities 10, capped at 110. The first amenity is drinking water (Thirst), 4 of the
 * 10; the rest don't exist yet and count as fully met, so a fed, housed, paid, employed, watered
 * villager sits at 100 and one with no water at all at 96. Plain Java, unit tested.
 *
 * <p>A score is only ever made from {@link Factors}; the game gathers a villager's in one place
 * ({@code settlement/Productivity.loyalty}). A new amenity is a field here, its weight, and a line
 * there.
 */
public final class Loyalty {
    public static final double FOOD = 30, HOUSING = 25, FINANCES = 25, WORK = 10, AMENITIES = 10, CAP = 110;
    /** Drinking water's part of the amenities. */
    public static final double WATER = 4;
    /** Amenities not built yet, counted as met. */
    public static final double PENDING = AMENITIES - WATER;

    public enum Band { THRIVING, CONTENT, UNSETTLED, RESTLESS }

    private Loyalty() {
    }

    /**
     * What a villager's loyalty is made of. food: recent meals (foodFactor), a little more for eating well (Fare.lift); housing: 1 in a bed of
     * their own in a House, more or less by how it is to live in (Housing.quality), less makeshift; finances: pay against the going wage and what they've put by (Finances.factor, up to 1.25); work: 1
     * with a job (less for strain and night work); water: how well they've been watered at their
     * sittings, 0 to 1 (Thirst.factor).
     */
    public record Factors(double food, double housing, double finances, double work, double water) {
        /** Where amenities aren't counted (forecasts, old traces): every one as met. */
        public static Factors amenitiesMet(double food, double housing, double finances, double work) {
            return new Factors(food, housing, finances, work, 1);
        }

        /** The amenities' points: water by how well watered, the ones not built yet as met. */
        public double amenities() {
            return WATER * Math.max(0, Math.min(1, water)) + PENDING;
        }

        public double score() {
            return Math.min(CAP, FOOD * food + HOUSING * housing + FINANCES * finances + WORK * work + amenities());
        }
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
