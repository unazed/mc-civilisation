package dev.concord.sim;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Kinds of work: what skill is in (the owner's call: skill belongs to the work, not to a job). A
 * villager's experience is ticks per work; a profession is only the job's label and its numbers,
 * and a workshop's machines say which work each process is. Heavy or light: what it does to hunger.
 * A hand machine with no work named for it here is a work of its own, under its block's id (the
 * owner's call: skill comes of the machine worked at), so another mod's station needs no entry.
 */
public final class Works {
    private Works() {
    }

    public record Work(String id, boolean heavy) {
    }

    public static final Work FARMING = new Work("farming", true);
    public static final Work MILLING = new Work("milling", true);
    public static final Work BAKING = new Work("baking", true);
    public static final Work STUDYING = new Work("studying", false);
    public static final Work MINING = new Work("mining", true);
    /** Fetching and carrying in a workshop: work (it tires and feeds hunger) but no skill to speak of; not listed as one. */
    public static final Work CARRYING = new Work("carrying", true);
    public static final Work FORESTRY = new Work("forestry", true);

    public static final Work CHARRING = new Work("charring", true);
    /** Tar distilling: charging a still, stoking it, turning its run-off at each cut, drawing and breaking out its pitch. */
    public static final Work DISTILLING = new Work("distilling", true);
    /** Ore dressing: raking crushed ore over a washing table. */
    public static final Work WASHING = new Work("washing", true);
    /** Herding: keeping a pen's trough filled and its animals tended. */
    public static final Work HERDING = new Work("herding", true);
    /** Smelting: charging a furnace, working its blower, tapping it. */
    public static final Work SMELTING = new Work("smelting", true);
    /** Smithing: hammering hot metal into tools at an anvil. */
    public static final Work SMITHING = new Work("smithing", true);
    /** Tailoring: cutting and sewing leather into clothes at a tailor's bench. */
    public static final Work TAILORING = new Work("tailoring", false);
    /** Shopkeeping: filling a market's shelves and serving at its counter. */
    public static final Work SHOPKEEPING = new Work("shopkeeping", false);
    public static final List<Work> ALL = List.of(FARMING, MILLING, BAKING, STUDYING, MINING, CARRYING, FORESTRY, CHARRING, DISTILLING, WASHING, HERDING, SMELTING, SMITHING, TAILORING, SHOPKEEPING);

    public static Work of(String id) {
        for (Work w : ALL) if (w.id().equals(id)) return w;
        return null;
    }

    /** The work kept under this id: one of those here, else a machine's own (heavy, as work at a machine is). */
    public static Work kept(String id) {
        Work w = of(id);
        return w != null ? w : new Work(id, true);
    }

    /** Whether a work is a machine's own (kept under its block's id) rather than one named here. */
    public static boolean machines(String id) {
        return id.indexOf(':') >= 0;
    }

    /**
     * Experience saved under the old profession keys, moved to works: a farmer's to farming, a
     * scholar's to studying, a miner's to mining, and a baker's half to milling and half to baking.
     * Keys that are already works stay as they are.
     */
    public static Map<String, Long> migrate(Map<String, Long> old) {
        Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, Long> e : old.entrySet()) {
            long t = e.getValue();
            switch (e.getKey()) {
                case "farmer" -> out.merge(FARMING.id(), t, Long::sum);
                case "scholar" -> out.merge(STUDYING.id(), t, Long::sum);
                case "miner" -> out.merge(MINING.id(), t, Long::sum);
                case "baker" -> {
                    out.merge(MILLING.id(), t / 2, Long::sum);
                    out.merge(BAKING.id(), t - t / 2, Long::sum);
                }
                default -> out.merge(e.getKey(), t, Long::sum);
            }
        }
        return out;
    }
}
