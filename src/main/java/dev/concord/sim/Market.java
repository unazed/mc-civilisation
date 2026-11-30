package dev.concord.sim;

/**
 * The colony's internal exchange before coin: goods are worth the labour it takes on average to
 * make them (hours per unit, colony-wide), scaled by how stretched the stores are (days of
 * cover against daily demand). Wages follow: the going wage is the larger of keeping someone fed
 * and a share of the value they make. Plain Java, unit tested.
 */
public final class Market {
    /** coverTarget: days of cover that count as comfortable; scarcity = (target ÷ cover)^exponent, kept within min..max. */
    public record Params(double coverTarget, double exponent, double min, double max) {
    }

    private Market() {
    }

    /** Days the stock lasts at this demand a day (infinite with no demand). */
    public static double cover(double stock, double perDay) {
        if (perDay <= 0) return Double.POSITIVE_INFINITY;
        return Math.max(0, stock) / perDay;
    }

    /** How scarce a good is: 1 at the comfortable cover, more when short, less in a glut or unused. */
    public static double scarcity(double stock, double perDay, Params p) {
        double cover = cover(stock, perDay);
        if (Double.isInfinite(cover)) return p.min();
        if (cover <= 0) return p.max();
        return Math.max(p.min(), Math.min(p.max(), Math.pow(p.coverTarget() / cover, p.exponent())));
    }

    /** A rolling average: today's figure blended in with this weight (the first day is taken as is). */
    public static double blend(double average, double today, double weight, boolean first) {
        return first ? today : weight * today + (1 - weight) * average;
    }

    /** Hours of labour per unit, or 0 if too little has been made to say. */
    public static double hoursPerUnit(double hours, double units) {
        return units > 1e-6 ? hours / units : 0;
    }

    /** The wage a worker expects: kept fed, or a share of the value they make, whichever is more. */
    public static double goingWage(double subsistence, double valueMade, double share) {
        return Math.max(subsistence, share * valueMade);
    }

    /** Pay against the going wage, capped (overpaying passes 1). Nothing expected counts as paid. */
    public static double payRatio(double delivered, double going, double cap) {
        if (going <= 1e-9) return 1;
        return Math.max(0, Math.min(cap, delivered / going));
    }

    /** The average of recent paydays; before the first one, fully paid. */
    public static double payFactor(double[] history) {
        if (history.length == 0) return 1;
        double sum = 0;
        for (double d : history) sum += d;
        return sum / history.length;
    }
}
