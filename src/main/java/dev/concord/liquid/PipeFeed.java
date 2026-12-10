package dev.concord.liquid;

import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;

/**
 * A block that joins the pipes as a feed of its own, a source or a sink (a by-product oven's offtake
 * and heating walls, a condenser's gas outlet and tar tap): what the flood sees it as, and what the
 * network builds it as. Each tick's settings are its ports' (ByProductPorts).
 */
public interface PipeFeed {
    /** As PipeFlood sees it: its fluid ("" for any) and the sides pipes join it on. */
    PipeFlood.At at();

    /** What the network builds it as. */
    Feed feed();
}
