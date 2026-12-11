package dev.concord.sim;

/**
 * A batch tar still (the owner's design, 2026-12-10): a charge of coal tar heated in a pot, each part
 * of it boiling off as the pot passes its boiling range, condensed in a worm and run into the receiver
 * of the cut it falls in; what's left past the last cut is pitch. Pure: the game side heats the pot,
 * cools the worm with what water reaches it and fills the receivers.
 *
 * The cuts are by the temperature of the vapour at the still's head, as the works cut them: their
 * defaults (light oil to 170 °C, carbolic oil to 230, creosote to 270, anthracene oil to 350) split a
 * tar about 3, 10, 10 and 19 parts in a hundred, 58 left as pitch. Set them elsewhere and the shares
 * follow the tar's boiling curve.
 */
public final class TarStill {
    private TarStill() {
    }

    /** The cuts, lightest first: each a liquid of its own. */
    public static final java.util.List<String> CUTS = java.util.List.of("light_oil", "carbolic_oil", "creosote", "anthracene_oil");
    /** Each cut's top (°C): the last is where the run ends and what's left is pitch. */
    public static final double[] DEFAULT_CUTS = {170, 230, 270, 350};
    /** The lowest and highest a cut can be set (°C). */
    public static final double LOWEST = 100, HIGHEST = 400;

    /**
     * Coal tar's boiling curve: the share of a charge come over by each head temperature (°C), from
     * the usual cut yields (Lunge, Coal-Tar and Ammonia). Between points, straight.
     */
    private static final double[][] CURVE = {{80, 0}, {170, 0.03}, {230, 0.13}, {270, 0.23}, {350, 0.42}, {400, 0.50}};

    /** J/(kg·K) of tar and its oils; J/kg to boil an oil off; J/K of an empty pot (some 300 kg of iron). */
    public static final double TAR_CP = dev.concord.sim.flows.Fluid.TAR.specificHeat(), LATENT = 350e3, POT_HEAT = 150e3;
    /** A pot's charge at most (kg: 250 L of tar). */
    public static final double POT = 295;
    /** Pitch runs from the pot above this (K, 150 °C); colder, it's too stiff to draw until it's heated again. */
    public static final double PITCH_RUNS = 423.15;
    /** A worm's water leaves no hotter than this (K): past it, it can take no more heat. */
    public static final double WORM_HOTTEST = 363.15;
    /** What its distillate is cooled to in the worm (K). */
    public static final double DISTILLATE_OUT = 313.15;
    private static final double WATER_CP = 4186;

    /** The share of a charge come over by a head temperature (°C). */
    public static double over(double celsius) {
        if (celsius <= CURVE[0][0]) return 0;
        for (int i = 1; i < CURVE.length; i++) {
            if (celsius <= CURVE[i][0]) {
                double f = (celsius - CURVE[i - 1][0]) / (CURVE[i][0] - CURVE[i - 1][0]);
                return CURVE[i - 1][1] + f * (CURVE[i][1] - CURVE[i - 1][1]);
            }
        }
        return CURVE[CURVE.length - 1][1];
    }

    /** The head temperature (°C) once a share of the charge has come over: where it boils now. */
    public static double boils(double share) {
        if (share <= 0) return CURVE[0][0];
        for (int i = 1; i < CURVE.length; i++) {
            if (share <= CURVE[i][1]) {
                double f = (share - CURVE[i - 1][1]) / (CURVE[i][1] - CURVE[i - 1][1]);
                return CURVE[i - 1][0] + f * (CURVE[i][0] - CURVE[i - 1][0]);
            }
        }
        return CURVE[CURVE.length - 1][0];
    }

    /** Which cut a head temperature (°C) is in: 0 to 3, or 4 past the last (the run's over). */
    public static int cut(double celsius, double[] cuts) {
        for (int i = 0; i < cuts.length; i++) if (celsius < cuts[i]) return i;
        return cuts.length;
    }

    /** Each cut's share of a charge at these cuts, then the pitch's. */
    public static double[] shares(double[] cuts) {
        double[] out = new double[cuts.length + 1];
        double below = 0;
        for (int i = 0; i < cuts.length; i++) {
            double to = over(cuts[i]);
            out[i] = Math.max(0, to - below);
            below = Math.max(below, to);
        }
        out[cuts.length] = 1 - below;
        return out;
    }

    /** Cuts set sensibly: each within the bounds and above the one before. */
    public static double[] tidy(double[] cuts) {
        double[] out = new double[DEFAULT_CUTS.length];
        double floor = LOWEST;
        for (int i = 0; i < out.length; i++) {
            double c = cuts != null && i < cuts.length && !Double.isNaN(cuts[i]) ? cuts[i] : DEFAULT_CUTS[i];
            out[i] = Math.max(floor, Math.min(HIGHEST - (out.length - 1 - i) * 5, c));
            floor = out[i] + 5;
        }
        return out;
    }

    /** A charge in the pot: the tar put in (kg), how much of it has come over (kg), and the pot's temperature (K). */
    public static final class Batch {
        public double charge, over, kelvin = 288.15;

        /** What's still in the pot (kg). */
        public double left() {
            return Math.max(0, charge - over);
        }

        /** J/K of the pot and what's in it. */
        public double capacity() {
            return POT_HEAT + left() * TAR_CP;
        }

        /** The head's temperature (°C): what the vapour boils at now, while the pot's that hot; colder, no vapour. */
        public double head() {
            return charge <= 0 ? Double.NaN : Math.min(kelvin - 273.15, boils(over / charge));
        }

        /** Tar put in (kg) at a temperature (K): it mixes with what's there. */
        public void charge(double kg, double kelvin) {
            if (kg <= 0) return;
            double heat = capacity() * this.kelvin + kg * TAR_CP * kelvin;
            charge += kg;
            this.kelvin = heat / capacity();
        }

        /** The pot drawn off and empty again (its pitch gone), at its temperature. */
        public void empty() {
            charge = 0;
            over = 0;
        }
    }

    /**
     * A second's heat into the pot (W; negative, it's cooling) up to the last cut: the pot warms to where
     * its tar boils, and past that the heat boils it off, the pot climbing with what's left. Returns
     * what came over (kg).
     */
    public static double step(Batch b, double watts, double seconds, double endC) {
        if (b.charge <= 0 || watts <= 0) {
            b.kelvin += watts * seconds / b.capacity();
            return 0;
        }
        double heat = watts * seconds, came = 0;
        // In a few slices, so the boiling point's climb as it goes is followed.
        for (int i = 0; i < 8 && heat > 1e-6; i++) {
            double share = b.over / b.charge, boilK = boils(share) + 273.15;
            // By its share too: the curve read back at the last cut's share can come out a hair under it,
            // and the heat then went nowhere.
            if (boils(share) >= endC - 1e-6 || share >= over(endC) - 1e-9 || share >= CURVE[CURVE.length - 1][1]) {
                b.kelvin += heat / b.capacity(); // the run's over: what's left only warms
                return came;
            }
            if (b.kelvin < boilK - 1e-9) {
                double rise = heat / b.capacity();
                if (b.kelvin + rise <= boilK) {
                    b.kelvin += rise;
                    return came;
                }
                heat -= (boilK - b.kelvin) * b.capacity();
                b.kelvin = boilK;
            } else if (b.kelvin > boilK + 1e-9) {
                // Hotter than it boils (cold tar charged onto a hot pot, a cut moved): that heat boils it too.
                heat += (b.kelvin - boilK) * b.capacity();
                b.kelvin = boilK;
            }
            // Boiling: each kg off takes its latent heat and lifts the pot by the curve's slope.
            double ds = 0.002, slope = (boils(share + ds) - boils(share)) / ds; // K per share
            double perKg = LATENT + b.capacity() * slope / b.charge;
            double kg = Math.min(heat / perKg, b.left());
            double toEnd = (over(endC) - share) * b.charge;
            kg = Math.min(kg, Math.max(0, toEnd));
            b.over += kg;
            came += kg;
            heat -= kg * perKg;
            b.kelvin = boils(b.over / b.charge) + 273.15;
        }
        return came;
    }

    /** A worm's second: what it condensed (kg/s) and lost as vapour (kg/s), its water's outlet (K), and the heat it took (W). */
    public record Worm(double condensed, double lost, double waterOut, double watts) {
    }

    /** Vapour (kg/s) at the head's temperature (°C) through a worm cooled by water (kg/s) at a temperature (K). */
    public static Worm worm(double vapour, double headC, double water, double waterK) {
        double perKg = LATENT + TAR_CP * Math.max(0, headC + 273.15 - DISTILLATE_OUT);
        double most = water * WATER_CP * Math.max(0, WORM_HOTTEST - waterK);
        double condensed = Math.min(vapour, perKg <= 0 ? vapour : most / perKg);
        double watts = condensed * perKg;
        // The water's side is its parcel's sum: a second's worth of it, with that heat put in.
        double out = water > 0 ? dev.concord.sim.flows.Parcel.of("water", water, waterK).heated(watts).liquid().kelvin() : waterK;
        return new Worm(condensed, vapour - condensed, out, watts);
    }
}
