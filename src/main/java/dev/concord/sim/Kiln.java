package dev.concord.sim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A brick charcoal kiln's rules (the owner's design, 2026-12-06): a chamber walled in anything that
 * won't burn, a crown in its roof with a flue over it, vents low in its walls, and logs stacked
 * inside. Lit, it dries the charge (held at 100 °C while its water boils off), then carbonises it:
 * the wood gives off its volatiles faster the hotter it is, and what's left is charcoal, more of it
 * the cooler it was made (Antal and Grønli 2003, The Art, Science, and Technology of Charcoal
 * Production: about 40% of the dry wood at 350 °C, 32% at 450 °C, 27% at 550 °C). The heat is the
 * volatiles burning with the air the vents let in (before them, wood burning in the lit zone); air
 * left over burns charcoal. Its burner works the vents to hold the temperature set, and seals it
 * when the smoke thins (the wood's all carbonised); it cools, and the logs are charred stacks.
 * Positions are offsets from the crown. Pure: the game hands it the air and the temperature (the
 * flue network and the heat solver), it hands back the heat, the gas and the masses.
 */
public final class Kiln {
    private Kiln() {
    }

    // ---- the chamber ----

    /** How far the chamber reaches from under the crown (sideways, and down), and the most cells it holds. */
    public static final int REACH = 3, DEEP = 5, MOST = 100;

    /**
     * A cell round the chamber, as seen from the inside cell beside it: open air, a log of its charge,
     * a charred stack (inside); a wall (full, won't burn), a vent facing the chamber, or a leak
     * (anything else: open to the air, a fluid, something that burns or isn't a full block).
     */
    public enum Cell { OPEN, LOG, CHAR, WALL, VENT, LEAK }

    /**
     * What's at an offset from the crown, seen from the inside cell beside it in direction side (0
     * down, 1 up, 2 north, 3 south, 4 west, 5 east: from that cell to this one), so a vent can say
     * whether its back is to the chamber. Null when it can't be known now (not loaded).
     */
    public interface World {
        Cell at(int dx, int dy, int dz, int side);
    }

    private static final int[][] STEPS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    /**
     * The chamber as it stands: its open cells, logs and charred stacks; its leaks (cells a chamber
     * cell touches that don't close it); its vents (each once); the faces of wall round it (walls,
     * vents and the crown, each face a chamber cell shares with one); whether it ran past REACH, DEEP
     * or MOST (then it isn't a chamber).
     */
    public record Scan(List<int[]> open, List<int[]> logs, List<int[]> chars, List<int[]> leaks, int vents, int faces, boolean tooBig) {
        public int cells() {
            return open.size() + logs.size() + chars.size();
        }

        /** Closed all round: nothing but walls, vents and the crown. */
        public boolean sealed() {
            return !tooBig && cells() > 0 && leaks.isEmpty();
        }

        /** Its height inside, from its floor to the crown (blocks). */
        public int height() {
            int low = 0;
            for (List<int[]> l : List.of(open, logs, chars)) for (int[] c : l) low = Math.min(low, c[1]);
            return -low;
        }
    }

    private static long key(int dx, int dy, int dz) {
        return ((long) (dx + 512) << 20) | ((long) (dy + 512) << 10) | (dz + 512);
    }

    /** Whether an offset is in the chamber's reach: under the crown, within REACH sideways and DEEP down. */
    public static boolean inReach(int dx, int dy, int dz) {
        return Math.abs(dx) <= REACH && Math.abs(dz) <= REACH && dy <= -1 && dy >= -DEEP;
    }

    /** The chamber under a crown: flooded from the cell under it through open air, logs and charred stacks. Null if a cell it needed couldn't be known. */
    public static Scan scan(World world) {
        List<int[]> open = new ArrayList<>(), logs = new ArrayList<>(), chars = new ArrayList<>(), leaks = new ArrayList<>();
        Set<Long> seen = new HashSet<>(), leaked = new HashSet<>(), vents = new HashSet<>();
        Cell first = world.at(0, -1, 0, 0);
        if (first == null) return null;
        if (first != Cell.OPEN && first != Cell.LOG && first != Cell.CHAR) return new Scan(open, logs, chars, leaks, 0, 0, false);
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        seen.add(key(0, -1, 0));
        queue.add(new int[]{0, -1, 0});
        add(first, new int[]{0, -1, 0}, open, logs, chars);
        boolean tooBig = false;
        int faces = 0;
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int side = 0; side < 6; side++) {
                int[] s = STEPS[side];
                int x = c[0] + s[0], y = c[1] + s[1], z = c[2] + s[2];
                if (x == 0 && y == 0 && z == 0) { // the crown closes it
                    faces++;
                    continue;
                }
                if (seen.contains(key(x, y, z))) continue;
                Cell at = world.at(x, y, z, side);
                if (at == null) return null;
                switch (at) {
                    case WALL -> faces++;
                    case VENT -> {
                        faces++;
                        vents.add(key(x, y, z));
                    }
                    case LEAK -> {
                        if (leaked.add(key(x, y, z))) leaks.add(new int[]{x, y, z});
                    }
                    default -> {
                        if (!inReach(x, y, z) || open.size() + logs.size() + chars.size() >= MOST) {
                            tooBig = true;
                            continue;
                        }
                        seen.add(key(x, y, z));
                        int[] p = {x, y, z};
                        add(at, p, open, logs, chars);
                        queue.add(p);
                    }
                }
            }
        }
        return new Scan(open, logs, chars, leaks, vents.size(), faces, tooBig);
    }

    private static void add(Cell at, int[] p, List<int[]> open, List<int[]> logs, List<int[]> chars) {
        (at == Cell.LOG ? logs : at == Cell.CHAR ? chars : open).add(p);
    }

    // ---- its settings ----

    /** The burn-at stepper's range and step (°C), and where it starts. */
    public static final int LOWEST_C = 350, HIGHEST_C = 650, STEP_C = 25, DEFAULT_C = 450;

    /** What's kept for a kiln (ConcordData): the temperature its burner holds (°C), and the logs it was last lit with (item ids, most first). */
    public record Setting(int burnAtC, List<String> kinds) {
        public static final Setting NONE = new Setting(DEFAULT_C, List.of());

        public Setting at(int c) {
            return new Setting(Math.max(LOWEST_C, Math.min(HIGHEST_C, c)), kinds);
        }

        public Setting with(List<String> logs) {
            return new Setting(burnAtC, List.copyOf(logs));
        }
    }

    // ---- the burn ----

    /** Not lit; burning (drying, then carbonising); sealed and cooling; done (its logs are charred stacks); gone out (opened while it burnt). */
    public enum Phase { UNLIT, BURNING, SEALED, DONE, OUT }

    /** Charcoal an item is (kg): the fuel table's. */
    public static final double CHARCOAL_KG = 0.5;
    /**
     * Carbonising: the share of the dry wood left a second at T0 (1/120: a charge carbonised in under a
     * game day at 450 °C; softened from days, so a burn is about a day and a half from lighting to
     * opening), rising with temperature as E/R; nothing under FROM (250 °C).
     */
    private static final double RATE = 1 / 120.0, T0 = 723.15, E_R = 8_000, FROM = 523.15;
    /** Heat of the volatiles burning (J/kg: the wood's less the charcoal's share) and the air a kg takes (kg). */
    private static final double VOLATILE_HEAT = 12e6, VOLATILE_AIR = 4;
    /** Dry wood burning in the lit zone (before there are volatiles), and charcoal burning (J/kg, kg of air a kg). */
    private static final double WOOD_HEAT = 19e6, WOOD_AIR = 6, CHAR_HEAT = 29e6, CHAR_AIR = 11;
    /** Air never all meets what it could burn in a packed charge: the share of it that does. */
    private static final double MIXING = 0.67;
    /**
     * Heat water takes to boil off (J/kg), and where it boils (K): water's own at the boil
     * (2257 kJ/kg; it was 2440, which is what it takes at the air's warmth, and the charge's water is
     * already warmed to the boil by then).
     */
    public static final double LATENT = dev.concord.sim.flows.Phase.WATER.latent(), BOILS = 373.15;
    /** Heat a kg holds a kelvin (J/kgK): dry wood, water, charcoal. */
    private static final double WOOD_CP = 1500, WATER_CP = 4186, CHAR_CP = 1000;
    /** Sealed when what's left of the wood falls under this share of it (the smoke's thin and blue). */
    public static final double SEALS_AT = 0.03;
    /** Cool enough to open without the charcoal catching (K: 150 °C); opened hotter than HOT (200 °C), a share flares and is lost. */
    public static final double OPENS_AT = 423.15, HOT = 473.15, FLARES = 0.25;
    /** The vents' least opening while it burns (a burner never shuts them on a lit charge), and how fast a burner moves them (a second). */
    public static final double LEAST = 0.02, MOVES = 0.05;
    /**
     * Each face of wall round the chamber: the J/K of its hot inner skin, and the W/K through it to
     * the air outside. Softened: a real kiln's walls hold days of heat; these are a thin wall's, so it
     * cools in about half a day.
     */
    public static final double WALL_HEAT = 3e3, WALL_LOSS = 8;
    /**
     * A vent wide open: a hole a quarter of a block square, its loss coefficient (about 2.5 on its own
     * area) as against the flue graph's grate (0.8 m bore), so vents side by side add their areas.
     */
    public static final double VENT_LOSS = 162;

    /**
     * Air a lit kiln's fire draws through its vents by itself (kg/s, a vent wide open), whatever its
     * flue does: what lights it while the chamber and flue are still cold.
     */
    public static final double KINDLES = 0.01;

    /** The air its charge gets (kg/s): what the flue draws through the vents, or the fire's own pull if that's more. */
    public static double air(double drawn, int vents, double open) {
        return Math.max(drawn, KINDLES * vents * open);
    }

    /** The loss coefficient of a kiln's vents together, so many opened so far (never quite shut: a sealed kiln still breathes a little). */
    public static double ventLoss(int vents, double open) {
        double area = Math.max(0.01, vents * open);
        return VENT_LOSS / (area * area);
    }

    /** The pull of the hot chamber itself (Pa): its column of gas, its height (m) at a temperature, against the air outside. */
    public static double draught(double height, double kelvin, double outside) {
        double rho = 101_325 / 287.05;
        return Math.max(0, 9.80665 * height * (rho / outside - rho / kelvin));
    }

    /** The share of the dry wood that's left as charcoal, carbonised at a temperature (K). */
    public static double yield(double kelvin) {
        return Math.min(0.40, 0.25 + 0.15 * Math.exp(-(kelvin - 623.15) / 120));
    }

    /** The share of the dry wood carbonised a second at a temperature (K). */
    public static double rate(double kelvin) {
        if (kelvin < FROM) return 0;
        return Math.min(0.05, RATE * Math.exp(-E_R * (1 / kelvin - 1 / T0)));
    }

    /**
     * A kiln's burn (kept by the game): its phase, what its charge holds (kg: dry wood, water, charcoal;
     * the dry wood and water it was lit with), its vents' opening, and the last second's heat (W, given
     * over the next), gas (kg/s up its flue) and charcoal burnt (kg).
     */
    public static final class Burn {
        public Phase phase = Phase.UNLIT;
        public double wood, water, charcoal, wood0, water0, open = 1;
        public double heat, gas, burnt;

        /** Lit with a charge of logs (each kg, its moisture as a share of it); gone out, it carries on with what it had. */
        public void light(int logs, double kg, double moisture) {
            if (phase != Phase.OUT) {
                wood = wood0 = logs * kg * (1 - moisture);
                water = water0 = logs * kg * moisture;
                charcoal = 0;
                open = 1;
            }
            phase = Phase.BURNING;
        }

        /** Opened (a gap in its walls): burning, it goes out; sealed and still hot, a share of its charcoal flares and is lost, and it's done. */
        public void opened(double kelvin) {
            if (phase == Phase.BURNING) {
                phase = Phase.OUT;
                heat = gas = 0;
            } else if (phase == Phase.SEALED) {
                if (kelvin > HOT) charcoal *= 1 - FLARES;
                phase = Phase.DONE;
            }
        }

        /** Its stacks opened and the logs gone: ready to stack again. */
        public void emptied() {
            phase = Phase.UNLIT;
            wood = water = charcoal = wood0 = water0 = heat = gas = burnt = 0;
            open = 1;
        }

        /** J/K its charge holds (the chamber's walls are the game's). */
        public double capacity() {
            return wood * WOOD_CP + water * WATER_CP + charcoal * CHAR_CP;
        }

        /** Whole charcoal it would give now. */
        public int items() {
            return (int) Math.floor(charcoal / CHARCOAL_KG + 1e-9);
        }

        /** Charcoal it should give in all, carbonising the rest at a temperature (items). */
        public int expect(double kelvin) {
            return (int) Math.floor((charcoal + wood * Kiln.yield(kelvin)) / CHARCOAL_KG + 1e-9);
        }

        /** Drying while there's more than a fiftieth of its water left. */
        public boolean drying() {
            return phase == Phase.BURNING && water > 0.02 * water0;
        }

        /** How far it's got, 0 to 1: drying the first fifth, carbonising the rest. */
        public double progress() {
            if (phase == Phase.SEALED || phase == Phase.DONE) return 1;
            double dried = water0 <= 0 ? 1 : 1 - water / water0, charred = wood0 <= 0 ? 0 : 1 - wood / wood0;
            return Math.max(0, Math.min(1, 0.2 * dried + 0.8 * Math.min(1, charred / (1 - SEALS_AT))));
        }

        /**
         * A second burning at a temperature (K) with the air the vents let in (kg): carbonising, and the
         * heat the air burns out of it. What it gives off goes up the flue as gas (the volatiles, what
         * burnt, the steam: steam's the game's, from boil()).
         */
        public void step(double kelvin, double air, double seconds) {
            heat = gas = burnt = 0;
            if (phase != Phase.BURNING || seconds <= 0) return;
            double turned = Math.min(wood, wood * rate(kelvin) * seconds);
            double y = Kiln.yield(kelvin);
            wood -= turned;
            charcoal += turned * y;
            double volatiles = turned * (1 - y);
            double mixed = Math.max(0, air) * MIXING * seconds;
            // The volatiles burn first; air past them burns what's by the vents, wood and charcoal as
            // there's of each (all wood at first; the charcoal it costs at the end is what a late seal loses).
            double vol = Math.min(volatiles, mixed / VOLATILE_AIR);
            heat += vol * VOLATILE_HEAT;
            mixed -= vol * VOLATILE_AIR;
            double solid = 0;
            if (mixed > 0 && wood + charcoal > 0) {
                double share = kelvin < FROM ? 1 : wood / (wood + charcoal);
                double w = Math.min(wood, mixed * share / WOOD_AIR), c = Math.min(charcoal, mixed * (1 - share) / CHAR_AIR);
                wood -= w;
                charcoal -= c;
                burnt = c;
                solid = w + c;
                heat += w * WOOD_HEAT + c * CHAR_HEAT;
            }
            gas = (volatiles + solid) / seconds;
            heat /= seconds;
        }

        /**
         * Its water boils off while it's at or over BOILS: the heat over it (capacity, J/K, at kelvin) goes
         * into the water first. The temperature it's left at, and the steam it gave (kg).
         */
        public double[] boil(double kelvin, double capacity) {
            if (water <= 0 || kelvin <= BOILS) return new double[]{kelvin, 0};
            double over = (kelvin - BOILS) * capacity;
            double steam = Math.min(water, over / LATENT);
            water -= steam;
            return new double[]{BOILS + (over - steam * LATENT) / capacity, steam};
        }

        /**
         * Its second: sealed once its wood's all but carbonised (the smoke's gone thin and blue: tended or
         * not, as softened, so a kiln left alone doesn't burn its charcoal away); while its burner tends it,
         * the vents worked towards the temperature set (K). Untended, the vents stay as they are.
         */
        public void tend(double kelvin, double target, boolean tended) {
            if (phase != Phase.BURNING) return;
            if (!drying() && wood <= SEALS_AT * wood0) {
                phase = Phase.SEALED;
                open = 0;
                return;
            }
            if (!tended) return;
            double want = (target - kelvin) / 100;
            open = Math.max(LEAST, Math.min(1, open + Math.max(-MOVES, Math.min(MOVES, want * MOVES * 4))));
        }

        /** Sealed and cool enough to open: done. */
        public void cooled(double kelvin) {
            if (phase == Phase.SEALED && kelvin <= OPENS_AT) phase = Phase.DONE;
        }

        /** The vents' opening the flue network sees: shut sealed, done or out. */
        public double vents() {
            return phase == Phase.BURNING ? open : 0;
        }
    }
}
