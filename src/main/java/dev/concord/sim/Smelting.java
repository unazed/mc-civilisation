package dev.concord.sim;

import dev.concord.sim.flows.Fuel;

/**
 * A shaft furnace's rules (the owner's design, 2026-12-22: copper first). Ore and fuel (charcoal, or
 * whatever its chief lets it burn) charged together in a narrow shaft; air let in low burns the fuel, and in the hot gas it leaves the ore
 * gives up its copper. That part goes at a dull red heat; but the copper only runs together into the
 * hearth, to be tapped, once it's melted (1085 °C) and the slag over it runs freely enough to let it
 * down. Cooler than that it's left as beads in the slag, and most of it is lost. So what a smelt gives is a matter of how hot the furnace runs: on its own draught
 * it runs a little short (a poor yield, softened from none); blown, it runs over. Ore crushed and
 * washed first has less rock in it, so it carries more copper an item and leaves less slag to hold
 * copper back. Pure: the game hands it the air and the temperature, it hands back the heat, the gas
 * and the masses.
 */
public final class Smelting {
    private Smelting() {
    }

    /** What an item of ore, of charcoal and of slag is, and an ingot (kg). */
    public static final double ORE_KG = 1, CHARCOAL_KG = Kiln.CHARCOAL_KG, SLAG_KG = 2, INGOT_KG = 1;

    /**
     * An ore as charged: the share of an item that's copper (softened upward: hand-picked malachite is
     * rich, but nothing like this). Washed concentrate is the same mineral with most of the rock gone.
     */
    public record Ore(String id, String metal, double copper) {
        public double gangue() {
            return 1 - copper;
        }
    }

    public static final Ore MALACHITE = new Ore("concord:malachite", Alloys.COPPER, 0.5), CONCENTRATE = new Ore("concord:copper_concentrate", Alloys.COPPER, 0.75);
    /**
     * Tin's ore (2026-12-22), as rich as copper's and smelted by the same rules (softened: tin comes
     * down far cooler than copper, but charged with copper ore it's the copper that sets the heat).
     */
    public static final Ore CASSITERITE = new Ore("concord:cassiterite", Alloys.TIN, 0.5), TIN_CONCENTRATE = new Ore("concord:tin_concentrate", Alloys.TIN, 0.75);
    /**
     * Iron's ores (the owner's yes, 2026-12-22: a bloomery is this same furnace), as rich as copper's or
     * near it (softened). Siderite wants roasting first, so it isn't one yet.
     */
    public static final Ore MAGNETITE = new Ore("concord:magnetite", Alloys.IRON, 0.55), HEMATITE = new Ore("concord:hematite", Alloys.IRON, 0.5),
            LIMONITE = new Ore("concord:limonite", Alloys.IRON, 0.4);
    /** What a furnace smelts, each metal's richest first (it's charged with that first). */
    public static final java.util.List<Ore> ORES = java.util.List.of(CONCENTRATE, MALACHITE, TIN_CONCENTRATE, CASSITERITE, MAGNETITE, HEMATITE, LIMONITE);

    /**
     * Whether two metals' ores can be smelted in one charge: iron only with iron. The others melt and
     * run together to be tapped; iron never melts here, and is pulled out of the hearth as blooms.
     */
    public static boolean together(String metal, String other) {
        return Alloys.IRON.equals(metal) == Alloys.IRON.equals(other);
    }

    /** A metal's ores, the richest first. */
    public static java.util.List<Ore> ores(String metal) {
        return ORES.stream().filter(o -> o.metal().equals(metal)).toList();
    }

    public static Ore ore(String id) {
        for (Ore o : ORES) if (o.id().equals(id)) return o;
        return null;
    }

    /**
     * The shaft: one block across inside, LOWEST to HIGHEST cells from its floor to its top (a taller
     * one draws harder and holds more), PER_CELL ore a cell.
     */
    public static final int LOWEST = 2, HIGHEST = 4, PER_CELL = 8;

    /** Ore a shaft of so many cells holds (items). */
    public static int holds(int cells) {
        return Math.max(0, Math.min(HIGHEST, cells)) * PER_CELL;
    }

    /** A smelter's hand at a blower, as a share of a full crank's push: a steady stroke kept up, not a burst. */
    public static final double STROKE = 0.6;

    /**
     * Copper melts at 1085 °C (MELTS, K), and gets down through the slag only as the slag itself runs.
     * The furnace's temperature is its shaft's as a whole, and before the tuyere it's a good hundred
     * degrees hotter: so nothing to speak of runs with the shaft under RUNS_FROM (950 °C: beads), all
     * of it by RUNS_FREE (1175 °C). Copper reduced while it was cooler runs down once it's hot enough.
     */
    public static final double MELTS = 1358.15, RUNS_FROM = 1223.15, RUNS_FREE = 1448.15;
    /** The share of copper reduced too cool to run that's still got out of the slag (softened: picked from it by hand). */
    public static final double BEADS = 0.3;
    /** Copper the slag holds back, a kg of rock melted (kg): more rock, more lost. */
    public static final double SLAG_HOLDS = 0.04;

    /**
     * How a metal gets out of its ore once it's reduced: the share got out however cool it ran, the
     * temperatures (K) more begins to come at and all of it comes by, and the metal lost to its slag
     * a kg of rock melted.
     */
    public record Way(double least, double from, double free, double holds) {
        public double runs(double kelvin) {
            return least + (1 - least) * Math.max(0, Math.min(1, (kelvin - from) / (free - from)));
        }
    }

    /**
     * Copper's (and tin's): melted, down through the slag. Iron's: it stays solid, and its grains only
     * weld into a bloom as the slag between them melts and drains, which wants more heat than copper
     * does; and the slag is itself part iron. So on its own draught a furnace gives a little, and it's a
     * blower that makes a bloomery of it (softened: never quite nothing).
     */
    public static final Way POURED = new Way(BEADS, RUNS_FROM, RUNS_FREE, SLAG_HOLDS), BLOOMED = new Way(0.2, RUNS_FROM, 1473.15, 0.1);

    public static Way way(String metal) {
        return Alloys.IRON.equals(metal) ? BLOOMED : POURED;
    }

    /**
     * The ore's reduction: the share of a charge a second at T0 (1/600 at 1000 °C, so a smelt is about
     * a game day; softened), rising with temperature as E/R; nothing under FROM
     * (500 °C), and nothing without fuel left to make the gas that does it.
     */
    private static final double RATE = 1 / 600.0, T0 = 1273.15, E_R = 9_000;
    public static final double FROM = 773.15;
    /**
     * Charcoal burning in a shaft: J/kg, and the kg of air a kg takes. Less heat than on a grate: the
     * fire's kept short of air on purpose, so part of the charcoal burns only as far as carbon monoxide,
     * which is the gas that takes the ore's oxygen (it burns off blue at the furnace's top).
     */
    private static final double CHARCOAL_HEAT = 25e6, CHARCOAL_AIR = 11.5;
    /** Charcoal as the fuel table has it: what every other fuel's measured by here. */
    public static final Fuel CHARCOAL = new Fuel("minecraft:charcoal", 29, CHARCOAL_KG, 0.02, 0.15, 0.03, 0, 11, 350);
    /** The share of a fuel's volatile matter's heat that's lost: driven off at the top of the shaft, it burns above the charge. */
    private static final double WASTED = 0.5;

    private static double kept(Fuel f) {
        return f.effective() * (1 - WASTED * f.volatiles());
    }

    /** Heat a kg of a fuel gives the shaft (J): charcoal's, by what the two are worth. Its water boiled off and its volatiles lost, wood gives far less for the air it takes, so it runs cooler; coke more. */
    public static double shaftHeat(Fuel f) {
        return CHARCOAL_HEAT * kept(f) / kept(CHARCOAL);
    }

    /** Air a kg of a fuel takes in the shaft (kg). */
    public static double shaftAir(Fuel f) {
        return CHARCOAL_AIR * f.airPerKg() / CHARCOAL.airPerKg();
    }

    /** So much (kg) of a fuel in a charge. */
    public record Part(Fuel fuel, double kg) {
        public static Part of(Fuel fuel, int items) {
            return new Part(fuel, items * fuel.mass());
        }

        /** Whole items of it. */
        public int items() {
            return (int) Math.floor(kg / fuel.mass() + 1e-9);
        }
    }

    /** Whether a charge's fuel catches when it's lit: some of it lights from cold, or the shaft's still hot enough to light it (K). */
    public static boolean catches(java.util.Collection<Part> fuels, double kelvin) {
        return fuels.stream().anyMatch(p -> p.kg() > 0 && (p.fuel().kindles() || kelvin >= p.fuel().ignitionC() + 273.15));
    }

    /** Heat the ore takes breaking down and its rock melting, a kg of ore (J), and the gas it gives off (kg a kg: its water and carbon dioxide). */
    private static final double ORE_TAKES = 0.9e6, ORE_GAS = 0.2;
    /** Heat a kg holds a kelvin (J/kgK): ore and slag, charcoal. */
    private static final double ORE_CP = 900, CHARCOAL_CP = 1000;
    /** Done once this much of the ore's reduced. */
    public static final double DONE_AT = 0.97;
    /**
     * The walls, a face of them each (softened, as an oven's: Coking): the J/K of their hot inner
     * part, the W/K through them to the air outside, and the W/K between them and the shaft.
     */
    public static final double WALL_HEAT = 4e3, WALL_LOSS = 4.5, WALL_LINK = 50;
    /**
     * A tuyere (the hole low in the shaft the air comes in by): a hand's width across, under a quarter
     * of a kiln vent's area, so its loss on the flue graph's bore is twenty times a vent's. It's what
     * holds a furnace on its own draught back.
     */
    public static final double TUYERE_LOSS = Kiln.VENT_LOSS * 20;
    /** Air a lit charge draws by itself (kg/s a tuyere), whatever its flue does. */
    public static final double KINDLES = 0.01;
    /** Fuel (items) charged to an item of ore, as it's set (the least, the most, the step) and to begin with. */
    public static final double LEAST = 0.5, MOST = 3, STEP = 0.25, USUAL = 1.5;

    /** Not lit; smelting; done (tapped and drawn next); gone out (opened). */
    public enum Phase { UNLIT, BURNING, DONE, OUT }

    /** What's kept for a furnace (ConcordData): fuel to an ore, and whether it's charged again as soon as it's drawn. */
    public record Setting(double fuel, boolean keepGoing) {
        public static final Setting NONE = new Setting(USUAL, true);

        public Setting with(double perOre) {
            return new Setting(Math.max(LEAST, Math.min(MOST, Math.round(perOre / STEP) * STEP)), keepGoing);
        }

        public Setting going(boolean on) {
            return new Setting(fuel, on);
        }
    }

    /** The air its charge gets (kg/s): what the flue draws (or a blower pushes) through its tuyeres, or the fire's own pull if that's more. */
    public static double air(double drawn, int tuyeres) {
        return Math.max(drawn, KINDLES * tuyeres);
    }

    /** Its tuyeres' loss coefficient together (their areas add). */
    public static double tuyereLoss(int tuyeres) {
        int n = Math.max(1, tuyeres);
        return TUYERE_LOSS / (n * n);
    }

    /** The share of a charge reduced a second at a temperature (K). */
    public static double rate(double kelvin) {
        if (kelvin < FROM) return 0;
        return Math.min(0.02, RATE * Math.exp(-E_R * (1 / kelvin - 1 / T0)));
    }

    /** The share of copper reduced at a temperature (K) that runs down into the hearth. */
    public static double runs(double kelvin) {
        return POURED.runs(kelvin);
    }

    /** Metal so much of an ore gives (kg) smelted right through with the shaft at a temperature (K), and the slag it leaves (kg). */
    public static double[] gives(Ore ore, double oreKg, double kelvin) {
        double copper = oreKg * ore.copper(), rock = oreKg * ore.gangue();
        Way way = way(ore.metal());
        double out = Math.max(0, copper * way.runs(kelvin) - way.holds() * rock);
        return new double[]{out, rock + copper - out};
    }

    /** About where a shaft on its own draught settles, kept going (K: 1000 °C; SmeltingTest's, under 4 m of flue). */
    public static final double ON_DRAUGHT = 1273.15;

    /** About where it settles on its own draught burning what it's charged with (K): over the air outside as the root of what that's worth, for the air it takes, beside charcoal (a cooler shaft draws less, and loses less: SmeltingTest's runs, within 90 °C or so). */
    public static double onDraught(java.util.Collection<Part> fuels) {
        double heat = 0, air = 0;
        for (Part p : fuels) {
            heat += p.kg() * shaftHeat(p.fuel());
            air += p.kg() * shaftAir(p.fuel());
        }
        if (air <= 0) return ON_DRAUGHT;
        double outside = 288.15;
        return outside + (ON_DRAUGHT - outside) * Math.sqrt((heat / air) / (CHARCOAL_HEAT / CHARCOAL_AIR));
    }

    /** Heat its walls give the shaft (W; negative: they take it). */
    public static double fromWalls(int faces, double wallK, double kelvin) {
        return faces * WALL_LINK * (wallK - kelvin);
    }

    /** Its walls' temperature a while on (s): warmed by the shaft, cooled by the air outside. */
    public static double walls(int faces, double wallK, double kelvin, double outside, double seconds) {
        if (faces <= 0) return outside;
        double flow = faces * WALL_LINK * (kelvin - wallK) - faces * WALL_LOSS * (wallK - outside);
        return wallK + seconds * flow / (faces * WALL_HEAT);
    }

    /**
     * A furnace's charge (kept by the game): its phase, what it holds (kg: the ore it was lit with, the
     * copper in that, the ash its fuel's left), how much of the ore's reduced, the copper that's run into the
     * hearth; and the last second's heat (W), gas (kg/s up its flue) and fuel burnt (kg).
     */
    public static final class Burn {
        public Phase phase = Phase.UNLIT;
        public double ore0, copper0, ash, reduced, hearth;
        public double heat, gas, burnt;
        /** The fuel left in it, by item id. */
        public final java.util.Map<String, Part> fuels = new java.util.LinkedHashMap<>();
        /**
         * The metals in what it was lit with, each as a share of copper0 (which is all of them
         * together: the name's from when copper was the only one). Empty: all copper.
         */
        public final java.util.Map<String, Double> mix = new java.util.LinkedHashMap<>();

        /** Lit with so much ore (kg) carrying so much of each metal (kg, by metal). */
        public void light(double oreKg, java.util.Map<String, Double> metalsKg, java.util.Map<String, Part> fuel) {
            double all = 0;
            for (double kg : metalsKg.values()) all += kg;
            boolean fresh = phase != Phase.OUT;
            light(oreKg, all, fuel);
            if (!fresh) return;
            mix.clear();
            if (all > 0) for (var e : metalsKg.entrySet()) if (e.getValue() > 0) mix.put(e.getKey(), e.getValue() / all);
        }

        /** How its metal comes out: a charge is all iron's ore or none of it. */
        private Way way() {
            return mix.containsKey(Alloys.IRON) ? BLOOMED : POURED;
        }

        /** The metal it would give now (kg, by metal): {@link #copper} shared out as it was charged. */
        public java.util.Map<String, Double> metals() {
            java.util.Map<String, Double> out = new java.util.LinkedHashMap<>();
            double kg = copper();
            if (mix.isEmpty()) out.put(Alloys.COPPER, kg);
            else mix.forEach((metal, share) -> out.put(metal, kg * share));
            return out;
        }

        /** Lit with so much ore (kg, so much of it copper) and fuel (by item id); gone out, it carries on with what it had. */
        public void light(double oreKg, double copperKg, java.util.Map<String, Part> fuel) {
            if (phase != Phase.OUT) {
                ore0 = oreKg;
                copper0 = Math.min(oreKg, copperKg);
                fuels.clear();
                fuels.putAll(fuel);
                ash = reduced = hearth = 0;
                mix.clear();
            }
            phase = Phase.BURNING;
        }

        /** Opened while it smelts: it goes out. */
        public void out() {
            if (phase != Phase.BURNING) return;
            phase = Phase.OUT;
            heat = gas = burnt = 0;
        }

        /** Drawn: empty, ready to charge again. */
        public void emptied() {
            phase = Phase.UNLIT;
            ore0 = copper0 = ash = reduced = hearth = heat = gas = burnt = 0;
            fuels.clear();
            mix.clear();
        }

        /** The fuel left in it (kg). */
        public double fuelKg() {
            double kg = 0;
            for (Part p : fuels.values()) kg += p.kg();
            return kg;
        }

        /** J/K its charge holds. */
        public double capacity() {
            return ore0 * ORE_CP + fuelKg() * CHARCOAL_CP;
        }

        /** How far it's got, 0 to 1. */
        public double progress() {
            if (phase == Phase.DONE) return 1;
            return Math.max(0, Math.min(1, reduced / DONE_AT));
        }

        /** Its rock (kg). */
        public double gangue() {
            return ore0 - copper0;
        }

        /** Copper it would give now (kg): what's in the hearth, less what the slag holds back. */
        public double copper() {
            return Math.max(0, hearth - way().holds() * gangue() * reduced);
        }

        /** Whole ingots it would give now. */
        public int ingots() {
            return (int) Math.floor(copper() / INGOT_KG + 1e-9);
        }

        /** Its slag now (kg): the rock that's melted, the copper it holds, and its fuel's ash melted in with it. */
        public double slagKg() {
            return gangue() * reduced + Math.max(0, copper0 * reduced - copper()) + ash;
        }

        /** The share of its ore's copper it would give now. */
        public double recovery() {
            return copper0 <= 0 ? 0 : copper() / copper0;
        }

        /** Whole items of fuel not burnt. */
        public int unburnt() {
            int n = 0;
            for (Part p : fuels.values()) n += p.items();
            return n;
        }

        /**
         * A while at a temperature (K) with the air its tuyeres let in (kg/s): the air burns its
         * fuel (each of them as there's more of it), and while there's any the ore's reduced, its copper running into the hearth as far as
         * it's hot enough to.
         */
        public void step(double kelvin, double air, double seconds) {
            heat = gas = burnt = 0;
            if (seconds <= 0 || phase != Phase.BURNING) return;
            double kg = 0, takes = 0;
            for (Part p : fuels.values()) {
                kg += p.kg();
                takes += p.kg() * shaftAir(p.fuel());
            }
            if (kg <= 0 || takes <= 0) return;
            burnt = Math.min(kg, Math.max(0, air) * kg / takes * seconds);
            double share = burnt / kg, gives = 0;
            for (Part p : fuels.values()) {
                gives += p.kg() * share * shaftHeat(p.fuel());
                ash += p.kg() * share * p.fuel().ash();
            }
            if (burnt >= kg) fuels.clear();
            else fuels.replaceAll((id, p) -> new Part(p.fuel(), p.kg() * (1 - share)));
            double red = Math.min(1 - reduced, rate(kelvin) * seconds);
            reduced += red;
            hearth = Math.max(hearth, copper0 * reduced * way().runs(kelvin));
            heat = (gives - ore0 * red * ORE_TAKES) / seconds;
            gas = (burnt + ore0 * red * ORE_GAS) / seconds;
        }

        /** Its second: done once the ore's reduced, or its fuel's burnt out (short: what's reduced is all it gives). */
        public void settle() {
            if (phase == Phase.BURNING && (reduced >= DONE_AT || fuelKg() <= 0)) phase = Phase.DONE;
        }

        /** It ran out of fuel before its ore was through. */
        public boolean shortOfFuel() {
            return phase == Phase.DONE && reduced < DONE_AT;
        }

        /** The tuyeres as the flue network sees them: open while it smelts, plugged once it's done or out. */
        public double open() {
            return phase == Phase.BURNING ? 1 : 0;
        }
    }
}
