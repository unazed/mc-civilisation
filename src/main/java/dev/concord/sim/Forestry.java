package dev.concord.sim;

import java.util.List;

/**
 * A forester's lodge's rules (the owner's design, 2026-12-06): stands on a grid, the trees grown on
 * them, felling and coppicing. A stand is one block of ground where a tree goes, every third block
 * each way from the lodge, so crowns have room. A species is felled (the whole tree, then a sapling
 * planted again) or coppiced (cut to a stool the first time, which then grows a clump of poles back:
 * fewer logs a cut, but more often and with nothing to plant). Conifers don't coppice. Pure.
 */
public final class Forestry {
    private Forestry() {
    }

    /** Blocks between stands each way. */
    public static final int SPACING = 3;
    /** Stands a novice forester looks after (the owner's call: a dozen). */
    public static final int STANDS_PER_WORKER = 12;
    /** What a ready stool gives when it's cut. */
    public static final int STOOL_LOGS = 3, STOOL_STICKS = 2;
    /** A stool's growth stages (0, cut, to READY), and its chance of growing one on a random tick. */
    public static final int READY = 3;
    public static final double STOOL_GROWTH = 3 / 7.0;
    /** A sapling's chance of growing a stage on a random tick, and its stages (vanilla's). */
    public static final double SAPLING_GROWTH = 1 / 7.0;
    public static final int SAPLING_STAGES = 2;

    /** A species: its key (the stool's), its sapling's and log's item ids, and whether it coppices. */
    public record Species(String key, String sapling, String log, boolean coppices) {
    }

    public static final List<Species> ALL = List.of(
            new Species("oak", "minecraft:oak_sapling", "minecraft:oak_log", true),
            new Species("birch", "minecraft:birch_sapling", "minecraft:birch_log", true),
            new Species("spruce", "minecraft:spruce_sapling", "minecraft:spruce_log", false),
            new Species("acacia", "minecraft:acacia_sapling", "minecraft:acacia_log", true),
            new Species("cherry", "minecraft:cherry_sapling", "minecraft:cherry_log", true));

    /** The stool keys, in order (the stool block's species property). */
    public static List<String> stools() {
        return ALL.stream().filter(Species::coppices).map(Species::key).toList();
    }

    public static Species bySapling(String id) {
        for (Species s : ALL) if (s.sapling().equals(id)) return s;
        return null;
    }

    public static Species byLog(String id) {
        for (Species s : ALL) if (s.log().equals(id)) return s;
        return null;
    }

    public static Species byKey(String key) {
        for (Species s : ALL) if (s.key().equals(key)) return s;
        return null;
    }

    /** Whether ground at (x, z) is a stand of a lodge at (lx, lz): on its grid. */
    public static boolean isStand(int lx, int lz, int x, int z) {
        return Math.floorMod(x - lx, SPACING) == 0 && Math.floorMod(z - lz, SPACING) == 0;
    }

    /** Foresters a lodge wants for its stands: one a STANDS_PER_WORKER, any stands at all get one. */
    public static int wanted(int stands) {
        return stands <= 0 ? 0 : Math.max(1, (int) Math.ceil(stands / (double) STANDS_PER_WORKER - 1e-9));
    }

    /** How long felling a tree of so many logs takes (ticks): a novice with an axe, a second a log and a little to start. */
    public static int fellTicks(int logs) {
        return 40 + 20 * Math.max(1, logs);
    }

    /** How long cutting a ready stool's poles takes (ticks). */
    public static int cutTicks() {
        return fellTicks(STOOL_LOGS);
    }

    /** Random ticks a sapling takes on average to become a tree. */
    public static double saplingTicks() {
        return SAPLING_STAGES / SAPLING_GROWTH;
    }

    /** Random ticks a stool at this stage takes on average to be ready. */
    public static double stoolTicks(int stage) {
        return Math.max(0, READY - stage) / STOOL_GROWTH;
    }
}
