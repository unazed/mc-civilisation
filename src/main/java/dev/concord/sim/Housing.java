package dev.concord.sim;

/**
 * How many people a house can sleep, from its walkable floor area (1 block = 1 m²). Based on the
 * UK statutory space standard (Housing Act 1985, s.326): 6.5 m² for one person, 10.2 m² for two.
 * That law caps a room at two; here the same slope carries on, so every extra resident needs
 * about 3.7 m² more. Plain Java, unit tested.
 */
public final class Housing {
    private Housing() {
    }

    public static int capacity(int floorArea, double firstArea, double extraArea) {
        if (floorArea < firstArea) return 0;
        return 1 + (int) Math.floor((floorArea - firstArea) / extraArea + 1e-9);
    }

    /** The least floor the rule allows so many people. */
    public static double least(int people, double firstArea, double extraArea) {
        return firstArea + extraArea * (Math.max(1, people) - 1);
    }

    /** Lamplight (the average over the floor, 0 to 15) at which a house is dark, and well lit. */
    public static final double DARK = 3, BRIGHT = 10;
    /** The air (°C) at which it's as cold as counts, and warm. */
    public static final double COLD = 2, WARM = 18;
    /** Times the least floor for those living there at which it's roomy. */
    public static final double ROOMY = 2;

    /** What a house's light, warmth and space each add to the 1 a bed in it is worth, or take off. */
    public record Quality(double light, double warmth, double space) {
        /** The housing factor of those living there. */
        public double factor() {
            return 1 + light + warmth + space;
        }
    }

    public static Quality quality(double light, double celsius, int floorArea, int people, double firstArea, double extraArea) {
        return new Quality(between(light, DARK, BRIGHT, -0.10, 0.05), between(celsius, COLD, WARM, -0.15, 0.05),
                between(floorArea / least(people, firstArea, extraArea), 1, ROOMY, -0.10, 0.10));
    }

    /** From worst to best as a value goes from low to high, evenly, and no further. */
    private static double between(double value, double low, double high, double worst, double best) {
        return worst + (best - worst) * Math.max(0, Math.min(1, (value - low) / (high - low)));
    }
}
