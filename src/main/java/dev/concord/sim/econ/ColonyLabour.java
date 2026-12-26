package dev.concord.sim.econ;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A colony's labour books, as its day close reads and writes them. */
public interface ColonyLabour {
    /** The game day last closed (-1: none). */
    long day();

    void setDay(long day);

    /** Rolling hours and units a day per item. */
    Map<String, double[]> labour();

    /** Today's hours and units per item (research points come in here as they're made). */
    Map<String, double[]> today();

    /** Rolling amounts a day of what was used to make each item: over its units, what one takes. */
    default Map<String, Map<String, Double>> inputs() {
        return new java.util.HashMap<>();
    }

    /** What's gone into places that have made nothing since ({@link FarmLog#keeps}), by position. */
    default Map<Long, Waiting> waiting() {
        return new java.util.HashMap<>();
    }

    /** Worker ticks and things used with nothing yet to show for them. */
    record Waiting(double ticks, Map<String, Double> used) {
    }

    /** Today's farms by position. */
    Map<Long, ? extends FarmLog> farms();

    /** The farm's crop mix as hour shares by item, in mix order (empty without a mix). */
    Map<String, Double> mixShares(long farm);

    /** Whether it's something farms grow: made in harvests days apart, so its labour is averaged over longer. */
    default boolean crop(String item) {
        return false;
    }

    /** Labour per unit as it stands now: the rolling averages, else recipes or a base value. */
    double labourOf(String item);

    /**
     * What a unit's makers added to it: for a processed good (flour, bread) the work alone,
     * without its inputs' value, which their makers were already credited with; else labourOf.
     */
    default double addedOf(String item) {
        return labourOf(item);
    }

    /** The rolling averages moved: anything worked out from them is stale. */
    void labourChanged();

    /** The colony's villagers, in order. */
    List<UUID> villagers();

    ValueState value(UUID villager);
}
