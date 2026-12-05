package dev.concord.sim.kinetics;

/**
 * A steam engine's cylinders (steam slice 5, the owner's design 2026-12-05): double-acting, steam
 * let in for a share of each stroke (the cutoff) and expanding through the rest, against the
 * exhaust's pressure. Each turn is two strokes. Its torque goes with the crank's angle: nothing at
 * the dead centres, most mid-stroke, so one cylinder without a flywheel surges and can stop dead,
 * and cylinders set round the crank (π/n apart) cover each other's dead centres. Pure, tested.
 * <p>
 * The indicator diagram: admission at p₁ to the cutoff c, then hyperbolic expansion (pV constant),
 * against the back pressure p_b: a mean effective pressure of p₁·c·(1 + ln 1/c) − p_b, times a
 * diagram factor for what real valves and clearance lose (0.8, Rankine's figures for simple
 * engines). So a small cylinder at 600 kPa (gauge) with a third cutoff gives about 490 N·m, a large one
 * about 1150, and either uses some 15 kg of steam a kWh, as a simple engine exhausting to the air did.
 */
public final class SteamEngine {
    private SteamEngine() {
    }

    /** A cylinder's bore and stroke (m). */
    public enum Size {
        SMALL(0.15, 0.30), LARGE(0.20, 0.40);

        public final double bore, stroke;

        Size(double bore, double stroke) {
            this.bore = bore;
            this.stroke = stroke;
        }

        /** What the piston sweeps a stroke (m³). */
        public double swept() {
            return Math.PI / 4 * bore * bore * stroke;
        }
    }

    /** What a real cylinder makes of the ideal diagram. */
    public static final double DIAGRAM = 0.8;
    /** The cutoffs the wrench steps through (a share of the stroke), and the one a new cylinder has. */
    public static final double[] CUTOFFS = {0.25, 1 / 3.0, 0.5, 2 / 3.0, 0.75};
    public static final int CUTOFF_SET = 1;
    /** Steam's gas constant (J/(kg·K)). */
    private static final double R = 461.5;

    /** The mean effective pressure over a stroke (Pa): steam at p₁ (Pa, absolute) cut off at c, exhausting against p_b (absolute). Never below nothing. */
    public static double mep(double admitted, double back, double cutoff) {
        double c = Math.max(0.05, Math.min(1, cutoff));
        return Math.max(0, DIAGRAM * admitted * c * (1 + Math.log(1 / c)) - back);
    }

    /** A double-acting cylinder's torque over a turn (N·m): two strokes of the mean effective pressure on its swept volume, over 2π. */
    public static double meanTorque(Size size, double admitted, double back, double cutoff) {
        return 2 * mep(admitted, back, cutoff) * size.swept() / (2 * Math.PI);
    }

    /** Its torque at a crank angle (rad, 0 at a dead centre): the mean's share of the push the crank turns, (π/2)|sin θ|. */
    public static double at(double mean, double angle) {
        return mean * Math.PI / 2 * Math.abs(Math.sin(angle));
    }

    /** The crank angle of the i-th of n cylinders on one shaft: set π/n apart, so their dead centres fall in each other's strokes. */
    public static double phase(int i, int n) {
        return n <= 0 ? 0 : i * Math.PI / n;
    }

    /** Steam a cylinder takes a turn (kg): twice its cutoff's share of its swept volume, at the density of what's let in. */
    public static double perTurn(Size size, double admitted, double kelvin, double cutoff) {
        double c = Math.max(0.05, Math.min(1, cutoff));
        return 2 * c * size.swept() * admitted / (R * Math.max(273.15, kelvin));
    }

    /**
     * Wire-drawing: at speed the ports can't fill the cylinder in the time a stroke gives them, so
     * what's let in a turn falls as 1/(1 + n/PORT) of the pipe's pressure (rpm). Steam a second rises
     * with speed and levels off at what the ports pass, and the push a turn falls, never to nothing
     * by itself (the owner's call, 2026-12-05: an ungoverned engine's steam fell with speed, which no
     * engine's did).
     */
    public static final double PORT_RPM = 400;
    /**
     * What a cylinder loses with speed (N·m per rad/s, a small one; a large one by its swept volume):
     * its piston, slides and the air on its flywheel. About a tenth of its push at 120 rpm; an
     * ungoverned engine with nothing on it runs up to some 400 to 500 rpm and no further (softened: a
     * real one ran away until something burst).
     */
    public static final double VISCOUS = 3;
    /** How far under its setting the governor starts to shut (a share of it): wide open below, shut at the setting. */
    public static final double BAND = 0.25;

    /** A cylinder's loss with speed (N·m per rad/s). */
    public static double viscous(Size size) {
        return VISCOUS * size.swept() / Size.SMALL.swept();
    }

    /** The governor's throttle at a speed (rad/s) against its setting (rad/s; 0: none, always open). */
    public static double throttle(double speed, double set) {
        if (!(set > 0)) return 1;
        return Math.max(0, Math.min(1, (set - Math.abs(speed)) / (BAND * set)));
    }

    /**
     * What's let into a cylinder at a speed (Pa, absolute): the pipe's p (absolute) through the
     * governor's throttle (it drops the pressure toward the air's), then the ports' wire-drawing.
     */
    public static double admitted(double pipe, double air, double speed, double set) {
        double through = air + Math.max(0, pipe - air) * throttle(speed, set);
        double rpm = Math.abs(speed) * 60 / (2 * Math.PI);
        return through / (1 + rpm / PORT_RPM);
    }

    /** A cylinder's mean torque at a speed (N·m), from the pipe's pressure and its exhaust's (absolute). */
    public static double meanTorque(Size size, double pipe, double back, double cutoff, double speed, double set) {
        return meanTorque(size, admitted(pipe, back, speed, set), back, cutoff);
    }

    /** How its mean torque changes with speed (N·m per rad/s, ≤ 0), worked out across a small step. */
    public static double slope(Size size, double pipe, double back, double cutoff, double speed, double set) {
        double w = Math.max(0, Math.abs(speed)), h = 0.01;
        double lo = Math.max(0, w - h);
        return (meanTorque(size, pipe, back, cutoff, w + h, set) - meanTorque(size, pipe, back, cutoff, lo, set)) / (w + h - lo);
    }

    /** Steam a cylinder takes a second at a speed (kg/s). */
    public static double perSecond(Size size, double pipe, double back, double kelvin, double cutoff, double speed, double set) {
        if (meanTorque(size, pipe, back, cutoff, speed, set) <= 0) return 0;
        return perTurn(size, admitted(pipe, back, speed, set), kelvin, cutoff) * Math.abs(speed) / (2 * Math.PI);
    }
}
