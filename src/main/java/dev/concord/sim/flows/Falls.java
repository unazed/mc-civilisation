package dev.concord.sim.flows;

import java.util.List;

/**
 * Something a gas carries falling out of it as it cools: a fact of the gas, kept with it (the
 * owner's rule, 2026-12-11: the rules live with the fluid, a {@link Parcel} enforces them). Two
 * kinds. By a range: a fog that settles out between two temperatures (tar out of raw coal gas, all
 * in above 400 °C, all out by 30 °C), giving up so much heat a kilogram. Or saturated: the vapour
 * of a liquid (water), which the gas holds only as much of as that liquid's vapour pressure allows
 * at its temperature and pressure, the rest coming down as the liquid with its own heat of
 * condensing. takes: what else the gas carries that goes down dissolved in it, in proportion
 * (ammonia in the water: the liquor).
 */
public record Falls(String carried, String into, double fromK, double toK, double latent, List<String> takes) {
    public Falls {
        takes = List.copyOf(takes);
    }

    /** A fog settling out between two temperatures (K), giving up so much heat (J/kg). */
    public static Falls between(String carried, String into, double fromK, double toK, double latent) {
        return new Falls(carried, into, fromK, toK, latent, List.of());
    }

    /** A liquid's vapour, held as far as the gas is saturated with it, taking these down with it. */
    public static Falls saturated(String carried, String into, List<String> takes) {
        return new Falls(carried, into, Double.NaN, Double.NaN, 0, takes);
    }

    public boolean saturated() {
        return Double.isNaN(fromK);
    }

    /** By a range: the share of it still in the gas at a temperature (K). */
    public double left(double kelvin) {
        return Math.max(0, Math.min(1, (kelvin - toK) / (fromK - toK)));
    }
}
