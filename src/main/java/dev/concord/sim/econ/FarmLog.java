package dev.concord.sim.econ;

import java.util.Map;
import java.util.UUID;

/** One farm's day so far (or a bakehouse's: its products as "crops", their standard work as the load): worker ticks, each worker's weighted ticks, and per crop item the load of its harvests and units made. */
public interface FarmLog {
    double ticks();

    Map<UUID, Double> weight();

    /** Item to {load, units}, in the order first harvested. */
    Map<String, double[]> crops();

    /** What went into each thing made: item to what was used on it (items, for all the units made). */
    default Map<String, Map<String, Double>> inputs() {
        return Map.of();
    }

    /** What the place used up for everything it made (a pen's feed, a furnace's charge): shared out as its hours are. */
    default Map<String, Double> used() {
        return Map.of();
    }

    /** Whether a day it makes nothing goes on what it makes next (a pen: its animals are fed for days before they give anything). */
    default boolean keeps() {
        return false;
    }
}
