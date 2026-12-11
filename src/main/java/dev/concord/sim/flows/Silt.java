package dev.concord.sim.flows;

/**
 * Silt in water: the fine waste a washing table's water carries off (tailings), a share of its mass as
 * salt is. Water with more than a trace isn't fresh: nobody drinks it and no machine takes it. Stood
 * in a tank it settles out, so a sump big enough for its water to wait in gives clean water again;
 * water on the move in pipes keeps what it carries. Plain Java, unit tested.
 */
public final class Silt {
    private Silt() {
    }

    /** The time over which a tank's silt falls to 1/e of what it was (s): a couple of minutes, softened from hours. */
    public static final double SETTLES = 120;
    /** The most silt fresh water has (a mass share), as for salt. */
    public static final double CLEAR = 0.005;

    /** A tank's silt share after standing some seconds. */
    public static double settled(double share, double seconds) {
        return Math.max(0, share) * Math.exp(-Math.max(0, seconds) / SETTLES);
    }

    /** Two lots of a fluid mixed: what the whole carries, each share by mass. */
    public static double[] mixed(double[] held, double heldKg, double[] added, double addedKg) {
        double a = Math.max(0, heldKg), b = Math.max(0, addedKg), total = a + b;
        double[] out = new double[Math.max(held.length, added.length)];
        if (total <= 0) return out;
        for (int i = 0; i < out.length; i++) out[i] = ((i < held.length ? held[i] : 0) * a + (i < added.length ? added[i] : 0) * b) / total;
        return out;
    }
}
