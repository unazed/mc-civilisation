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
    private static final double WATER_HEAT = 4186, WATER_BOILS = Boiler.BOILS;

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

    /** The raw gas as a parcel (a second's worth): what falls out of it cooled, and the heat it gives up, are the parcel's sums ({@link Parcel#shed}). */
    private static Parcel raw(In in, double pascals) {
        Fluid g = Fluid.COAL_GAS;
        double[] shares = new double[g.shares()];
        shares[g.share("tar")] = in.tar();
        shares[g.share("ammonia")] = in.ammonia();
        shares[g.share("water")] = in.water();
        return new Parcel(g.name(), Math.max(0, in.kgPerSecond()), in.kelvin(), pascals, shares);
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
        Parcel raw = raw(in, pascals);
        if (cw > 0 && ua > 0 && in.kgPerSecond() > 1e-9) {
            double tw = wi / cw;
            if (tIn > tw) {
                double lo = tw, hi = tIn;
                for (int i = 0; i < 60; i++) {
                    double t = (lo + hi) / 2, q = raw.shed(t).joules(), two = tw + q / cw;
                    // The water takes no more than brings it to the boil: short of water, the gas goes on hot.
                    double passes = two > WATER_BOILS ? 0 : ua * logMean(tIn - two, t - tw);
                    if (passes >= q) hi = t;
                    else lo = t;
                }
                out = hi;
            }
        }
        // With no water through its tubes nothing's cooled, and nothing falls.
        Parcel.Shed shed = raw.shed(cw > 0 ? out : tIn);
        double q = cw > 0 ? shed.joules() : 0;
        Parcel gas = shed.gas();
        Fluid g = Fluid.COAL_GAS;
        double tarOut = 0, liquor = 0, liquorAmmonia = 0;
        for (Parcel p : shed.fell()) {
            if (p.fluid().equals("tar")) tarOut += p.kg();
            else {
                liquor += p.kg();
                liquorAmmonia = p.share(Fluid.WATER.share("ammonia"));
            }
        }
        double[] watts = new double[boxes.length], outK = new double[boxes.length];
        for (int i = 0; i < boxes.length; i++) {
            Condenser.Box b = boxes[i];
            double share = cw > 0 && b.kgPerSecond() > 1e-6 ? b.kgPerSecond() * WATER_HEAT / cw : 0;
            watts[i] = q * share;
            outK[i] = b.kgPerSecond() > 1e-6 ? b.kelvin() + watts[i] / (b.kgPerSecond() * WATER_HEAT) : b.kelvin();
        }
        return new Out(gas.kg(), out, gas.share(g.share("tar")), gas.share(g.share("ammonia")), gas.share(g.share("water")),
                tarOut, liquor, liquorAmmonia, watts, outK);
    }
}
