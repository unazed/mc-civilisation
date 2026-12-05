package dev.concord.sim.kinetics;

/**
 * A rope drive's numbers (pure, tested): an endless rope round two grooved pulleys of one size,
 * strung at a tension. Torque goes across as a difference in tension between its two strands; it
 * grips the groove by friction, so it slips once the tight side pulls more than e^(μθ) times the
 * slack side (the capstan equation, Euler–Eytelwein). Strung tighter it grips more, but its tight
 * side can then be worked past its limit, where it wears until it snaps. Each strand hangs as a
 * catenary under its own weight: the tight side straighter, the slack side sagging more, the more
 * it carries. Numbers: a 40 mm manila rope, placeholders.
 */
public final class Rope {
    private Rope() {
    }

    /**
     * Its weight (N/m: about 1.1 kg a metre), what it's strung at by hand (N), and its working limit
     * (N): past it the rope wears, the faster the further past, and snaps when worn through. (Manila
     * this thick breaks near 100 kN, which no shaft here could reach: the wear is the softened rule.)
     */
    public static final double WEIGHT = 10.8, STRUNG = 800, SAFE = 4000;
    /** A take-up bearing's screw: from what to what it strings the rope, a step at a time (N). */
    public static final double TAKE_UP_LEAST = 400, TAKE_UP_STEP = 400, TAKE_UP_MOST = 3200;
    /** Wear a second for each part the tight side is over its working limit (10% over: worn through in 5 minutes). */
    public static final double WEAR = 1 / 30.0;
    /** A bearing's friction for the load on it (N·m a newton: plain bearings, μ 0.05 on a 40 mm journal, 20 mm out). */
    public static final double BEARING = 0.05 * 0.02;
    /** Friction in the groove (a V groove wedges the rope: about twice a flat face's) and the wrap on each pulley (rad: half a turn). */
    public static final double MU = 0.7, WRAP = Math.PI;
    /** The longest span (m) between pulleys, and the rope an item of it is (m). */
    public static final double MAX_SPAN = 32, PER_ITEM = 8;

    /** What a strand pulling this hard (N) wears off the rope in so many seconds (1 is worn through). */
    public static double wear(double tight, double seconds) {
        double over = tight / SAFE - 1;
        return over > 0 ? over * WEAR * seconds : 0;
    }

    /** The friction a strung rope adds at each pulley (N·m): both strands pull on its bearing. */
    public static double bearing(double strung) {
        return BEARING * 2 * strung;
    }

    /** How many times the slack side the tight side can pull before it slips: e^(μθ). */
    public static double grip() {
        return Math.exp(MU * WRAP);
    }

    /**
     * The most torque it carries before it slips (N·m at a pulley of this radius): strung at T0, the
     * strands share 2·T0 (centres fixed), and slip comes when T1 = grip × T2, so
     * τ = 2·r·T0·(g − 1)/(g + 1). Strung tight enough, that's past what its working limit allows:
     * then it carries it, and wears ({@link #wear}).
     */
    public static double capacity(double radius, double strung) {
        double g = grip();
        return Math.max(0, 2 * radius * strung * (g - 1) / (g + 1));
    }

    /**
     * The two strands' tensions (N) carrying a torque (N·m at the pulley; its sign says which strand
     * pulls): {strand +, strand −}, sharing 2·T0, each no slacker than slipping leaves it.
     */
    public static double[] tensions(double strung, double torque, double radius) {
        double g = grip(), least = 2 * strung / (1 + g), most = 2 * strung * g / (1 + g);
        double d = radius <= 0 ? 0 : torque / (2 * radius);
        double plus = Math.max(least, Math.min(most, strung + d));
        return new double[]{plus, 2 * strung - plus};
    }

    /**
     * Where a strand x along a span hangs (m above its start): a catenary through (0, 0) and
     * (span, rise), with a = tension / weight. Its lowest point is at x0 = span/2 − a·asinh(rise / (2a·sinh(span / 2a))).
     */
    public static double height(double x, double span, double rise, double tension, double weight) {
        if (span <= 0) return 0;
        double a = shape(span, tension, weight), x0 = lowest(span, rise, a);
        return a * (Math.cosh((x - x0) / a) - Math.cosh(x0 / a));
    }

    /** How far a level strand hangs at its middle (m): a·(cosh(span / 2a) − 1), about weight·span² / (8·tension). */
    public static double sag(double span, double tension, double weight) {
        double a = shape(span, tension, weight);
        return a * (Math.cosh(span / (2 * a)) - 1);
    }

    /** A strand's length (m): a·(sinh((span − x0) / a) + sinh(x0 / a)). */
    public static double length(double span, double rise, double tension, double weight) {
        if (span <= 0) return Math.abs(rise);
        double a = shape(span, tension, weight), x0 = lowest(span, rise, a);
        return a * (Math.sinh((span - x0) / a) + Math.sinh(x0 / a));
    }

    /** The rope items stringing a drive takes: both strands, and a turn round each pulley. */
    public static int items(double span, double rise, double radius) {
        double rope = 2 * length(span, rise, STRUNG, WEIGHT) + 2 * Math.PI * radius;
        return Math.max(1, (int) Math.ceil(rope / PER_ITEM - 1e-9));
    }

    /** The catenary's a (m), kept from going so slack the sums run away. */
    private static double shape(double span, double tension, double weight) {
        return Math.max(span / 20, Math.max(tension, 1e-6) / Math.max(weight, 1e-6));
    }

    private static double lowest(double span, double rise, double a) {
        return span / 2 - a * asinh(rise / (2 * a * Math.sinh(span / (2 * a))));
    }

    private static double asinh(double v) {
        return Math.log(v + Math.sqrt(v * v + 1));
    }
}
