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
    /**
     * What the sun puts in for each kilogram given (J/kg): water's heat of drying off at the air's
     * usual warmth, so a pan that warm gives exactly its rate (a warmer one a little more).
     */
    public static final double LATENT = Parcel.of("water", 1, Fluid.AMBIENT).latent();

    /**
     * What's in it: the pan's water with all it carries, the salt crusted out (kg), and the
     * distillate kept. The parcels do the sums ({@link Parcel}): the sun's heat dries water off the
     * pan under the boil, what stays stays and what boils off goes with the vapour, and the glass
     * takes that heat back out of it.
     */
    public record State(Parcel pan, double crust, Parcel kept) {
        /** From kilograms: water, the salt dissolved in it, the crust, the distillate. */
        public State(double water, double salt, double crust, double fresh) {
            this(brine(water, salt), crust, Parcel.of("water", fresh, Fluid.AMBIENT));
        }

        /** The pan's water itself (kg), without what it carries. */
        public double water() {
            double carried = 0;
            for (double s : pan.shares()) carried += s;
            return pan.kg() * Math.max(0, 1 - carried);
        }

        /** The salt dissolved in it (kg). */
        public double salt() {
            return pan.kg() * pan.share(SALT);
        }

        /** The distillate kept (kg). */
        public double fresh() {
            return kept.kg();
        }
    }

    private static final int SALT = Fluid.WATER.share("salt");

    private static Parcel brine(double water, double salt) {
        double kg = Math.max(0, water) + Math.max(0, salt);
        return Parcel.of("water", kg, Fluid.AMBIENT).carrying(SALT, kg <= 0 ? 0 : Math.max(0, salt) / kg, Fluid.WATER.shares());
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
        double room = HOLDS - s.fresh();
        double joules = rate(sun, warmth) * Math.max(0, seconds) * LATENT;
        Parcel pan = s.pan(), kept = s.kept();
        if (joules > 0 && room > 0 && s.water() > 0) {
            // Drying off under the boil: the pan under the pressure its own vapour stands at.
            Parcel wet = pan.saturated();
            joules = Math.min(joules, s.water() * wet.latent()); // a pan dries: the sun on a dry one does nothing
            Parcel.Change dried = wet.heated(joules);
            if (dried.vapour().kg() > room) { // nowhere for more to go: only the sun that much takes
                joules *= room / dried.vapour().kg();
                dried = wet.heated(joules);
            }
            // The glass takes the same heat back out: the vapour runs down it as water, carrying what went over with it.
            Parcel.Change ran = dried.vapour().cooled(dried.vapour().toCondense());
            pan = dried.liquid().at(pan.pascals());
            kept = kept.plus(ran.liquid().at(kept.pascals()));
        }
        // Salt past what the water left can hold crusts out.
        State now = new State(pan, s.crust(), kept);
        double over = now.salt() - SATURATED * now.water();
        if (over > 1e-15) {
            double kg = pan.kg() - over;
            double[] shares = java.util.Arrays.copyOf(pan.shares(), Fluid.WATER.shares());
            for (int i = 0; i < shares.length; i++) shares[i] = kg <= 1e-12 ? 0 : (pan.kg() * shares[i] - (i == SALT ? over : 0)) / kg;
            now = new State(new Parcel("water", kg <= 1e-12 ? 0 : kg, pan.kelvin(), pan.pascals(), shares), s.crust() + over, kept);
        }
        return now;
    }

    /** Water poured into the pan (kg, with so much salt in it): as much as fits; the state after. */
    public static State fill(State s, double water, double salt) {
        return fill(s, brine(water, salt));
    }

    /** Water poured into the pan, with all it carries. */
    public static State fill(State s, Parcel water) {
        return new State(s.pan().plus(water.at(s.pan().pascals())), s.crust(), s.kept());
    }

    /** The room its pan has for more water (kg). */
    public static double room(State s) {
        return Math.max(0, PAN - s.water());
    }
}
