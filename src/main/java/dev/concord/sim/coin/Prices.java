package dev.concord.sim.coin;

/**
 * Prices in coin: a good's hours of work times how scarce it is on the shelf, over what a coin counts for,
 * in whole coins. What a coin counts for starts at the work in it and is moved by trade alone
 * (economy.md: the experiment, {@link Coinage}). Plain Java, unit tested.
 */
public final class Prices {
    /** The most sold as one bundle; a coin's worth stays within this many times the work in it, either way. */
    public static final int BUNDLE = 64;
    private static final double RANGE = 4;

    private Prices() {
    }

    /** So many coins for so many: one, or a bundle for a coin of something worth less than one. */
    public record Tag(int coins, int units) {
        public double each() {
            return coins / (double) units;
        }
    }

    public static Tag tag(double hours, double scarcity, double worth) {
        double exact = hours * scarcity / Math.max(1e-9, worth);
        if (exact >= 0.75) return new Tag((int) Math.min(1_000_000, Math.max(1, Math.round(exact))), 1);
        return new Tag(1, (int) Math.max(1, Math.min(BUNDLE, Math.round(1 / Math.max(1e-9, exact)))));
    }

    /**
     * What a coin counts for (hours) after a day: less when people went without what they'd the coin for
     * (missed: the part of it that wasn't there), more when a short wage (paid: the part of what was owed)
     * bought less than was due, else a little back toward the work in it (made).
     */
    public static double worth(double worth, double made, double missed, double paid) {
        if (missed > 0.02) worth *= Math.max(0.9, 1 - missed / 2);
        else if (paid * worth / made < 0.98) worth *= 1.03;
        else worth += (made - worth) * 0.03;
        return Math.max(made / RANGE, Math.min(made * RANGE, worth));
    }
}
