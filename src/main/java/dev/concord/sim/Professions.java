package dev.concord.sim;

import java.util.ArrayList;
import java.util.List;

/**
 * The kinds of work, each the one place its names live. A profession is what a villager's
 * experience is kept under (saved in worlds, and the wage baskets' key); its block is the
 * timetable block kind that sends someone there (saved in timetables); its workplace is the kind
 * of structure it's done at (the lang keys concord.workplace.* and job kinds). Ties in job
 * allocation go by the list's order. Heavy work makes villagers hungry at the manual rate, light
 * work at the study rate. Plain Java: the client reads it too.
 */
public final class Professions {
    private Professions() {
    }

    /**
     * seated: a workplace seats no more at once than it wants (a desk, one; a workshop, its
     * openings); otherwise blocks may overlap freely. from, to: the clock hours its workplaces can
     * be worked by default (the config's "&lt;block&gt;Hours"). colour: its timetable blocks'.
     * tiring: fatigue an hour of it adds, against an hour of sleep taking 1 off (the config's
     * "&lt;block&gt;Fatigue").
     */
    public record Profession(String id, String block, String workplace, boolean heavy, boolean seated, int from, int to, int colour,
                             double tiring) {
        /** Order on equal priority: earlier fills first. */
        public int tie() {
            return ALL.indexOf(this);
        }

        /** The work its skill is in. A workshop's is carrying: hand work at its machines trains that work's own skill. */
        public Works.Work work() {
            return switch (id) {
                case "scholar" -> Works.STUDYING;
                case "miner" -> Works.MINING;
                case "workshop" -> Works.CARRYING;
                case "forester" -> Works.FORESTRY;
                case "collier" -> Works.CHARRING;
                case "stillman" -> Works.DISTILLING;
                case "herder" -> Works.HERDING;
                case "smelter" -> Works.SMELTING;
                case "shopkeeper" -> Works.SHOPKEEPING;
                default -> Works.FARMING;
            };
        }
    }

    public static final Profession FARMER = new Profession("farmer", "farm", "farm", true, false, 6, 18, 0xFF5DCAA5, 1.0);
    public static final Profession SCHOLAR = new Profession("scholar", "study", "desk", false, true, 6, 22, 0xFFAFA9EC, 0.6);
    /** Mining: underground, so any hour; as heavy as farming and a little more tiring. */
    public static final Profession MINER = new Profession("miner", "mine", "mine", true, false, 0, 24, 0xFF9A8F80, 1.2);

    /** Every profession, in the order ties are broken (food first). New ones go at the end: the People page lists skills in this order. */
    /** A workshop's workers: they take whatever task its board has (carrying, or turning a hand machine, whose work trains its own skill). */
    public static final Profession WORKSHOP = new Profession("workshop", "tend", "workshop", true, true, 0, 24, 0xFFB8A8D8, 1.0);

    /** Forestry: felling, coppicing and planting at a lodge, by day; heavy, and a little more tiring than farming. */
    public static final Profession FORESTER = new Profession("forester", "forest", "lodge", true, false, 6, 18, 0xFF7FA05A, 1.1);

    public static final Profession COLLIER = new Profession("collier", "clamp", "clamp", true, false, 6, 18, 0xFF8A8A8A, 1.1);
    /** A tar still's stillman: a still runs night and day, so any hour; heavy, hot work. */
    public static final Profession STILLMAN = new Profession("stillman", "still", "still", true, true, 0, 24, 0xFF6A5A3A, 1.1);
    /** A pen's herder: by day, as a farmer. */
    public static final Profession HERDER = new Profession("herder", "pen", "pen", true, false, 6, 18, 0xFFC9A66B, 1.0);
    /** A furnace's smelter: a smelt runs on once it's lit, so any hour; heavy, hot work. */
    public static final Profession SMELTER = new Profession("smelter", "furnace", "furnace", true, false, 0, 24, 0xFFC87F4A, 1.1);
    /** A market's shopkeeper: light work, into the evening; their standard day starts later than the rest's (Timetables.later), so the market's open when the others knock off. */
    public static final Profession SHOPKEEPER = new Profession("shopkeeper", "shop", "market", false, false, 6, 22, 0xFFD9584A, 0.6);
    public static final List<Profession> ALL = List.of(FARMER, WORKSHOP, SCHOLAR, MINER, FORESTER, COLLIER, STILLMAN, HERDER, SMELTER, SHOPKEEPER);

    /** Whether a job's work is serving the others: it makes nothing that can be counted, so its value is reckoned at what theirs comes to (PayModule.made). */
    public static boolean serves(String id) {
        return SHOPKEEPER.id().equals(id);
    }

    public static Profession byId(String id) {
        for (Profession p : ALL) if (p.id().equals(id)) return p;
        return null;
    }

    /** The profession a timetable block kind sends someone to, or null (a job block, the meal). */
    public static Profession byBlock(String block) {
        for (Profession p : ALL) if (p.block().equals(block)) return p;
        return null;
    }

    public static Profession byWorkplace(String workplace) {
        for (Profession p : ALL) if (p.workplace().equals(workplace)) return p;
        return null;
    }

    /** Every profession's id. */
    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Profession p : ALL) out.add(p.id());
        return out;
    }

    /** Every timetable block kind that sends someone to a workplace of a profession. */
    public static List<String> blocks() {
        List<String> out = new ArrayList<>();
        for (Profession p : ALL) out.add(p.block());
        return out;
    }
}
