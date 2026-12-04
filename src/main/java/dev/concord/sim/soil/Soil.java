package dev.concord.sim.soil;

/**
 * Soil water (irrigation, agreed design): each plot is a bucket, its level farmland's own moisture (1
 * dry to 7 sodden; a settlement's plots never go to 0, which vanilla grows crops slower on by a rule of
 * its own). Water comes in from rain, from water nearby (seeping less far and holding the soil less wet
 * the drier the climate) and from irrigation; it goes out as the crop drinks, as it evaporates (faster
 * where it's hot and dry) and, from sodden soil, as it drains. A crop grows by how wet its soil is:
 * stalled when dry, at its full speed when moist, slowed again when waterlogged; never faster than a
 * well-watered crop does. A plot's level only changes on its random ticks, a whole level at a time,
 * by chance for the part of a level: so its average is right with nothing kept but the level itself.
 * Pure; the numbers are placeholders until balancing.
 */
public final class Soil {
    private Soil() {
    }

    /** The driest a plot gets, and the wettest: sodden. */
    public static final int DRY = 1, FULL = 7;
    /** The driest a plot counts as wet enough (its crop at full speed), and the wettest before it's waterlogged. */
    public static final int MOIST = 4, WET = 6;
    /** How much of its full speed a crop grows at, by its soil's level. */
    private static final double[] GROWTH = {0.15, 0.15, 0.5, 0.8, 1, 1, 1, 0.8};
    /**
     * How much of the water put on it soil at a level takes in (wet soil sheds the rest as run-off),
     * and how much of what it would lose it does (dry soil gives up less: a thirsty crop drinks less, a
     * dry surface evaporates less). These are what make watering forgiving: a field fed a bit under or
     * over what it loses settles a level drier or wetter, not bone dry or sodden.
     */
    private static final double[] TAKES = {1, 1, 1, 1, 1, 0.8, 0.6, 0.25}, LOSES = {0.3, 0.3, 0.5, 0.75, 1, 1, 1, 1};

    /** What a wheat plot's crop drinks a random tick (levels), and what evaporates a tick at a temperature of 1 with no rainfall. */
    public static final double DRINK = 0.08, EVAPORATION = 0.06;
    /** What sodden soil drains a tick, what rain adds a tick where the rainfall is 1, and what water nearby adds a tick below what it holds the soil at. */
    public static final double DRAIN = 0.5, RAIN = 1, SEEP = 0.5;
    /** The water a level is on a plot (L): a square metre of soil half a metre deep holds a few tens of litres its crop can use. */
    public static final double LITRES_A_LEVEL = 4;

    /** A place's climate: its rainfall (0 none to 1) and its temperature (the game's: 0 frozen, 0.8 temperate, 2 desert). */
    public record Climate(double rainfall, double heat) {
        public Climate {
            rainfall = Math.max(0, Math.min(1, rainfall));
            heat = Math.max(0, Math.min(2, heat));
        }

        /** How humid it is, 0 arid to 1: its rainfall, less where it's hot. */
        public double humidity() {
            return Math.max(0, Math.min(1, rainfall * (1.25 - 0.25 * heat)));
        }

        /** What evaporates from a plot a random tick (levels): more the hotter, less the rainier. */
        public double evaporation() {
            return EVAPORATION * heat * (1 - 0.6 * rainfall);
        }

        /** The level the climate itself holds soil at, with no rain falling and no water near: dry where it's arid to moist where it's humid. */
        public int ground() {
            return (int) Math.round(DRY + (MOIST - DRY) * humidity());
        }

        /** How far water nearby reaches through the soil (blocks): 1 where it's arid to 2 where it's humid. */
        public int reach() {
            return Soil.reach(humidity());
        }

        /**
         * The level a plot is held at with its nearest water so many blocks away (0 or less: none near): beside it,
         * moist (a level more where it's humid), a level less with every block between; out of its reach,
         * only what the climate holds it at. Open water soaks only a metre or so sideways through soil
         * (furrows are spaced 0.3 m on sand to 1.5 m on clay: FAO, Irrigation Methods, 1988), so a pond
         * waters the ring round it and a field wants channels.
         */
        public int held(int distance) {
            if (distance < 1 || distance > reach()) return ground();
            return Math.max(ground(), (int) Math.round(MOIST + humidity() - (distance - 1)));
        }
    }

    /**
     * A climate made up from two numbers of noise (each about -1 to 1), for a world with one biome
     * everywhere (a flat one), so there's dry land and wet land to try things on: the first its
     * rainfall, the second its temperature, mostly temperate.
     */
    public static Climate made(double rain, double heat) {
        return new Climate(0.5 + 0.8 * rain, 0.9 + 0.9 * heat);
    }

    /** How far water nearby reaches through soil where it's so humid (blocks). */
    public static int reach(double humidity) {
        return (int) Math.round(1 + Math.max(0, Math.min(1, humidity)));
    }

    /** How much of its full speed a crop grows at on soil at a level. */
    public static double growth(int level) {
        return GROWTH[Math.max(0, Math.min(FULL, level))];
    }

    /** What a crop drinks a random tick (levels): by how thirsty it is (wheat 1), nothing once it's grown. */
    public static double drink(double thirst, boolean growing) {
        return growing ? DRINK * thirst : 0;
    }

    /** The water a plot losing so much a random tick (levels) loses a day (L), at a random tick speed (3 as the game comes). */
    public static double litresADay(double lossATick, int randomTickSpeed) {
        return lossATick * 24000.0 * randomTickSpeed / 4096 * LITRES_A_LEVEL;
    }

    /** A plot's water over a random tick: what comes in apart from seeping (rain, irrigation), and what goes out. */
    public record Flows(double in, double out) {
    }

    /** What rain adds a tick where it's raining on the plot (levels). */
    public static double rain(Climate c) {
        return RAIN * c.rainfall();
    }

    /** What irrigation adds to each of so many plots a random tick from so many litres over it (levels). */
    public static double irrigated(double litres, int plots) {
        return plots <= 0 ? 0 : litres / plots / LITRES_A_LEVEL;
    }

    /**
     * A plot's level after a random tick. held: the level its climate and any water nearby hold it at
     * (Climate.held), which it's drawn up towards but never past. chance: a number from 0 to 1 for the part of a level.
     */
    public static int step(int level, Flows f, int held, double chance) {
        double change = change(level, f, held);
        int whole = (int) Math.floor(change);
        if (chance < change - whole) whole++;
        int next = level + whole;
        // Seeping only brings it up to what it holds; what else comes in can take it past.
        if (level < held && f.in() <= 0) next = Math.min(next, held);
        return Math.max(DRY, Math.min(FULL, next));
    }

    /** What a plot's level would change by over a tick, parts of a level and all. */
    private static double change(int level, Flows f, int held) {
        int at = Math.max(0, Math.min(FULL, level));
        double change = f.in() * TAKES[at] - f.out() * LOSES[at];
        // Water nearby draws a drier plot up, and at the level it holds makes up what's lost.
        if (level < held) change += SEEP;
        else if (level == held && change < 0) change = 0;
        if (level >= FULL) change -= DRAIN;
        return change;
    }

    /**
     * What a plot comes to over time with steady flows (as rain comes and goes, a share of the time
     * raining): each level's share of the time, from the chain its ticks make. For planning: what a
     * farm's crops will grow at on average.
     */
    public static double[] settled(Flows dry, Flows raining, double rainShare, int held) {
        double[] p = new double[FULL + 1];
        p[Math.max(MOIST, held)] = 1;
        double r = Math.max(0, Math.min(1, rainShare));
        for (int round = 0; round < 400; round++) {
            double[] q = new double[FULL + 1];
            for (int level = 0; level <= FULL; level++) {
                if (p[level] == 0) continue;
                spread(q, level, dry, held, p[level] * (1 - r));
                spread(q, level, raining, held, p[level] * r);
            }
            p = q;
        }
        return p;
    }

    /** One tick from a level, both ways its chance can fall, weighted. */
    private static void spread(double[] into, int level, Flows f, int held, double weight) {
        if (weight == 0) return;
        double change = change(level, f, held);
        double part = change - Math.floor(change);
        into[step(level, f, held, 1)] += weight * (1 - part);
        into[step(level, f, held, 0)] += weight * part;
    }

    /** The growth a plot averages with its levels shared so. */
    public static double growth(double[] shares) {
        double g = 0;
        for (int level = 0; level <= FULL && level < shares.length; level++) g += shares[level] * growth(level);
        return g;
    }
}
