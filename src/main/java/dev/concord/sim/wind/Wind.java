package dev.concord.sim.wind;

import dev.concord.world.Noise;

/**
 * A world's wind, from its seed. The speed somewhere is base × local × gust × height:
 * <ul>
 * <li>base: the day's wind for the whole world, wandering between {@link #CALM} and {@link #BREEZY}
 * m/s over days; rain and thunder raise it;</li>
 * <li>local: ±{@link #LOCAL} by place (power goes with v³, so that's about ±20% power), a noise
 * pattern drifting slowly downwind, so good spots move a little;</li>
 * <li>gust: ±{@link #GUST}, over seconds;</li>
 * <li>height: the wind shear profile (h / {@link #REF})^(1/7), h in metres above sea level.</li>
 * </ul>
 * It blows from one prevailing direction a world, veering up to about {@link #VEER} either way over
 * days, with a little local wobble. Directions are compass bearings in radians it blows from:
 * 0 from the north (−z), π/2 from the east (+x). Days are game ticks / 24000.
 */
public final class Wind {
    public static final double CALM = 3, BREEZY = 6, RAIN = 1.25, THUNDER = 1.6;
    public static final double LOCAL = 0.06, GUST = 0.04;
    public static final double VEER = Math.toRadians(30), WOBBLE = Math.toRadians(8);
    public static final double REF = 64, SHEAR = 1.0 / 7;
    /** Blocks across the local pattern's features, and how far it drifts downwind a day (blocks). */
    public static final double CELL = 384, DRIFT = 96;

    private final long seed;
    private final double prevailing;

    public Wind(long seed) {
        this.seed = seed * 0x2545F4914F6CDD1DL + 0x7A17D;
        long h = this.seed;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        this.prevailing = (h >>> 11) * 0x1.0p-53 * Math.PI * 2;
    }

    /** The world's prevailing direction (where it blows from). */
    public double prevailing() {
        return prevailing;
    }

    private static double clamp1(double v) {
        return Math.max(-1, Math.min(1, v));
    }

    /** Where it blows from today, over the whole world. */
    public double from(double day) {
        return norm(prevailing + VEER * clamp1(Noise.perlin(seed + 1, day / 4, 0.5)));
    }

    /** Where it blows from here. */
    public double from(double x, double z, double day) {
        return norm(from(day) + WOBBLE * clamp1(Noise.perlin(seed + 2, x / CELL, z / CELL)));
    }

    /** The day's wind (m/s) for the whole world; rain and thunder are the game's levels, 0 to 1. */
    public double base(double day, double rain, double thunder) {
        double mid = (CALM + BREEZY) / 2, half = (BREEZY - CALM) / 2;
        double v = mid + half * clamp1(Noise.perlin(seed + 3, day / 2, 0.5));
        return v * (1 + (RAIN - 1) * rain + (THUNDER - RAIN) * thunder);
    }

    /** The place's share: 1 ± about LOCAL, its pattern carried downwind as the days go by. */
    public double local(double x, double z, double day) {
        double[] t = toward(prevailing);
        double sx = x - t[0] * DRIFT * day, sz = z - t[1] * DRIFT * day;
        return 1 + LOCAL * clamp1(Noise.fbm(seed + 4, sx / CELL, sz / CELL) * 1.5);
    }

    /** Gusts: 1 ± GUST, changing over seconds. */
    public double gust(double x, double z, double seconds) {
        return 1 + GUST * clamp1(Noise.perlin(seed + 5, seconds / 6, (x + z) / CELL));
    }

    /** The wind shear profile at this height above sea level (m): 1 at REF, never below 1 m. */
    public static double height(double above) {
        return Math.pow(Math.max(1, above) / REF, SHEAR);
    }

    /** The strongest fair-weather wind a height ever gets (m/s): the breeziest day, the best patch, a gust. */
    public static double fair(double above) {
        return BREEZY * (1 + LOCAL) * (1 + GUST) * height(above);
    }

    /**
     * The wind a mill's sails take of what blows at them (m/s). Sails are set for the strongest fair
     * wind at their height and spill what a storm adds (as shuttered sails open under too much
     * pressure): so weather gives a mill more on a calm day, and never more than its best fair day.
     */
    public static double taken(double head, double above) {
        return Math.min(head, fair(above));
    }

    /** The wind here (m/s), gusts and all. */
    public double speed(double x, double z, double above, double day, double seconds, double rain, double thunder) {
        return base(day, rain, thunder) * local(x, z, day) * gust(x, z, seconds) * height(above);
    }

    /** The way it blows when it comes from this bearing, as a unit (x, z). */
    public static double[] toward(double from) {
        return new double[]{-Math.sin(from), Math.cos(from)};
    }

    /** An angle in [0, 2π). */
    public static double norm(double a) {
        double t = a % (Math.PI * 2);
        return t < 0 ? t + Math.PI * 2 : t;
    }

    /** Eight compass points: 0 N, 1 NE ... 7 NW. */
    public static int point(double from) {
        return (int) Math.round(norm(from) / (Math.PI / 4)) % 8;
    }
}
