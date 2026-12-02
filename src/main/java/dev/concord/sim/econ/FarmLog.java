package dev.concord.sim.econ;

import java.util.Map;
import java.util.UUID;

/** One farm's day so far (or a bakehouse's: its products as "crops", their standard work as the load): worker ticks, each worker's weighted ticks, and per crop item the load of its harvests and units made. */
public interface FarmLog {
    double ticks();

    Map<UUID, Double> weight();

    /** Item to {load, units}, in the order first harvested. */
    Map<String, double[]> crops();
}
