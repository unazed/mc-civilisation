package dev.concord.sim.flows;

/**
 * Rain caught by an open tank (one set to run over, its top under the sky): so much a square metre of
 * open top while it rains, by the place's rainfall, and no more than the tank has room for. Rain is
 * fresh, so what the tank carries (salt) thins as it fills. Plain Java, unit tested.
 */
public final class Rain {
    private Rain() {
    }

    /**
     * What falls on a square metre a second where the rainfall is 1 (kg): 2.5 mm a game hour (50 s),
     * a steady moderate rain, so 60 L a square metre over a game day of it.
     */
    public static final double KG_A_SECOND = 0.05;

    /** What so many square metres of open top catch over some seconds of rain (kg), no more than there's room for. */
    public static double caught(double squareMetres, double rainfall, double seconds, double room) {
        double fell = KG_A_SECOND * Math.max(0, squareMetres) * Math.max(0, Math.min(1, rainfall)) * Math.max(0, seconds);
        return Math.max(0, Math.min(fell, room));
    }

    /** What a tank's water carries once so much fresh water is added to what it held: each share thinned alike. */
    public static double[] thinned(double[] shares, double held, double added) {
        double[] out = shares.clone();
        double total = Math.max(0, held) + Math.max(0, added);
        if (total <= 0) return out;
        for (int i = 0; i < out.length; i++) out[i] = out[i] * Math.max(0, held) / total;
        return out;
    }

    /** Two lots of water mixed: the temperature of the whole (K). */
    public static double mixed(double held, double kelvin, double added, double addedKelvin) {
        double total = Math.max(0, held) + Math.max(0, added);
        return total <= 0 ? addedKelvin : (Math.max(0, held) * kelvin + Math.max(0, added) * addedKelvin) / total;
    }
}
