package dev.concord.sim.flows;

/**
 * What flows in a network. A liquid's density is fixed (it's squeezed only by its bulk modulus); a
 * gas is ideal: its density is p / (R T), so hot gas is light, which is where a chimney's draught
 * comes from. Viscosity (Pa·s) sets friction; specific heat (J/(kg·K)) carries heat with the flow.
 */
public record Fluid(String name, boolean gas, double density, double gasConstant, double viscosity, double specificHeat, double bulkModulus) {
    public static final double G = 9.80665, ATMOSPHERE = 101_325, AIR_R = 287.05, AMBIENT = 288.15;

    public static Fluid liquid(String name, double density, double viscosity, double specificHeat, double bulkModulus) {
        return new Fluid(name, false, density, 0, viscosity, specificHeat, bulkModulus);
    }

    public static Fluid gas(String name, double gasConstant, double viscosity, double specificHeat) {
        return new Fluid(name, true, 0, gasConstant, viscosity, specificHeat, 0);
    }

    public static final Fluid WATER = liquid("water", 1000, 1.0e-3, 4186, 2.2e9);
    public static final Fluid AIR = gas("air", AIR_R, 1.8e-5, 1005);
    /** Flue gas: hot air with smoke and the products of burning in it. */
    public static final Fluid FLUE = gas("flue", 290, 2.5e-5, 1100);

    /** Density at a pressure and temperature (a liquid's doesn't change). */
    public double density(double pressure, double temperature) {
        return gas ? pressure / (gasConstant * temperature) : density;
    }
}
