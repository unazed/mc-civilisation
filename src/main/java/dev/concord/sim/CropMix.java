package dev.concord.sim;

import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Picks what to plant so a farm drifts toward its target mix. Each crop's deficit is how far
 * its plot count is below its share; a little noise is added so plots don't fill in stripes.
 * Only crops with a target and seeds to hand are considered; if every one is over target, the
 * one least over still gets planted (best effort). Plain Java, unit tested.
 */
public final class CropMix {
    /** Noise added to each deficit, in plots: enough to scatter, small next to a real shortfall. */
    static final double JITTER = 1.5;

    private CropMix() {
    }

    /**
     * @param targets  percent per crop (anything over 0 counts; they're scaled to their total)
     * @param counts   plots currently growing each crop
     * @param plots    plots on the farm
     * @param seeds    crops with seeds available
     * @return the crop to plant, or null if no targeted crop has seeds
     */
    public static String choose(Map<String, Integer> targets, Map<String, Integer> counts, int plots,
                                Set<String> seeds, Random random) {
        int sum = 0;
        for (int t : targets.values()) sum += Math.max(0, t);
        if (sum == 0) return null;
        String best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Map.Entry<String, Integer> e : targets.entrySet()) {
            if (e.getValue() <= 0 || !seeds.contains(e.getKey())) continue;
            double want = plots * e.getValue() / (double) sum;
            double score = want - counts.getOrDefault(e.getKey(), 0) + random.nextDouble() * JITTER;
            if (score > bestScore) {
                bestScore = score;
                best = e.getKey();
            }
        }
        return best;
    }

    /** Whole-number share of plots, 0..100. */
    public static int percent(int count, int plots) {
        return plots == 0 ? 0 : Math.round(100f * count / plots);
    }
}
