package dev.concord.sim.forecast;

import java.util.Random;

/**
 * Vanilla crop growth, as odds. Each game tick a block gets a random tick with chance
 * randomTickSpeed / 4096; a crop with light to grow then grows a stage with chance
 * 1 / (⌊25 / speed⌋ + 1) (beetroot only on two thirds of its random ticks). Speed is the soil's
 * (wet farmland under and around it) halved when the same crop grows beside it on both axes, or
 * diagonally. Stages over a stretch of ticks are drawn as a Poisson count.
 */
final class Growth {
    private Growth() {
    }

    /** Vanilla's growth speed from the soil's and the same crop's neighbours. */
    static float speed(float soil, boolean eastWest, boolean northSouth, boolean diagonal) {
        float f = soil;
        if (eastWest && northSouth) {
            f /= 2f;
        } else if (diagonal) {
            f /= 2f;
        }
        return f;
    }

    /** Chance a random tick grows the crop one stage. */
    static double chance(float speed, double tickShare) {
        return tickShare / ((int) (25f / speed) + 1);
    }

    /** Expected stages grown over this many game ticks, at a random tick speed and a boost (tending, events). */
    static double expected(long ticks, int randomTickSpeed, double chance, double boost) {
        return ticks * randomTickSpeed / 4096.0 * chance * boost;
    }

    /** A Poisson draw with mean lambda (Knuth's method; the means here are small). */
    static int poisson(double lambda, Random random) {
        if (lambda <= 0) return 0;
        if (lambda > 30) return Math.max(0, (int) Math.round(lambda + Math.sqrt(lambda) * random.nextGaussian()));
        double limit = Math.exp(-lambda), p = 1;
        int k = 0;
        do {
            k++;
            p *= random.nextDouble();
        } while (p > limit);
        return k - 1;
    }

    /** A block position as one number (x, z and y packed as in BlockPos), for finding neighbours. */
    static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }
}
