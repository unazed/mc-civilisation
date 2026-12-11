package dev.concord.sim.flows;

/**
 * So much of a fluid, with everything that's true of it: which fluid, its mass (kg), how warm it is
 * (K), and what it carries (shares of its mass, in its fluid's order). The one thing that passes
 * between systems (the owner's rule, 2026-12-11): out of a tank into a machine's slot or a pail, out
 * of a machine into a tank. Whatever takes some takes all of that with it, and whatever mixes two
 * mixes all of it, so nothing a fluid has is lost by a crossing that forgot it (a washing table's
 * water once came out at the outside's temperature whatever went in). A new property of a fluid is a
 * field here. Never changed: every operation gives a new one. Plain Java, unit tested.
 */
public record Parcel(String fluid, double kg, double kelvin, double[] shares) {
    public Parcel {
        kg = Math.max(0, kg);
        shares = shares == null ? new double[0] : shares.clone();
    }

    /** None of a fluid. */
    public static Parcel none(String fluid) {
        return new Parcel(fluid, 0, Fluid.AMBIENT, new double[0]);
    }

    /** So much of a fluid carrying nothing. */
    public static Parcel of(String fluid, double kg, double kelvin) {
        return new Parcel(fluid, kg, kelvin, new double[0]);
    }

    @Override
    public double[] shares() {
        return shares.clone();
    }

    public boolean empty() {
        return kg <= 1e-12;
    }

    /** The share of it that's the thing in this place of its fluid's list (0 past what it tracks). */
    public double share(int index) {
        return index >= 0 && index < shares.length ? shares[index] : 0;
    }

    /** Its volume (L) at a density (kg/m³). */
    public double litres(double density) {
        return kg * 1000 / density;
    }

    /** The two mixed: the mass of both, each property by mass. The other must be the same fluid. */
    public Parcel plus(Parcel other) {
        if (!fluid.equals(other.fluid)) throw new IllegalArgumentException(fluid + " and " + other.fluid + " don't mix");
        double total = kg + other.kg;
        if (total <= 0) return this;
        double[] out = new double[Math.max(shares.length, other.shares.length)];
        for (int i = 0; i < out.length; i++) out[i] = (share(i) * kg + other.share(i) * other.kg) / total;
        return new Parcel(fluid, total, (kelvin * kg + other.kelvin * other.kg) / total, out);
    }

    /** So much of it (all of it, asked for more): alike in everything but mass. */
    public Parcel part(double kg) {
        return new Parcel(fluid, Math.min(this.kg, Math.max(0, kg)), kelvin, shares);
    }

    /** What's left with so much taken. */
    public Parcel less(double kg) {
        return new Parcel(fluid, this.kg - Math.min(this.kg, Math.max(0, kg)), kelvin, shares);
    }

    /** As much of it as weighs this: what a process gives off of what it took in (a batch's water, run off). */
    public Parcel weighing(double kg) {
        return new Parcel(fluid, kg, kelvin, shares);
    }

    /** With a share set (among so many tracked): what a process puts in it (silt in a washing table's water). */
    public Parcel carrying(int index, double share, int tracked) {
        double[] out = java.util.Arrays.copyOf(shares, Math.max(Math.max(shares.length, tracked), index + 1));
        if (index >= 0) out[index] = share;
        return new Parcel(fluid, kg, kelvin, out);
    }

    /** As numbers to keep (its mass, its temperature, then each share), and back from them. */
    public double[] kept() {
        double[] out = new double[2 + shares.length];
        out[0] = kg;
        out[1] = kelvin;
        System.arraycopy(shares, 0, out, 2, shares.length);
        return out;
    }

    public static Parcel kept(String fluid, double[] kept) {
        if (kept == null || kept.length < 2) return none(fluid);
        return new Parcel(fluid, Math.max(0, kept[0]), kept[1], java.util.Arrays.copyOfRange(kept, 2, kept.length));
    }

    /** Stood so many seconds in surroundings this warm, coming to within 1/e of them over `settles` seconds. */
    public Parcel stood(double ambientKelvin, double seconds, double settles) {
        return new Parcel(fluid, kg, ambientKelvin + (kelvin - ambientKelvin) * Math.exp(-Math.max(0, seconds) / settles), shares);
    }
}
