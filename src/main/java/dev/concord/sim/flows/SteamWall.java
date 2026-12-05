package dev.concord.sim.flows;

/**
 * What a steam pipe's wall takes from the steam in it (steam slice 3). A bare iron pipe loses to
 * still air by convection and radiation, about 12 W/m²K at steam's temperatures (a 50 mm pipe with
 * 150 K over the room: some 300 W a metre, as the old tables for bare steam mains give). Steam hotter
 * than its boiling point at its pressure (superheated) only cools; at its boiling point what the wall
 * takes condenses it, so the steam's lost, not cooled, and the water drains away (the traps). Pure.
 */
public final class SteamWall {
    private SteamWall() {
    }

    /** A bare iron pipe's wall to still air (W/m²K). */
    public static final double U = 12;

    /**
     * What a stretch of pipe wall takes a second from steam at a temperature (K) and pressure (Pa,
     * absolute), the air round it at another (K): {heat taken (W), of it the steam condensed (kg/s)}.
     */
    public static double[] loss(double kelvin, double pascals, double airKelvin, double area) {
        if (area <= 0 || kelvin <= airKelvin) return new double[]{0, 0};
        double watts = U * area * (kelvin - airKelvin);
        if (kelvin > Boiler.boiling(Math.max(1, pascals)) + 0.5) return new double[]{watts, 0};
        return new double[]{watts, watts / Boiler.latent(kelvin)};
    }

    /** A pipe's outside (m²): a run of it so long (m) and so wide (m). */
    public static double area(double length, double bore) {
        return Math.PI * bore * length;
    }
}
