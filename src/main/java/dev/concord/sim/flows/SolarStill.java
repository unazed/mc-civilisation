package dev.concord.sim.flows;

/**
 * A solar still: a shallow pan of water under glass, a square metre of it. The sun evaporates the
 * water, which runs down the glass as fresh water; the salt stays in the pan, and once the brine can
 * hold no more it crusts out. It gives by the sun's height, the place's warmth and the sky (a fifth
 * under rain cloud, nothing under a roof or by night), and stops when its distillate has nowhere to
 * go. The numbers are softened: about three times a real still's day. Plain Java, unit tested.
 */
public final class SolarStill {
    private SolarStill() {
    }

    /** The water its pan holds and the distillate it keeps until it's drawn off (kg). */
    public static final double PAN = 20, HOLDS = 10;
    /** What it gives at noon in a temperate place (kg/s): 2 L a game hour, about 15 L over a day. */
    public static final double PEAK = 0.04;
    /** The salt water holds dissolved (kg a kg of water): past it the salt crusts out. */
    public static final double SATURATED = 0.36;
    /** The sun under rain cloud, as a share of a clear sky's. */
    public static final double OVERCAST = 0.2;
    /** Water's latent heat (J/kg): what the sun puts in for each kilogram given. */
    public static final double LATENT = 2.26e6;

    /** What's in it (kg): the pan's water, the salt dissolved in it, the salt crusted out, and the distillate kept. */
    public record State(double water, double salt, double crust, double fresh) {
    }

    /** The sun's strength, 0 to 1, by the time of day (ticks: 0 sunrise, 6000 noon, 12000 sunset) and the sky. */
    public static double sun(long dayTime, boolean raining, boolean seesSky) {
        long t = Math.floorMod(dayTime, 24000L);
        if (!seesSky || t >= 12000) return 0;
        return Math.sin(Math.PI * t / 12000.0) * (raining ? OVERCAST : 1);
    }

    /** How much a place's temperature helps (the game's: 0 frozen, 0.8 temperate, 2 desert): half in the cold to 1.75 in a desert. */
    public static double warmth(double heat) {
        return Math.max(0.5, Math.min(1.75, 0.5 + 0.625 * heat));
    }

    /** What it gives now (kg/s), with water in the pan and room for the distillate. */
    public static double rate(double sun, double warmth) {
        return PEAK * Math.max(0, Math.min(1, sun)) * Math.max(0, warmth);
    }

    /** Some seconds of sun: water leaves the pan for the distillate, as far as either goes, and salt past what's left can hold crusts out. */
    public static State step(State s, double sun, double warmth, double seconds) {
        double gone = Math.max(0, Math.min(rate(sun, warmth) * Math.max(0, seconds), Math.min(s.water(), HOLDS - s.fresh())));
        double water = s.water() - gone, salt = s.salt(), crust = s.crust();
        double over = salt - SATURATED * water;
        if (over > 0) {
            salt -= over;
            crust += over;
        }
        return new State(water, salt, crust, s.fresh() + gone);
    }

    /** Water poured into the pan (kg, with so much salt in it): as much as fits; the state after. */
    public static State fill(State s, double water, double salt) {
        return new State(s.water() + Math.max(0, water), s.salt() + Math.max(0, salt), s.crust(), s.fresh());
    }

    /** The room its pan has for more water (kg). */
    public static double room(State s) {
        return Math.max(0, PAN - s.water());
    }
}
