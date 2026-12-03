package dev.concord.sim.flows;

/**
 * Pipe friction (Darcy–Weisbach): the pressure a pipe loses is f · (L/D) · ρv²/2, with the
 * friction factor f from the Reynolds number Re = ρvD/μ. Laminar below 2300 (f = 64/Re, so the
 * loss grows with the flow), turbulent above 4000 (Swamee–Jain's fit to Colebrook, the loss
 * growing about with the flow squared), and a blend between.
 */
public final class Friction {
    private Friction() {
    }

    public static final double LAMINAR = 2300, TURBULENT = 4000;

    /** The friction factor at a Reynolds number, for a pipe whose roughness is so much of its diameter. */
    public static double factor(double re, double relRough) {
        if (re <= 0) return Double.POSITIVE_INFINITY;
        if (re <= LAMINAR) return 64 / re;
        if (re >= TURBULENT) return turbulent(re, relRough);
        double w = (re - LAMINAR) / (TURBULENT - LAMINAR);
        return (1 - w) * 64 / re + w * turbulent(re, relRough);
    }

    static double turbulent(double re, double relRough) {
        double l = Math.log10(relRough / 3.7 + 5.74 / Math.pow(re, 0.9));
        return 0.25 / (l * l);
    }

    /**
     * f · |ṁ| for a mass flow through a pipe (area, diameter, viscosity): finite as the flow goes to
     * nothing (64 μA/D, the laminar limit), so a still pipe still has its laminar resistance.
     */
    static double timesFlow(double flow, double area, double diameter, double viscosity, double relRough) {
        double m = Math.abs(flow);
        double re = m * diameter / (area * viscosity);
        double laminar = 64 * viscosity * area / diameter;
        if (re <= LAMINAR) return laminar;
        return factor(re, relRough) * m;
    }
}
