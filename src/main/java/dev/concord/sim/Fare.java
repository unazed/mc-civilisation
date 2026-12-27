package dev.concord.sim;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * How well a villager eats, beyond being fed (the owner's call, 2026-12-27): how good the food is, worked out
 * from the food itself, and how many kinds of it they've had lately. It lifts loyalty's food factor a little,
 * and those with money to spare pick their food by it. Plain Java, unit tested.
 */
public final class Fare {
    /** Nutrition and saturation together: a food with this much or less is plain (a raw carrot), with this much as good as any (a roast). */
    private static final double PLAIN = 6, BEST = 20;
    /** So many kinds of food over the sittings remembered is as varied as counts. */
    private static final int KINDS = 4;
    /** What good food and different food each come to, of eating well. */
    private static final double GOOD = 0.6, VARIED = 0.4;
    /** What eating as well as can be adds to the food factor. */
    public static final double LIFT = 0.1;
    /** With money no object: any food's pull, and what one they haven't had lately has on top (a food's quality is up to 1). */
    private static final double ANY = 0.2, CHANGE = 0.3;

    private Fare() {
    }

    /** How good a food is, 0 (plain) to 1: raw meat and the like is plain however much there is in it. */
    public static double quality(double nutrition, double saturation, boolean uncooked) {
        return uncooked ? 0 : Math.max(0, Math.min(1, (nutrition + saturation - PLAIN) / (BEST - PLAIN)));
    }

    /** How well they've eaten, 0 to 1: the quality of recent sittings, and the kinds of food at each. */
    public static double eaten(double[] quality, List<Set<String>> kinds) {
        if (quality.length == 0) return 0;
        double sum = 0;
        for (double q : quality) sum += q;
        Set<String> all = new HashSet<>();
        kinds.forEach(all::addAll);
        return GOOD * sum / quality.length + VARIED * Math.max(0, Math.min(1, (all.size() - 1) / (KINDS - 1.0)));
    }

    /** The food factor with how well they've eaten counted: nothing for good food there's too little of. */
    public static double lift(double food, double eaten) {
        return food + LIFT * eaten * Math.max(0, Math.min(1, food));
    }

    /** What someone who needn't mind the price goes by. */
    public static double pull(double quality, boolean change) {
        return ANY + quality + (change ? CHANGE : 0);
    }
}
