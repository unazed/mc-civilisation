package dev.concord.sim.flows;

/**
 * A fuel as a fire burns it (agreed design, 2026-12-03): its heating value (MJ a kg, dry), how
 * much an item weighs (kg), its moisture, volatile matter and ash (mass fractions), sulphur, the
 * air a kg needs to burn (kg) and the temperature it lights at (°C). Moisture costs heat (the
 * water's boiled off, 2.44 MJ a kg); volatile fuels (and charcoal, which
 * lights low) kindle from cold; the rest need a hot fire.
 */
public record Fuel(String id, double mjPerKg, double mass, double moisture, double volatiles, double ash, double sulphur,
                   double airPerKg, double ignitionC) {
    /** Heat a water's evaporation takes (MJ/kg). */
    public static final double LATENT = 2.44;
    /** What burns for 1600 furnace ticks (a coal), for fuels without data: 28 MJ as it is (effective()), a 1 kg item. */
    public static final double MJ_PER_COAL = 28, COAL_TICKS = 1600;
    /** The moisture a fuel without data is taken to have (wood's, air-dried). */
    private static final double PLAIN_MOISTURE = 0.1;

    /** Heat a kg gives as it is, wet (MJ). */
    public double effective() {
        return Math.max(0, mjPerKg * (1 - moisture) - LATENT * moisture);
    }

    /** Lights from cold (with kindling): enough volatile matter to catch, or it lights low (charcoal). */
    public boolean kindles() {
        return volatiles >= 0.3 || ignitionC <= 360;
    }

    /**
     * A fuel with no data, from its vanilla burn time: a 1 kg item burning like wood. Its burn time
     * says what it gives as it is, so its dry heating value is worked back from that through its moisture.
     */
    public static Fuel fromBurnTicks(String id, int ticks) {
        double gives = ticks / COAL_TICKS * MJ_PER_COAL;
        return new Fuel(id, (gives + LATENT * PLAIN_MOISTURE) / (1 - PLAIN_MOISTURE), 1, PLAIN_MOISTURE, 0.6, 0.02, 0, 7, 300);
    }

    /**
     * The air a grate needs over what the fuel's burning takes itself (airPerKg), as a share of it.
     * Air and fuel never mix perfectly on a grate, so some passes through unburnt: real ones run 50%
     * to 100% over; the low end here. It leaves by the flue with the rest, cooling the flue gas.
     */
    public static final double EXCESS_AIR = 0.5;

    /**
     * Burning for a while: as fast as the air allows (kg of air a second, the excess a grate needs
     * with it), no more than what's on the grate; the heat it gives (J) and the ash it leaves (kg).
     */
    public record Burn(double burnt, double heat, double ash) {
        public static final Burn NONE = new Burn(0, 0, 0);
    }

    public Burn burn(double onGrate, double air, double seconds) {
        if (onGrate <= 0 || air <= 0 || seconds <= 0) return Burn.NONE;
        double burnt = Math.min(onGrate, air / (airPerKg * (1 + EXCESS_AIR)) * seconds);
        return new Burn(burnt, burnt * effective() * 1e6, burnt * ash);
    }
}
