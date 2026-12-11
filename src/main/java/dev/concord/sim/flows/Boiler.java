package dev.concord.sim.flows;

/**
 * A boiler's drum (steam slice 1, the owner's design; pure, tested): its shell's water and the steam
 * over it, one lump at one temperature. Kept as what it holds (kg, water and steam together) and its
 * heat (J over water at 0 °C, the shell's iron with it), so nothing is lost or made crossing 100 °C:
 * the temperature, the steam and the pressure are worked out from those two. Under 100 °C it only
 * warms (the steam room is air, at the outside's pressure); at 100 °C heat goes into driving the air
 * out with steam; past that the water boils on the saturation curve, so its temperature says its
 * pressure. What leaves by its steam valve takes its heat with it, latent and all.
 * <p>
 * A safety valve, if it has one, lifts at its setting and vents what puts it over. A fusible plug,
 * if it has one, sits in the crown (the highest plate over the fire): run the water below it and the
 * crown heats, the plug melts and the steam through it puts the fire out. Without either, the shell
 * goes when its pressure passes what its plates hold, and a dry crown hot from the fire holds less.
 * Numbers are placeholders: a wrought-iron shell, early-Victorian low pressure.
 */
public final class Boiler {
    private Boiler() {
    }

    /** Steam's gas constant (J/(kg·K)), water's heat (J/(kg·K)) and density (kg/m³), 0 °C (K). */
    public static final double STEAM_R = 461.5, WATER_HEAT = 4186, WATER_DENSITY = 1000, ZERO = 273.15;
    /** Water boils at the outside's pressure here (K), and steam stops being steam past this (K). */
    public static final double BOILS = 373.15, CRITICAL = 647.096;
    /** A block of a boiler's hollow: its room for water and steam (m³); a block of plate: its iron's heat (J/K: a square metre of 11 mm wrought iron, 85 kg, the owner's call). */
    public static final double ROOM = 1.0, METAL = 40e3;
    /** What a cold shell holds before it bursts (Pa over the outside). */
    public static final double RATING = 7e5;
    /** A crown plate's heat (J/K) and what it loses to the steam over it once dry (W/K). */
    public static final double CROWN_HEAT = 20e3, CROWN_LOSS = 100;
    /** A fusible plug (tin) melts at this (K: 232 °C). */
    public static final double PLUG_MELTS = 505.15;
    /**
     * Scale: what the drum's water holds dissolved or stirred up in it (a share of the water's mass)
     * before it tells, where it's at its worst, and how much of the fire's heat still gets through
     * then. Softened: sea water (3.5%) is fine as fed and tells once a third of it has boiled away;
     * the worst is a little under where salt comes out of water by itself (26%).
     */
    public static final double FOULS = 0.05, FOULEST = 0.25, FOULED = 0.5;

    /** How much of the heat onto its plates gets through water this strong in what it carries (1 clean, FOULED at worst). */
    public static double scale(double share) {
        if (share <= FOULS) return 1;
        return Math.max(FOULED, 1 - (1 - FOULED) * (share - FOULS) / (FOULEST - FOULS));
    }

    /** The safety valve's settings (Pa over the outside): least, step, most, and where it starts. */
    public static final double VALVE_LEAST = 1e5, VALVE_STEP = 5e4, VALVE_MOST = 6e5, VALVE_SET = 3e5;

    /**
     * Water's vapour pressure (Pa) at a temperature (K): Antoine's equation with NIST's constants for
     * water (mmHg, °C), 1–100 °C and 99–374 °C. Within about 1% of the steam tables over the range a
     * boiler works in (476 kPa at 150 °C against IAPWS-IF97's 476.2).
     */
    public static double saturation(double kelvin) {
        double c = Math.max(1, Math.min(CRITICAL - ZERO, kelvin - ZERO));
        double mmHg = c < 100 ? Math.pow(10, 8.07131 - 1730.63 / (233.426 + c)) : Math.pow(10, 8.14019 - 1810.94 / (244.485 + c));
        return mmHg * 133.322;
    }

    /** The temperature (K) water boils at under a pressure (Pa): the inverse of {@link #saturation}. */
    public static double boiling(double pascals) {
        double mmHg = Math.max(1e-3, pascals / 133.322);
        double c = 1810.94 / (8.14019 - Math.log10(mmHg)) - 244.485;
        if (c < 100) c = 1730.63 / (8.07131 - Math.log10(mmHg)) - 233.426;
        return Math.max(ZERO + 1, Math.min(CRITICAL, c + ZERO));
    }

    /**
     * Water's heat of boiling (J/kg) at a temperature (K): its phase's own ({@link Phase#latent}:
     * 2257 kJ/kg at 100 °C, less what water's greater heat took getting there), so a drum, a
     * condenser and a pipe's wall count a kilogram of steam's heat exactly as a {@link Parcel} does,
     * and what one puts into steam another gets back out of it. 2148 kJ/kg at 150 °C against the
     * steam tables' 2114 (it was Watson's rule, 2090, which no parcel agreed with).
     */
    public static double latent(double kelvin) {
        double t = Math.min(CRITICAL - 1e-6, Math.max(ZERO, kelvin));
        return Phase.WATER.latent(t, Fluid.WATER, Fluid.STEAM);
    }

    /** How much of a cold shell's rating a plate this hot (K) still holds: all to 250 °C, a fifth by 500 °C. */
    public static double strength(double kelvin) {
        double c = kelvin - ZERO;
        if (c <= 250) return 1;
        return Math.max(0.2, 1 - 0.8 * (c - 250) / 250);
    }

    /** How high water stands (m over the lowest layer's floor): litres filling layers of shell cells bottom up. */
    public static double level(double cubicMetres, int[] layers) {
        double left = Math.max(0, cubicMetres), h = 0;
        for (int n : layers) {
            double holds = n * ROOM;
            if (holds <= 0) {
                h += 1;
                continue;
            }
            if (left < holds) return h + left / holds;
            left -= holds;
            h += 1;
        }
        return h;
    }

    /** The drum: its room (m³), its iron's heat (J/K), and what it holds and its heat, which change. */
    public static final class Drum {
        public final double room, metal;
        /** What it holds (kg of water and steam), its heat (J over 0 °C water) and its crown plate's temperature (K). */
        public double mass, heat, crown;
        /**
         * What its water carries that doesn't boil off (kg each, in the order the game keeps them:
         * its water's carried things). Steam leaves it behind, so it's only fed in and blown down.
         */
        public double[] carried = new double[0];

        /**
         * What its water carries that boils off with its steam (kg each, in the same order): fed in,
         * and gone as the steam goes, which is stronger in it than the water (Phase.vapourShare).
         */
        public double[] vapours = new double[0];

        /** So much more of what boils off in its water (kg each). */
        public void absorb(double[] kg) {
            if (kg.length > vapours.length) vapours = java.util.Arrays.copyOf(vapours, kg.length);
            for (int i = 0; i < kg.length; i++) vapours[i] += Math.max(0, kg[i]);
        }

        /** All of that (kg). */
        public double volatiles() {
            double all = 0;
            for (double c : vapours) all += c;
            return all;
        }

        /** So much more carried in its water (kg each): what its feed brought. */
        public void dissolve(double[] kg) {
            if (kg.length > carried.length) carried = java.util.Arrays.copyOf(carried, kg.length);
            for (int i = 0; i < kg.length; i++) carried[i] += Math.max(0, kg[i]);
        }

        /** All its water carries (kg), and that as a share of the water (the worst, with no water). */
        public double solids() {
            double all = 0;
            for (double c : carried) all += c;
            return all;
        }

        public double fouling() {
            double all = solids();
            return all <= 0 ? 0 : water() <= 1e-6 ? 1 : all / (water() + all);
        }

        /** Lets so much of its water out (kg, as far as there's any) with its heat and its share of what it carries; the water that went. */
        public double blow(double kg) {
            double water = water(), m = Math.max(0, Math.min(kg, water));
            if (m <= 0) return 0;
            for (int i = 0; i < carried.length; i++) carried[i] *= 1 - m / water;
            for (int i = 0; i < vapours.length; i++) vapours[i] *= 1 - m / water;
            heat -= m * WATER_HEAT * (kelvin - ZERO);
            mass -= m;
            settle();
            return m;
        }
        // Worked out from mass and heat by settle().
        private double kelvin, steam;

        public Drum(double room, double metal) {
            this.room = room;
            this.metal = metal;
            this.kelvin = ZERO + 15;
            this.crown = kelvin;
        }

        /** A drum whose hollow and plate are so many blocks each, holding so much water at a temperature (K). */
        public static Drum of(int hollow, int plate, double water, double kelvin) {
            Drum d = new Drum(hollow * ROOM, plate * METAL);
            d.fill(water, kelvin);
            return d;
        }

        /** A drum of so many blocks, as many of plate as of hollow (for the tests' sums). */
        public static Drum of(int blocks, double water, double kelvin) {
            Drum d = new Drum(blocks * ROOM, blocks * METAL);
            d.fill(water, kelvin);
            return d;
        }

        /** Sets it to hold this much water at a temperature (K), the steam room air at the outside's pressure. */
        public void fill(double water, double kelvin) {
            mass = water;
            heat = (water * WATER_HEAT + metal) * Math.min(BOILS, kelvin) - (water * WATER_HEAT + metal) * ZERO;
            settle();
            crown = this.kelvin;
        }

        /** Its temperature (K). */
        public double kelvin() {
            return kelvin;
        }

        /** The steam over the water (kg). */
        public double steam() {
            return steam;
        }

        /** The water in it (kg). */
        public double water() {
            return Math.max(0, mass - steam);
        }

        /** Its pressure over the outside's (Pa): nothing until it's boiling. */
        public double gauge() {
            if (kelvin <= BOILS) return 0;
            // Water left: the steam over it is saturated. All boiled away: only the steam there is,
            // heated past its boiling point, pushes (an empty drum, heated, holds no pressure).
            double held = steam * STEAM_R * kelvin / steamRoom();
            return Math.max(0, Math.min(saturation(kelvin), held) - Fluid.ATMOSPHERE);
        }

        /** What's room for steam over its water (m³), never quite none. */
        public double steamRoom() {
            return Math.max(room * 0.01, room - water() / WATER_DENSITY);
        }

        /** Its heat at a temperature (K) holding what it does, and the steam that'd be in it then. */
        private double[] at(double k) {
            double s = 0;
            if (k > BOILS) {
                double a = saturation(k) / (STEAM_R * k);
                s = Math.max(0, a * (room - mass / WATER_DENSITY) / (1 - a / WATER_DENSITY));
                s = Math.min(s, mass);
                if (room - (mass - s) / WATER_DENSITY < room * 0.01) s = Math.min(mass, a * room * 0.01);
            }
            double sensible = (mass * WATER_HEAT + metal) * (k - ZERO);
            return new double[]{sensible + s * latent(k), s};
        }

        /** Works its temperature and steam out from what it holds and its heat. */
        public void settle() {
            double c = mass * WATER_HEAT + metal;
            double low = c * (BOILS - ZERO);
            if (heat <= low) {
                kelvin = Math.max(ZERO + 1, ZERO + heat / c);
                steam = 0;
                return;
            }
            // At 100 °C the steam room fills with steam at the outside's pressure, driving the air out.
            double full = Fluid.ATMOSPHERE / (STEAM_R * BOILS) * Math.max(room * 0.01, room - mass / WATER_DENSITY);
            full = Math.min(full, mass);
            double high = low + full * latent(BOILS);
            if (heat <= high) {
                kelvin = BOILS;
                steam = (heat - low) / latent(BOILS);
                return;
            }
            double lo = BOILS, hi = CRITICAL - 1;
            if (at(hi)[0] < heat) {
                kelvin = hi;
                steam = at(hi)[1];
                return;
            }
            for (int i = 0; i < 60; i++) {
                double mid = (lo + hi) / 2;
                if (at(mid)[0] < heat) lo = mid;
                else hi = mid;
            }
            kelvin = (lo + hi) / 2;
            steam = at(kelvin)[1];
        }

        /** What a kilogram of steam leaving takes (J): its water's heat and its latent heat. */
        private double steamHeat() {
            return WATER_HEAT * (kelvin - ZERO) + latent(kelvin);
        }

        /** Takes this much steam out (kg), as far as there's any, with its heat; what it took. */
        private double take(double kg) {
            double m = Math.max(0, Math.min(kg, steam));
            if (m <= 0) return 0;
            heat -= m * steamHeat();
            mass -= m;
            settle();
            return m;
        }
    }

    /**
     * A second's (or a step's) worth going on round a drum: heat into its water (W) and onto its dry
     * crown (W: the fire's heat on plates the water's gone from), steam its pipes take (kg/s) and water
     * fed in (kg/s) at a temperature (K), its safety valve's setting (Pa over the outside; 0 or less:
     * none), whether it has a fusible plug, whether its crown is out of the water, and the water its
     * blowdown valves let out (kg/s).
     */
    public record Inputs(double heat, double dry, double drawn, double fed, double feedKelvin, double valve, boolean plug, boolean exposed, double blown) {
        /** With nothing blown down. */
        public Inputs(double heat, double dry, double drawn, double fed, double feedKelvin, double valve, boolean plug, boolean exposed) {
            this(heat, dry, drawn, fed, feedKelvin, valve, plug, exposed, 0);
        }
    }

    /**
     * What a step did: steam its pipes got and the safety valve let go (kg), whether the plug melted
     * (the fire's to go out, the steam vented to the outside's pressure), and whether it burst (with
     * the heat it held past boiling at the outside's pressure, J, which is what goes off when it does).
     */
    public record Step(double drawn, double vented, boolean melted, boolean burst, double stored) {
    }

    /** Steps a drum on by dt seconds. */
    public static Step step(Drum d, Inputs in, double dt) {
        // Water fed in brings its own heat; the drum settles to what it then holds.
        double fed = Math.max(0, in.fed()) * dt;
        if (fed > 0) {
            d.mass += fed;
            d.heat += fed * WATER_HEAT * (in.feedKelvin() - ZERO);
        }
        d.heat += in.heat() * dt;
        d.settle();
        double drawn = d.take(Math.max(0, in.drawn()) * dt);
        d.blow(Math.max(0, in.blown()) * dt);
        // The safety valve lets go what puts it over its setting.
        double vented = 0;
        if (in.valve() > 0) vented += vent(d, in.valve());
        // The crown: at the water's temperature while it's covered; once dry, the fire heats it.
        if (in.exposed()) {
            // What the hot crown gives the steam and iron round it is the drum's (it was lost before).
            double given = CROWN_LOSS * (d.crown - d.kelvin()) * dt;
            d.crown += (in.dry() * dt - given) / CROWN_HEAT;
            d.heat += given;
            d.settle();
            d.crown = Math.max(d.crown, d.kelvin());
        } else {
            d.crown = d.kelvin();
        }
        boolean melted = false;
        if (in.plug() && d.crown > PLUG_MELTS) {
            melted = true;
            vented += vent(d, 0);
        }
        boolean burst = d.gauge() > RATING * strength(d.crown);
        return new Step(drawn, vented, melted, burst, burst ? stored(d) : 0);
    }

    /** Vents steam until it's at a pressure over the outside's (Pa), or out of steam; what went (kg). */
    private static double vent(Drum d, double gauge) {
        double went = 0;
        for (int i = 0; i < 8 && d.gauge() > gauge + 1; i++) {
            double target = boiling(gauge + Fluid.ATMOSPHERE);
            double over = (d.mass * WATER_HEAT + d.metal) * (d.kelvin() - target);
            double kg = Math.max(1e-4, over / latent(d.kelvin()));
            // The steam room refills from the water as it goes: take what's over, as steam, step by step.
            double before = d.mass;
            d.heat -= kg * (WATER_HEAT * (d.kelvin() - ZERO) + latent(d.kelvin()));
            d.mass -= Math.min(kg, d.mass);
            d.settle();
            went += before - d.mass;
        }
        return went;
    }

    /** The heat a drum holds past boiling at the outside's pressure (J): what flashes off if it bursts. */
    public static double stored(Drum d) {
        return Math.max(0, (d.mass * WATER_HEAT + d.metal) * (d.kelvin() - BOILS));
    }
}
