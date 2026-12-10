package dev.concord.sim.flows;

/**
 * A condenser's shells cooling raw coal gas (the owner's design, 2026-12-10: the by-product oven's
 * primary cooler, which was a surface condenser's shell and tubes): the gas runs past tubes cooling
 * water runs through, and as it cools what it carries falls out of it. The tar fog settles out
 * between 400 °C and 30 °C; the water vapour down to what the gas holds saturated at the outlet; the
 * ammonia goes with the water it dissolves in (the liquor). Most of it doesn't condense: the gas
 * itself carries on out of the shell, at the shell's pressure (no vacuum, as steam makes).
 * <p>
 * Counterflow, gas against water: the outlet temperature is where the heat the gas has to give up
 * (its own, and the water's and tar's latent heat) is what the tubes pass at the log-mean difference.
 * Pure; the game says what flows.
 */
public final class GasCooler {
    private GasCooler() {
    }

    /** Gas side of the tubes (W/m²K: a gas past tubes, helped by the water condensing on them), over Condenser.AREA a shell. */
    public static final double U = 80;
    /** The raw gas's heat (J/kgK: coal gas with its water vapour) and its molar mass (kg/mol: hydrogen and methane mostly). */
    public static final double CP = 2500, MOLAR = 0.0107;
    /** Where tar starts to fall out of the gas, and where it's all out (K). */
    public static final double TAR_FROM = 673.15, TAR_TO = 303.15;
    /** Tar's latent heat (J/kg) and water's (J/kg, at the outlet's sort of temperature). */
    public static final double TAR_LATENT = 3e5, WATER_LATENT = 2.44e6;
    private static final double WATER_HEAT = 4186, WATER_MOLAR = 0.018;

    /** Raw gas in: kg/s, K, and the shares of it that are tar, ammonia and water vapour. */
    public record In(double kgPerSecond, double kelvin, double tar, double ammonia, double water) {
    }

    /**
     * What a step did: the gas left (kg/s, what it still carries counted in), its temperature (K), and
     * its shares of tar, ammonia and water; tar and liquor fallen out (kg/s) and the liquor's share of
     * ammonia; each box's heat taken (W) and its water's outlet temperature (K).
     */
    public record Out(double gas, double kelvin, double tar, double ammonia, double water,
                      double tarOut, double liquorOut, double liquorAmmonia, double[] watts, double[] outKelvin) {
    }

    /** The share of the tar still in the gas at a temperature (K). */
    public static double tarLeft(double kelvin) {
        return Math.max(0, Math.min(1, (kelvin - TAR_TO) / (TAR_FROM - TAR_TO)));
    }

    /** Water vapour the gas holds saturated at a temperature and pressure (kg a kg of the rest of it). */
    public static double holds(double kelvin, double pascals) {
        double y = Math.min(0.95, Boiler.saturation(kelvin) / Math.max(1000, pascals));
        return y / (1 - y) * WATER_MOLAR / MOLAR;
    }

    /** Tar, water and ammonia condensed (kg/s) from raw gas cooled to a temperature at a pressure. */
    private static double[] falls(In in, double kelvin, double pascals) {
        double m = Math.max(0, in.kgPerSecond());
        double tar = m * in.tar(), nh3 = m * in.ammonia(), water = m * in.water(), dry = m - tar - nh3 - water;
        double tarOut = tar * (1 - tarLeft(kelvin));
        double waterOut = Math.max(0, water - holds(kelvin, pascals) * Math.max(0, dry + nh3));
        double nh3Out = water > 0 ? nh3 * waterOut / water : 0;
        return new double[]{tarOut, waterOut, nh3Out};
    }

    /** Heat the gas gives up cooled to a temperature (W). */
    private static double heat(In in, double kelvin, double pascals) {
        double[] f = falls(in, kelvin, pascals);
        return Math.max(0, in.kgPerSecond()) * CP * Math.max(0, in.kelvin() - kelvin) + f[0] * TAR_LATENT + f[1] * WATER_LATENT;
    }

    /** Log-mean of two differences (K). */
    private static double logMean(double a, double b) {
        if (a <= 0 || b <= 0) return 0;
        return Math.abs(a - b) < 1e-6 * Math.max(a, b) ? a : (a - b) / Math.log(a / b);
    }

    /**
     * Cools raw gas through so many shells (a share of their tubes drowned), at a shell pressure (Pa),
     * with each water box's water.
     */
    public static Out step(int shells, double flooded, In in, Condenser.Box[] boxes, double pascals) {
        double cw = 0, wi = 0;
        for (Condenser.Box b : boxes) {
            if (b.kgPerSecond() <= 1e-6) continue;
            cw += b.kgPerSecond() * WATER_HEAT;
            wi += b.kgPerSecond() * WATER_HEAT * b.kelvin();
        }
        double ua = U * Condenser.AREA * Math.max(0, shells) * (1 - Math.max(0, Math.min(1, flooded)));
        double tIn = in.kelvin(), out = tIn;
        if (cw > 0 && ua > 0 && in.kgPerSecond() > 1e-9) {
            double tw = wi / cw;
            if (tIn > tw) {
                double lo = tw, hi = tIn;
                for (int i = 0; i < 60; i++) {
                    double t = (lo + hi) / 2, q = heat(in, t, pascals), two = tw + q / cw;
                    double passes = ua * logMean(tIn - two, t - tw);
                    if (passes >= q) hi = t;
                    else lo = t;
                }
                out = hi;
            }
        }
        double q = cw > 0 ? heat(in, out, pascals) : 0;
        double[] f = falls(in, out, pascals);
        double m = Math.max(0, in.kgPerSecond()), left = m - f[0] - f[1] - f[2];
        double tar = left > 0 ? (m * in.tar() - f[0]) / left : 0, nh3 = left > 0 ? (m * in.ammonia() - f[2]) / left : 0,
                water = left > 0 ? (m * in.water() - f[1]) / left : 0;
        double[] watts = new double[boxes.length], outK = new double[boxes.length];
        for (int i = 0; i < boxes.length; i++) {
            Condenser.Box b = boxes[i];
            double share = cw > 0 && b.kgPerSecond() > 1e-6 ? b.kgPerSecond() * WATER_HEAT / cw : 0;
            watts[i] = q * share;
            outK[i] = b.kgPerSecond() > 1e-6 ? b.kelvin() + watts[i] / (b.kgPerSecond() * WATER_HEAT) : b.kelvin();
        }
        double liquor = f[1] + f[2];
        return new Out(Math.max(0, left), out, Math.max(0, tar), Math.max(0, nh3), Math.max(0, water),
                f[0], liquor, liquor > 0 ? f[2] / liquor : 0, watts, outK);
    }
}
