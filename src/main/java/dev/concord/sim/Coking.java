package dev.concord.sim;

/**
 * A beehive coke oven's rules (the owner's design, 2026-12-10, after the kiln): a chamber walled in
 * anything that won't burn (Kiln.scan's: its coal beds stand where a kiln's logs do, its coke beds
 * where the charred stacks do, its door where a vent does), a top in its roof with a flue over it, a
 * door low in its wall. Coal levelled on the floor in beds; lit (or set off by walls still hot from the
 * last charge), the coking front works down through the bed from the top, faster the hotter it is,
 * driving off the coal's volatile matter, which burns in the dome with the air the door lets in and
 * heats it. What's left is coke: the coal's fixed carbon and ash, less what air past the volatiles
 * burnt (a beehive gives some 60% of its coal as coke; a by-product oven, which burns none, 70 to 75%).
 * Bituminous coal only: lignite crumbles and anthracite won't soften. Its walls are a body of their
 * own, holding the heat from one charge to the next. Pure: the game hands it the air and the
 * temperatures, it hands back the heat, the gas and the masses.
 */
public final class Coking {
    private Coking() {
    }

    /** Coal a bed holds (items), and what an item of coal and of coke is (kg: the fuel table's). */
    public static final int FULL = 16;
    public static final double COAL_KG = 1, COKE_KG = 1;
    /** Bituminous coal as charged, shares of it: water, and volatile matter (the fuel table's). */
    public static final double MOISTURE = 0.05, VOLATILES = 0.32;

    /**
     * The coking front: the share of a full bed's depth it works through a second at T0 (1/1000 at
     * 800 °C, about as hot as a flue draws one: a full bed in under a game day, softened from two), rising with temperature as E/R;
     * nothing under FROM (350 °C, where the coal softens). A shallower bed is through sooner.
     */
    private static final double RATE = 1 / 1000.0, T0 = 1073.15, E_R = 6_000, FROM = 623.15;
    /** Heat of the volatiles burning (J/kg: the coal's less its fixed carbon's share) and the air a kg takes (kg). */
    private static final double VOLATILE_HEAT = 30e6, VOLATILE_AIR = 10;
    /** Coke (or coal's fixed carbon) burning: J/kg, and kg of air a kg. */
    private static final double COKE_HEAT = 29e6, COKE_AIR = 10;
    /** The share of the door's air that meets the gas in the dome (an open dome mixes better than a packed kiln). */
    private static final double MIXING = 0.8;
    /** Heat water takes to boil off (J/kg), where it boils (K), and what's outside (K). */
    public static final double LATENT = 2.44e6, BOILS = 373.15, OUTSIDE = 288.15;
    /** Heat a kg holds a kelvin (J/kgK): coal's volatiles, coke, water. */
    private static final double COAL_CP = 1300, COKE_CP = 1100, WATER_CP = 4186;
    /** Done once the front's this far through (the flame over the bed dies down). */
    public static final double DONE_AT = 0.97;
    /** Coke drawn hotter than HOT (200 °C) unquenched catches in the air: the share of it lost. */
    public static final double HOT = 473.15, FLARES = 0.2;
    /**
     * The walls, a face of them each (softened: a real dome is tonnes of brick, days to heat and to
     * cool): the J/K of their hot inner part, the W/K through them to the air outside, and the W/K
     * between them and the chamber (radiation from the dome, the bed lying on the floor).
     */
    public static final double WALL_HEAT = 10e3, WALL_LOSS = 6, WALL_LINK = 50;
    /** Walls this hot when a charge is in light it by themselves (K: 600 °C). */
    public static final double IGNITES = 873.15;
    /**
     * The door's gap wide open (a slot along its top, twice a kiln vent's area: Kiln.VENT_LOSS on its
     * own area), and the door opened right up (a doorway).
     */
    public static final double GAP_LOSS = Kiln.VENT_LOSS / 4, OPEN_LOSS = 1;
    /** Air a lit charge draws through its door by itself (kg/s, the gap wide open), whatever its flue does. */
    public static final double KINDLES = 0.02;
    /**
     * While it cokes only the top of the bed burns, however much air gets past the gas (kg/s at most:
     * under a megawatt; what lights a cold charge). Once it's hot, the gas coming off wants more air
     * than the door lets in (a beehive's smoke), so none's left for the coke: its burner has nothing to
     * tend, and only lutes the door when it's done.
     */
    public static final double CATCHING = 0.03;

    /** Not lit; coking; done (its beds are coke, hot until drawn or quenched); gone out (opened, or smothered). */
    public enum Phase { UNLIT, BURNING, DONE, OUT }

    /** What's kept for an oven (ConcordData): coal a bed when it was last lit, and whether it's charged again as soon as it's drawn. */
    public record Setting(int bed, boolean keepGoing) {
        public static final Setting NONE = new Setting(FULL, true);

        public Setting with(int perBed) {
            return new Setting(Math.max(1, Math.min(FULL, perBed)), keepGoing);
        }

        public Setting going(boolean on) {
            return new Setting(bed, on);
        }
    }

    /** The air its charge gets (kg/s): what the flue draws through its doors, or the fire's own pull if that's more. */
    public static double air(double drawn, int doors, double gap) {
        return Math.max(drawn, KINDLES * doors * gap);
    }

    /** Its doors' loss coefficient together: one opened right up, or their gaps so far open (never quite shut: a luted door still breathes). */
    public static double doorLoss(int doors, double gap, boolean opened) {
        if (opened) return OPEN_LOSS;
        double a = Math.max(0.01, doors * gap);
        return GAP_LOSS / (a * a);
    }

    /** The share of a full bed's depth the front works through a second at a temperature (K). */
    public static double rate(double kelvin) {
        if (kelvin < FROM) return 0;
        return Math.min(0.02, RATE * Math.exp(-E_R * (1 / kelvin - 1 / T0)));
    }

    /** Heat its walls give the chamber (W; negative: they take it), so many faces at wallK, the chamber at kelvin. */
    public static double fromWalls(int faces, double wallK, double kelvin) {
        return faces * WALL_LINK * (wallK - kelvin);
    }

    /** Its walls' temperature a while on (s): warmed by the chamber, cooled by the air outside. */
    public static double walls(int faces, double wallK, double kelvin, double outside, double seconds) {
        if (faces <= 0) return outside;
        double flow = faces * WALL_LINK * (kelvin - wallK) - faces * WALL_LOSS * (wallK - outside);
        return wallK + seconds * flow / (faces * WALL_HEAT);
    }

    /** Water it takes to quench a chamber (kg): its heat over the boil, J/K at kelvin, boiled off, the water warmed from outside first. */
    public static double quench(double kelvin, double capacity) {
        if (kelvin <= BOILS) return 0;
        return (kelvin - BOILS) * capacity / (LATENT + WATER_CP * (BOILS - OUTSIDE));
    }

    /**
     * An oven's charge (kept by the game): its phase, what it holds (kg: the coal it was lit with, its
     * water, the volatiles still in it, the solid left: fixed carbon and ash, coke as it goes), how
     * deep its beds are (a share of a full one), how far the front's got; and the last
     * second's heat (W, given over the next), gas (kg/s up its flue), solid burnt (kg) and volatiles
     * given off (kg/s).
     */
    public static final class Burn {
        public Phase phase = Phase.UNLIT;
        public double coal0, water, water0, volatiles, solid, depth = 1, coked;
        /** Quenched since it was done: wet coke, drawn without catching and burning no more. */
        public boolean quenched;
        public double heat, gas, burnt, released;

        /** Lit with so many coal (items) in beds so deep (coal a bed, of FULL); gone out, it carries on with what it had. */
        public void light(int coal, double perBed) {
            if (phase != Phase.OUT) {
                coal0 = coal * COAL_KG;
                water = water0 = coal0 * MOISTURE;
                volatiles = coal0 * VOLATILES;
                solid = coal0 * (1 - MOISTURE - VOLATILES);
                depth = Math.max(1.0 / FULL, Math.min(1, perBed / FULL));
                coked = 0;
                quenched = false;
            }
            phase = Phase.BURNING;
        }

        /** Opened while it cokes (a gap in its walls, or smothered): it goes out. */
        public void out() {
            if (phase != Phase.BURNING) return;
            phase = Phase.OUT;
            heat = gas = released = 0;
        }

        /** Its beds drawn: empty, ready to charge again. */
        public void emptied() {
            phase = Phase.UNLIT;
            coal0 = water = water0 = volatiles = solid = coked = heat = gas = burnt = released = 0;
            depth = 1;
            quenched = false;
        }

        /** J/K its charge holds (the chamber's air and walls are the game's). */
        public double capacity() {
            return volatiles * COAL_CP + solid * COKE_CP + water * WATER_CP;
        }

        /** Whole coke it would give now. */
        public int items() {
            return (int) Math.floor(solid / COKE_KG + 1e-9);
        }

        /** How far it's got, 0 to 1. */
        public double progress() {
            if (phase == Phase.DONE) return 1;
            return Math.max(0, Math.min(1, coked / DONE_AT));
        }

        /** Still boiling off its water. */
        public boolean drying() {
            return phase == Phase.BURNING && water > 0.02 * water0;
        }

        /**
         * A second at a temperature (K) with the air its door lets in (kg): coking, it gives off its
         * volatiles as the front goes down, and they burn with the air; air past them burns the solid
         * (the lit coal before there are volatiles, the coke after). Done and hot, air at it burns the coke.
         */
        public void step(double kelvin, double air, double seconds) {
            heat = gas = burnt = released = 0;
            if (seconds <= 0 || solid <= 0) return;
            double mixed = Math.max(0, air) * MIXING * seconds, rel = 0;
            if (phase == Phase.BURNING) {
                double front = Math.min(1 - coked, rate(kelvin) / depth * seconds);
                coked += front;
                rel = Math.min(volatiles, coal0 * VOLATILES * front);
                volatiles -= rel;
                released = rel / seconds;
                double vol = Math.min(rel, mixed / VOLATILE_AIR);
                heat += vol * VOLATILE_HEAT;
                mixed -= vol * VOLATILE_AIR;
            } else if (phase != Phase.DONE || quenched || kelvin <= HOT) {
                return;
            }
            if (mixed > 0) {
                double c = Math.min(solid, mixed / COKE_AIR);
                if (phase == Phase.BURNING) c = Math.min(c, CATCHING * seconds);
                solid -= c;
                burnt = c;
                heat += c * COKE_HEAT;
            }
            gas = (rel + burnt) / seconds;
            heat /= seconds;
        }

        /** Its water boils off while it's over BOILS (as Kiln.Burn's): the temperature it's left at, and the steam (kg). */
        public double[] boil(double kelvin, double capacity) {
            if (water <= 0 || kelvin <= BOILS) return new double[]{kelvin, 0};
            double over = (kelvin - BOILS) * capacity;
            double steam = Math.min(water, over / LATENT);
            water -= steam;
            return new double[]{BOILS + (over - steam * LATENT) / capacity, steam};
        }

        /** Its second: done once the front's through (the flame over the bed dies down; the door's luted). */
        public void settle() {
            if (phase == Phase.BURNING && coked >= DONE_AT) phase = Phase.DONE;
        }

        /** The door's gap as the flue network sees it: open while it cokes, luted once it's done or out. */
        public double gap() {
            return phase == Phase.BURNING ? 1 : 0;
        }

        /**
         * One of its coke beds drawn, so many left with this one (the last takes what's left): the coke
         * it gives, a share lost if it's drawn hot. The last drawn, it's empty.
         */
        public int draw(int beds, double kelvin) {
            int have = items();
            int give = beds <= 1 ? have : Math.min(have, (int) Math.round(have / (double) beds));
            solid = Math.max(0, solid - give * COKE_KG);
            if (kelvin > HOT && !quenched) give = (int) Math.round(give * (1 - FLARES));
            if (beds <= 1) emptied();
            return give;
        }
    }
}
