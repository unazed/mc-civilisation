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
    private static final double RATE = 1 / 1000.0, T0 = 1073.15, E_R = 6_000;
    public static final double FROM = 623.15;
    /** Heat of the volatiles burning (J/kg: the coal's less its fixed carbon's share) and the air a kg takes (kg). */
    private static final double VOLATILE_HEAT = 30e6, VOLATILE_AIR = 10;
    /** Coke (or coal's fixed carbon) burning: J/kg, and kg of air a kg. */
    private static final double COKE_HEAT = 29e6, COKE_AIR = 10;
    /** The share of the door's air that meets the gas in the dome (an open dome mixes better than a packed kiln). */
    private static final double MIXING = 0.8;
    /** Heat water takes to boil off (J/kg), where it boils (K), and what's outside (K). */
    public static final double LATENT = Kiln.LATENT, BOILS = 373.15, OUTSIDE = 288.15;
    /**
     * The least a charge's water takes to boil off (s): heat only gets into wet coal so fast, so coal
     * thrown into an oven already hot dries over a minute, not in a flash (softened: an oven's charge
     * steams for hours). Without it a hot oven's whole charge of water left in its first second: 7 kg
     * of steam at once, ninety times the gas it makes after.
     */
    public static final double DRIES = 60;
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

    /**
     * A by-product oven (the owner's design, 2026-12-10): an offtake in its roof, its door sealed once
     * its walls are hot. No air meets the charge, so none of it burns: its volatiles leave by the
     * offtake as raw gas, and heating walls burning gas heat the oven through its walls. Shares of the
     * volatiles that are tar, ammonia and the water the coking makes (with the coal's own water, the
     * liquor); the rest is the gas itself (coal gas, the light oils in it). Of a tonne of coal: some
     * 180 kg of gas, 35 of tar, 2.5 of ammonia, 150 of liquor's water.
     */
    /**
     * A sealed oven's front goes this much faster than a beehive's: its charge is heated through the
     * walls all round it rather than from the dome over it (a by-product oven's slot was coked in some
     * 17 hours to a beehive's 48 to 72).
     */
    public static final double SEALED_PACE = 2.5;
    public static final double TAR = 0.035 / VOLATILES, AMMONIA = 0.0025 / VOLATILES, FORMED_WATER = 0.1025 / VOLATILES;
    /**
     * Low-temperature coking (the owner's choice, 2026-12-10; the Coalite process): a sealed oven held
     * at LOW_HOLD (600 °C: its heating walls go out over it) drives off only LOW_DRIVEN of the volatiles,
     * and of a tonne of coal gives some 90 kg of tar (2.5 times as much), half the gas, 60 of water and
     * 1.5 of ammonia. What's left is semi-coke, counted as coke at LOW_COKE of the yield (it's softer).
     * Slower at 600 °C, softened: LOW_PACE makes up most of it (a charge about half as long again).
     */
    public static final double LOW_HOLD = 873.15, LOW_DRIVEN = 0.75, LOW_COKE = 0.9, LOW_PACE = 1.5;
    private static final double LOW_VOL = VOLATILES * LOW_DRIVEN;
    public static final double LOW_TAR = 0.09 / LOW_VOL, LOW_AMMONIA = 0.0015 / LOW_VOL, LOW_FORMED_WATER = 0.06 / LOW_VOL;

    /** Of the volatiles a sealed oven drives off: the shares that are tar, ammonia and water (the rest is gas), high or low. */
    public static double[] shares(boolean low) {
        return low ? new double[]{LOW_TAR, LOW_AMMONIA, LOW_FORMED_WATER} : new double[]{TAR, AMMONIA, FORMED_WATER};
    }

    /** What a sealed oven makes of so much coal (kg), high or low: {coke kg, gas, tar, liquor (its water and ammonia, the coal's own water too)}. */
    public static double[] yields(double coalKg, boolean low) {
        double vol = coalKg * VOLATILES * (low ? LOW_DRIVEN : 1);
        double[] s = shares(low);
        return new double[]{coalKg * (1 - MOISTURE - VOLATILES) * (low ? LOW_COKE : 1), vol * (1 - s[0] - s[1] - s[2]), vol * s[0],
                vol * (s[1] + s[2]) + coalKg * MOISTURE};
    }
    /** Coal gas burning: J/kg (about 17 MJ a cubic metre) and the kg of air a kg takes. */
    public static final double GAS_HEAT = 32e6, GAS_AIR = 10;
    /** Raw gas's heat (J/kgK), carried off out of the chamber by the offtake. */
    public static final double RAW_CP = dev.concord.sim.flows.Fluid.COAL_GAS.specificHeat(); // the one the pipes carry it at (it was its own 2500)
    /**
     * A heating wall: the most gas its burner passes (kg/s: some 300 kW), its flame's J/K, the W/K
     * between its flame and the oven's walls it's set in, and what lets the air in to its burner (as
     * a door's gap: Kiln.VENT_LOSS on its own area). It lights on walls hot enough (IGNITES).
     */
    public static final double BURNER = 0.01, FLAME_HEAT = 5e3, FLAME_LINK = 700, AIR_PORT_LOSS = Kiln.VENT_LOSS / 2;

    /** Gas a heating wall burns (kg/s): what's piped to it, as far as its air goes. */
    public static double burns(double gas, double air) {
        return Math.max(0, Math.min(gas, Math.max(0, air) / GAS_AIR));
    }

    /**
     * Raw gas leaving a sealed oven by its offtake: volatiles (kg/s) not burnt, and steam (kg/s) off
     * its charge's water. Returns kg/s, then its shares of tar, ammonia and water.
     */
    public static double[] raw(double volatiles, double steam) {
        return raw(volatiles, steam, false);
    }

    /** As above, coked high or low. */
    public static double[] raw(double volatiles, double steam, boolean low) {
        double v = Math.max(0, volatiles), w = Math.max(0, steam), m = v + w;
        if (m <= 0) return new double[]{0, 0, 0, 0};
        double[] s = shares(low);
        return new double[]{m, v * s[0] / m, v * s[1] / m, (v * s[2] + w) / m};
    }

    /** Not lit; coking; done (its beds are coke, hot until drawn or quenched); gone out (opened, or smothered). */
    public enum Phase { UNLIT, BURNING, DONE, OUT }

    /**
     * What's kept for an oven (ConcordData): coal a bed when it was last lit, whether it's charged again
     * as soon as it's drawn, and whether it cokes low (sealed, from its next charge).
     */
    public record Setting(int bed, boolean keepGoing, boolean low) {
        public static final Setting NONE = new Setting(FULL, true, false);

        public Setting with(int perBed) {
            return new Setting(Math.max(1, Math.min(FULL, perBed)), keepGoing, low);
        }

        public Setting going(boolean on) {
            return new Setting(bed, on, low);
        }

        public Setting coking(boolean lowOn) {
            return new Setting(bed, keepGoing, lowOn);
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
        return walls(faces, wallK, kelvin, outside, 0, seconds);
    }

    /** As above, given heat (W) besides: a by-product oven's heating walls. */
    public static double walls(int faces, double wallK, double kelvin, double outside, double given, double seconds) {
        if (faces <= 0) return outside;
        double flow = faces * WALL_LINK * (kelvin - wallK) - faces * WALL_LOSS * (wallK - outside) + given;
        return wallK + seconds * flow / (faces * WALL_HEAT);
    }

    /** Water it takes to quench a chamber (kg): its heat over the boil, J/K at kelvin, boiled off, the water warmed from outside first. */
    public static double quench(double kelvin, double capacity) {
        return quench(kelvin, capacity, OUTSIDE);
    }

    /** As above, with water this warm (K): warmer water takes less heat coming to the boil, so more of it. */
    public static double quench(double kelvin, double capacity, double waterKelvin) {
        if (kelvin <= BOILS) return 0;
        return (kelvin - BOILS) * capacity / (LATENT + WATER_CP * Math.max(0, BOILS - waterKelvin));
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
        /** Of the volatiles given off last second, what no air burnt (kg/s): smoke up a beehive's flue, a by-product oven's raw gas. */
        public double unburnt;
        /** How much faster than a beehive's its front goes: a sealed oven's charge is heated through its walls on every side (SEALED_PACE). */
        public double pace = 1;
        /** Coked low (LOW_HOLD): set when it's lit. */
        public boolean low;

        /** Lit with so many coal (items) in beds so deep (coal a bed, of FULL); gone out, it carries on with what it had. */
        public void light(int coal, double perBed) {
            light(coal, perBed, false);
        }

        /** As above, coked low or not. */
        public void light(int coal, double perBed, boolean low) {
            if (phase != Phase.OUT) {
                this.low = low;
                coal0 = coal * COAL_KG;
                water = water0 = coal0 * MOISTURE;
                volatiles = coal0 * VOLATILES * (low ? LOW_DRIVEN : 1);
                solid = coal0 * (1 - MOISTURE - VOLATILES) * (low ? LOW_COKE : 1);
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
            heat = gas = released = unburnt = 0;
        }

        /** Its beds drawn: empty, ready to charge again. */
        public void emptied() {
            phase = Phase.UNLIT;
            coal0 = water = water0 = volatiles = solid = coked = heat = gas = burnt = released = unburnt = 0;
            depth = 1;
            quenched = false;
            low = false;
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
            heat = gas = burnt = released = unburnt = 0;
            if (seconds <= 0 || solid <= 0) return;
            double mixed = Math.max(0, air) * MIXING * seconds, rel = 0;
            if (phase == Phase.BURNING) {
                double front = Math.min(1 - coked, rate(kelvin) * pace * (low ? LOW_PACE : 1) / depth * seconds);
                coked += front;
                rel = Math.min(volatiles, coal0 * VOLATILES * (low ? LOW_DRIVEN : 1) * front);
                volatiles -= rel;
                released = rel / seconds;
                double vol = Math.min(rel, mixed / VOLATILE_AIR);
                unburnt = (rel - vol) / seconds;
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

        /** A second of the below. */
        public double[] boil(double kelvin, double capacity) {
            return boil(kelvin, capacity, 1);
        }

        /**
         * Its water boils off while it's over BOILS (as Kiln.Burn's), no faster than DRIES lets it: the
         * temperature it's left at, and the steam (kg). Heat past what its water can take stays in the oven.
         */
        public double[] boil(double kelvin, double capacity, double seconds) {
            if (water <= 0 || kelvin <= BOILS) return new double[]{kelvin, 0};
            double over = (kelvin - BOILS) * capacity;
            double steam = Math.min(Math.min(water, over / LATENT), water0 / DRIES * Math.max(0, seconds));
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
