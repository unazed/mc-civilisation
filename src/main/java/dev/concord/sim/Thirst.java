package dev.concord.sim;

/**
 * Drinking water, loyalty's first amenity (the owner's design): a villager drinks at their
 * sittings, from fresh water kept in tanks at the Town Hall. They want {@link #LITRES_A_DAY} (to
 * drink, cook and wash with), built up since they last drank and never more than a day's. What
 * there is is shared evenly, by how much each wants. How well they were watered is remembered a
 * sitting at a time, like meals, and its average is the water part of loyalty. Going without only
 * nudges: nobody dies of thirst here. Plain Java, unit tested.
 */
public final class Thirst {
    private Thirst() {
    }

    /** Litres (kg) of water a villager wants a day, and a day in ticks. */
    public static final double LITRES_A_DAY = 20, DAY = 24000;
    /** What someone who has never drunk here wants at their first sitting: a third of a day's. */
    public static final double FIRST = LITRES_A_DAY / 3;
    /** The most salt drinking water has (a mass share): sea water's 3.5% is far past it. */
    public static final double FRESH = 0.005;

    /** Litres wanted now by someone who last drank at a time (ticks; under nought: never). */
    public static double wanted(long now, long lastDrank) {
        if (lastDrank < 0 || lastDrank > now) return FIRST;
        return LITRES_A_DAY * Math.min(1, (now - lastDrank) / DAY);
    }

    /** What each gets of so many litres: all they want if there's enough, else the same share of it each. */
    public static double[] pour(double[] wants, double have) {
        double total = 0;
        for (double w : wants) total += Math.max(0, w);
        double share = total <= 0 ? 0 : Math.min(1, Math.max(0, have) / total);
        double[] out = new double[wants.length];
        for (int i = 0; i < wants.length; i++) out[i] = Math.max(0, wants[i]) * share;
        return out;
    }

    /** How well a drink met a want, 0 to 1 (wanting nothing: met). */
    public static double met(double got, double wanted) {
        return wanted <= 0 ? 1 : Math.max(0, Math.min(1, got / wanted));
    }

    /** The water part of loyalty from someone's history (each 0 to 1); someone who hasn't sat down yet counts as watered. */
    public static double factor(double[] history) {
        if (history.length == 0) return 1;
        double sum = 0;
        for (double h : history) sum += h;
        return sum / history.length;
    }

    /** Days so many litres last so many villagers (infinite with nobody). */
    public static double days(double litres, int villagers) {
        return villagers <= 0 ? Double.POSITIVE_INFINITY : litres / (villagers * LITRES_A_DAY);
    }
}
