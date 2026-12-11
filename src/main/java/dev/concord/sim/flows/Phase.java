package dev.concord.sim.flows;

import java.util.List;

/**
 * How a liquid and its vapour turn into each other: a fact of the two fluids, kept in their data
 * (the owner's rule, 2026-12-11: the rules live with the fluid, a {@link Parcel} enforces them).
 * Both fluids name the same one. The curve says where it boils under a pressure ("water": the steam
 * tables' fit in {@link Boiler}; anything else boils at its liquid's boiling point whatever the
 * pressure). latent: the heat of boiling at that point under one atmosphere (J/kg). boilsOff: what
 * the liquid carries that goes over with the vapour (the rest stays in what's left, which gets
 * stronger in it). volatility: how much stronger the vapour is in such a thing than the liquid it
 * came off (ammonia off water near the boil: about ten times).
 */
public record Phase(String liquid, String vapour, String curve, double latent, List<String> boilsOff, double volatility) {
    public Phase {
        boilsOff = List.copyOf(boilsOff);
    }

    /** Water and steam: 2257 kJ/kg at 100 °C; ammonia goes over with the steam. */
    public static final Phase WATER = new Phase("water", "steam", "water", 2.257e6, List.of("ammonia"), 10);
    /** No vapour is more than this much something it carries. */
    public static final double MOST = 0.5;

    /** Where it boils (K) under a pressure (Pa, absolute). */
    public double boiling(double pascals, Fluid liquid) {
        return "water".equals(curve) ? Boiler.boiling(pascals) : liquid.boilsK();
    }

    /** The pressure (Pa, absolute) under which it boils at a temperature (K): what its vapour stands at over the liquid. */
    public double saturation(double kelvin) {
        return "water".equals(curve) ? Boiler.saturation(kelvin) : Fluid.ATMOSPHERE;
    }

    /**
     * The heat of boiling (J/kg) where it boils at this temperature (K): what it is at one
     * atmosphere, less what the liquid's greater heat took getting there (Kirchhoff's rule). So a
     * kilogram holds the same heat whichever way it came to a state: boiled then warmed, or warmed
     * then boiled.
     */
    public double latent(double kelvin, Fluid liquid, Fluid vapour) {
        return latent + (vapour.specificHeat() - liquid.specificHeat()) * (kelvin - liquid.boilsK());
    }

    /** The share of the vapour that's a thing which boils off, coming off liquid with this share of it. */
    public double vapourShare(double liquidShare) {
        return Math.max(0, Math.min(MOST, volatility * liquidShare));
    }
}
