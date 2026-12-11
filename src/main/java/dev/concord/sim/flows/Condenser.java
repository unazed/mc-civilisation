package dev.concord.sim.flows;

/**
 * A surface condenser (steam slice 6, the owner's design, 2026-12-05): exhaust steam in its shell
 * condenses on tubes cooling water runs through, and as steam shrinks some 1600-fold to water, the
 * shell's pressure falls until it condenses just what comes in. That's the vacuum an engine exhausts
 * into: its pistons no longer push the air back on the return stroke.
 * <p>
 * The tubes take Q = ε·ṁc·(T_steam − T_in) from steam at its boiling point, ε = 1 − e^(−UA/ṁc) (a
 * stream against a surface held at one temperature), split evenly over its water boxes; the steam's
 * that over its latent heat. The shell's steam follows its mass: what comes in, less what condenses,
 * less what its atmospheric relief valve lets go past 5 kPa over the outside (a condenser with no
 * water mustn't stop the engine). Stepped implicitly on the shell's pressure, so a tick is always
 * stable. Air leaking in is always there (AIR: the part of the pressure the steam doesn't have), so
 * the best vacuum is the cooling water's boiling pressure and that, about 93 kPa as old engines
 * reckoned 27 inches.
 * <p>
 * The condensate falls to the hotwell; past what that holds it rises over the tubes and drowns them,
 * so a hotwell nothing empties slowly loses the vacuum. Pure; the game says what flows.
 */
public final class Condenser {
    private Condenser() {
    }

    /**
     * Each shell block's tubes: U (W/m²K, steam condensing on brass tubes with water in them, fouled
     * as old ones were) and area (m²); its steam space (m³); what a hotwell holds before the water
     * reaches the tubes (kg), and what drowns a shell's tubes past that (kg).
     */
    public static final double U = 1500, AREA = 4, SPACE = 0.6, HOTWELL = 200, TUBES = 500;
    /** The air always in it (Pa), and where its relief valve lets go (Pa, absolute) and how freely (kg/s a Pa over). */
    public static final double AIR = 5000, RELIEF = Fluid.ATMOSPHERE + 5000, RELIEF_FLOW = 1e-3;
    private static final double WATER_HEAT = 4186;

    /** A condenser's own: its shell's pressure (Pa, absolute), the water it holds (kg), and that water's temperature (K). */
    public static final class State {
        public double pascals = Fluid.ATMOSPHERE, water, kelvin = Fluid.AMBIENT;
        /**
         * Cooling coal gas (GasCooler): the gas it holds over the outside's pressure (kg) and its
         * temperature (K); the tar settled in its hotwells (kg) and the ammonia in its water (kg); the
         * cleaned gas's shares of tar, ammonia and water.
         */
        public double gas, gasKelvin = Fluid.AMBIENT, tar, ammonia;
        public double[] clean = new double[3];
    }

    /** Its shells' pressure holding coal gas (Pa, absolute): the outside's, and what it holds over it. */
    public static double gasPascals(int shells, State s) {
        return Fluid.ATMOSPHERE + Math.max(0, s.gas) * Fluid.COAL_GAS.gasConstant() * s.gasKelvin / (SPACE * Math.max(1, shells));
    }

    /** A water box's cooling water: its flow (kg/s) and how warm it comes in (K). */
    public record Box(double kgPerSecond, double kelvin) {
    }

    /** What a step did: steam condensed and vented (kg/s), and each box's heat taken (W) and its water's outlet temperature (K). */
    public record Step(double condensed, double vented, double[] watts, double[] outKelvin) {
    }

    /** The steam's temperature at a shell pressure (K): boiling at its own part of it. */
    public static double steamKelvin(double pascals) {
        return Boiler.boiling(Math.max(500, pascals - AIR));
    }

    /** What it holds before it's full (kg). */
    public static double capacity(int shells, int hotwells) {
        return HOTWELL * hotwells + TUBES * shells;
    }

    /** The share of its tubes under water. */
    public static double flooded(int shells, int hotwells, double water) {
        double over = water - HOTWELL * hotwells;
        return over <= 0 ? 0 : Math.min(1, over / (TUBES * shells));
    }

    /** The heat each box's water takes from steam at a shell pressure (W). */
    public static double[] watts(int shells, double flooded, Box[] boxes, double pascals) {
        double[] out = new double[boxes.length];
        if (boxes.length == 0) return out;
        double t = steamKelvin(pascals), ua = U * AREA * shells * (1 - flooded) / boxes.length;
        for (int i = 0; i < boxes.length; i++) {
            Box b = boxes[i];
            if (b.kgPerSecond() <= 1e-6 || t <= b.kelvin() || ua <= 0) continue;
            double mc = b.kgPerSecond() * WATER_HEAT;
            out[i] = (1 - Math.exp(-ua / mc)) * mc * (t - b.kelvin());
        }
        return out;
    }

    /** The steam it condenses at a shell pressure (kg/s). */
    public static double condensing(int shells, double flooded, Box[] boxes, double pascals) {
        double w = 0;
        for (double x : watts(shells, flooded, boxes, pascals)) w += x;
        return w / Boiler.latent(steamKelvin(pascals));
    }

    /**
     * The clean gas a gas cooler's relief valve lets go in dt (kg): what it passes at the shell's
     * pressure, and never more than brings the shell down to where it shuts. (Taken as the flow at
     * the pressure before, a tick's slug of hot gas emptied the shell to the outside's pressure every
     * tick: the main behind it then met no pressure at all, and whether a cooler ran that way or
     * held its pressure hung on which came first.)
     */
    public static double relieved(int shells, State s, double dt) {
        double p = gasPascals(shells, s);
        if (p <= RELIEF) return 0;
        double shut = (RELIEF - Fluid.ATMOSPHERE) * SPACE * Math.max(1, shells) / (Fluid.COAL_GAS.gasConstant() * s.gasKelvin);
        return Math.max(0, Math.min(relief(p) * dt, s.gas - shut));
    }

    /** What its relief valve lets go at a shell pressure (kg/s). */
    public static double relief(double pascals) {
        return Math.max(0, pascals - RELIEF) * RELIEF_FLOW;
    }

    /**
     * Steps it on by dt (s): steam in (kg/s), each box's water, and what's been drawn off its hotwell
     * (kg/s). Its pressure is the one where the steam it then holds is what it held, plus what came
     * in, less what condensed and vented at that pressure.
     */
    public static Step step(int shells, int hotwells, State s, double steamIn, Box[] boxes, double drained, double dt) {
        s.water = Math.max(0, s.water - Math.max(0, drained) * dt);
        double fl = flooded(shells, hotwells, s.water), space = SPACE * shells, in = Math.max(0, steamIn), p0 = s.pascals;
        double lo = 600, hi = Math.max(p0, RELIEF) + in * dt * Fluid.STEAM.gasConstant() * 600 / space + 1000;
        for (int i = 0; i < 60; i++) {
            double p = (lo + hi) / 2;
            double held = space / (Fluid.STEAM.gasConstant() * steamKelvin(p)) * (p - p0);
            double net = (in - condensing(shells, fl, boxes, p) - relief(p)) * dt;
            if (held > net) hi = p;
            else lo = p;
        }
        double p = (lo + hi) / 2;
        s.pascals = p;
        double condensed = condensing(shells, fl, boxes, p), vented = relief(p), t = steamKelvin(p);
        // The condensate comes down at the steam's temperature; water hotter than the shell's boiling point flashes back to it.
        double kg = condensed * dt;
        if (s.water + kg > 0) s.kelvin = (s.kelvin * s.water + t * kg) / (s.water + kg);
        s.kelvin = Math.min(s.kelvin, t);
        s.water = Math.min(capacity(shells, hotwells), s.water + kg);
        double[] w = watts(shells, fl, boxes, p), out = new double[boxes.length];
        for (int i = 0; i < boxes.length; i++) {
            out[i] = boxes[i].kgPerSecond() > 1e-6 ? boxes[i].kelvin() + w[i] / (boxes[i].kgPerSecond() * WATER_HEAT) : boxes[i].kelvin();
        }
        return new Step(condensed, vented, w, out);
    }

    /** The pressure at the foot of its hotwells (Pa over the outside's): the shell's, and the water standing in a 1 m hotwell over it. */
    public static double hotwellGauge(int hotwells, State s) {
        double head = Math.min(1, s.water / (1000.0 * Math.max(1, hotwells)));
        return s.pascals - Fluid.ATMOSPHERE + head * 1000 * Fluid.G;
    }
}
