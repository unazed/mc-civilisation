package dev.concord.sim.flows;

import java.util.List;

/**
 * What flows in a network. A liquid's density is fixed (it's squeezed only by its bulk modulus); a
 * gas is ideal: its density is p / (R T), so hot gas is light, which is where a chimney's draught
 * comes from. Viscosity (Pa·s) sets friction; specific heat (J/(kg·K)) carries heat with the flow.
 * carries: what can ride along in it as a share of its mass (salt in water, smoke in flue gas), each
 * carried with the flow and mixed by mass where streams meet; the first is share 0. Boiling and
 * freezing points (K; NaN where it doesn't matter). Fluids beyond the built-in ones come from data.
 */
public record Fluid(String name, boolean gas, double density, double gasConstant, double viscosity, double specificHeat, double bulkModulus,
                    List<String> carries, double boilsK, double freezesK) {
    public static final double G = 9.80665, ATMOSPHERE = 101_325, AIR_R = 287.05, AMBIENT = 288.15;

    public Fluid {
        carries = List.copyOf(carries);
    }

    public static Fluid liquid(String name, double density, double viscosity, double specificHeat, double bulkModulus) {
        return liquid(name, density, viscosity, specificHeat, bulkModulus, List.of(), Double.NaN, Double.NaN);
    }

    public static Fluid liquid(String name, double density, double viscosity, double specificHeat, double bulkModulus,
                               List<String> carries, double boilsK, double freezesK) {
        return new Fluid(name, false, density, 0, viscosity, specificHeat, bulkModulus, carries, boilsK, freezesK);
    }

    public static Fluid gas(String name, double gasConstant, double viscosity, double specificHeat) {
        return gas(name, gasConstant, viscosity, specificHeat, List.of());
    }

    public static Fluid gas(String name, double gasConstant, double viscosity, double specificHeat, List<String> carries) {
        return new Fluid(name, true, 0, gasConstant, viscosity, specificHeat, 0, carries, Double.NaN, Double.NaN);
    }

    /** Water: salt in it (sea water), ammonia (a coke oven's liquor), silt (a washing table's tailings: sim/flows/Silt). */
    public static final Fluid WATER = liquid("water", 1000, 1.0e-3, 4186, 2.2e9, List.of("salt", "ammonia", "silt"), 373.15, 273.15);
    public static final Fluid AIR = gas("air", AIR_R, 1.8e-5, 1005, List.of("smoke"));
    /**
     * Flue gas: hot air with smoke and the products of burning in it. It's mostly air (about 15 parts
     * to one of fuel) and weighs as air does at a temperature, so a cold flue, which is full of air,
     * draws nothing: only heat makes a draught. Its heat is its own: 1200 J/(kg·K), flue gas's between
     * a chimney's 300 °C and a fire's 1300 (air's 1005 put a fire with nothing to heat near 1850 °C).
     */
    public static final Fluid FLUE = gas("flue", AIR_R, 2.5e-5, 1200, List.of("smoke"));
    /** Steam (steam slice 3): water vapour, an ideal gas in the pipes (R = 461.5 J/(kg·K), about 2 kJ/(kg·K) at a boiler's temperatures). */
    public static final Fluid STEAM = gas("steam", 461.5, 1.4e-5, 2010);
    /**
     * Coal gas (the by-product oven, 2026-12-10): hydrogen and methane mostly, R = 777 J/(kg·K) (some
     * 11 g a mole), about 2.8 kJ/(kg·K). Raw off an oven it carries tar fog, ammonia and water vapour,
     * which a condenser takes out of it.
     */
    public static final Fluid COAL_GAS = gas("coal_gas", 777, 1.2e-5, 2800, List.of("tar", "ammonia", "water"));
    /** Coal tar: thick and black, 1180 kg/m³ (its viscosity softened from a warm tar's tenth of a Pa·s to a twentieth). */
    public static final Fluid TAR = liquid("tar", 1180, 0.05, 1600, 1.5e9);
    /**
     * A tar still's cuts (sim/TarStill), lightest first: light oil (benzene, toluene) a little lighter
     * than water and thin; carbolic oil (phenol, naphthalene), creosote and anthracene oil heavier and
     * thicker, each up the boiling range.
     */
    public static final Fluid LIGHT_OIL = liquid("light_oil", 950, 1.0e-3, 1800, 1.5e9);
    public static final Fluid CARBOLIC_OIL = liquid("carbolic_oil", 1010, 5.0e-3, 1800, 1.5e9);
    public static final Fluid CREOSOTE = liquid("creosote", 1060, 0.01, 1800, 1.5e9);
    public static final Fluid ANTHRACENE_OIL = liquid("anthracene_oil", 1100, 0.03, 1800, 1.5e9);

    /** Density at a pressure and temperature (a liquid's doesn't change). */
    public double density(double pressure, double temperature) {
        return gas ? pressure / (gasConstant * temperature) : density;
    }

    /** Which share a carried thing is (−1: it doesn't carry it). */
    /**
     * Whether something a liquid carries goes off with its vapour when it boils (ammonia), or stays in
     * what's left, which gets stronger in it (salt, silt: anything that isn't named here). The one
     * fact every evaporator asks (a boiler's drum, the solar still): a new thing carried is a name
     * here or it isn't.
     */
    public static boolean boilsOff(String what) {
        return BOILS_OFF.contains(what);
    }

    private static final java.util.Set<String> BOILS_OFF = java.util.Set.of("ammonia");

    public int share(String what) {
        return carries.indexOf(what);
    }

    /** How many shares a network of it tracks (at least one, so smoke(…) always answers). */
    public int shares() {
        return Math.max(1, carries.size());
    }
}
