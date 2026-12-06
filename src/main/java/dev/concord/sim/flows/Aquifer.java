package dev.concord.sim.flows;

/**
 * The water under a chunk (liquids slice 4b, agreed design): a water table some way under the land
 * as generated, a store that wells draw down, and a recharge that refills it. Drawing lowers the water
 * in the well (up to DRAWDOWN at empty) rather than draining it for good: it refills at the recharge
 * rate × the share of the store that's missing, so it recovers fastest when it's lowest. Pure; the
 * numbers are placeholders until balancing.
 */
public final class Aquifer {
    private Aquifer() {
    }

    /** What a chunk's store holds when full (kg: 200 m³ of water), and how far its water falls when empty (m). */
    public static final double STORAGE = 200_000, DRAWDOWN = 8;
    /** Ground water's temperature (K): about 12 °C. */
    public static final double KELVIN = 285.15;

    /** A chunk's water: how far under the land the table is (m), and its recharge when empty (kg/s). */
    public record Site(double depth, double recharge) {
    }

    /**
     * A chunk's site from noise (u, 0 to 1, smooth across chunks) and how wet its biome is (0 desert to
     * 1 river or swamp): a wet biome's table is near the surface and quick to refill, a dry one's deep
     * and slow.
     */
    public static Site site(double u, double wetness) {
        double w = Math.max(0, Math.min(1, wetness)), n = Math.max(0, Math.min(1, u));
        double depth = 1.5 + (2 + 30 * (1 - w)) * (0.4 + 1.2 * n);
        double recharge = (0.05 + 0.45 * w) * (1.4 - 0.8 * n);
        return new Site(depth, recharge);
    }

    /** How far below the table the water stands with so much drawn out of the store (m). */
    public static double drop(double deficit) {
        return DRAWDOWN * Math.max(0, Math.min(1, deficit / STORAGE));
    }

    /**
     * How many metres of a real well's water each metre of a well here stands for, where the ground
     * has only so much water over its lowest possible pipe (m): a flat world's few blocks stand in for
     * the DRAWDOWN a well works in, so its water falls less as the store empties and each metre
     * drawn down gives more. 1 where there's room enough.
     */
    public static double scale(double column) {
        return Math.max(1, DRAWDOWN / Math.max(0.5, column));
    }

    /** What's missing from the store after drawing so much (kg) over dt (s), with the recharge coming back in. */
    public static double step(double deficit, double drawn, double recharge, double dt) {
        double d = Math.max(0, Math.min(STORAGE, deficit + drawn));
        return Math.max(0, d - recharge * d / STORAGE * dt);
    }

    /** What's missing after resting for so long (s) with nothing drawn: the refill in closed form. */
    public static double rest(double deficit, double recharge, double seconds) {
        if (deficit <= 0 || seconds <= 0) return Math.max(0, deficit);
        return deficit * Math.exp(-recharge * seconds / STORAGE);
    }

    /** What a well gives for each metre its water is pulled down, with a full store (kg/s a m): a base, and more where the ground refills quickly. */
    public static final double YIELD = 1, YIELD_PER_RECHARGE = 6;
    /** The most the ground ever resists (Pa a kg/s): an empty store's. */
    public static final double SEALED = 1e9;

    /**
     * What a well here gives for each metre the water in it is pulled under the water around it (kg/s a
     * m), with so much missing from the store: water seeps in through the ground in step with how far
     * the well is drawn down, and through less of it as the store empties (less wet ground to come
     * through), down to nothing at empty. So a well gives freely while its store is full, and as it
     * empties what it gives falls towards what refills it.
     */
    public static double given(Site s, double deficit) {
        double left = 1 - Math.max(0, Math.min(1, deficit / STORAGE));
        return (YIELD + YIELD_PER_RECHARGE * s.recharge()) * left;
    }

    /** The same as a resistance between the ground's water and the well's (Pa a kg/s), for a liquid this dense. */
    public static double seep(Site s, double deficit, double density) {
        double y = given(s, deficit);
        return y <= 0 ? SEALED : Math.min(SEALED, density * Fluid.G / y);
    }

    /**
     * As above with so many wells drawing on the one chunk: they share what its ground gives, each
     * getting its part for a metre of its own drawdown, so two wells give no more than one would.
     */
    public static double seep(Site s, double deficit, double density, int wells) {
        return Math.min(SEALED, seep(s, deficit, density) * Math.max(1, wells));
    }

    /** The most a well can go on drawing for good (kg/s): what it refills at, empty. */
    public static double sustained(Site s) {
        return s.recharge();
    }
}
