package dev.concord.liquid;

import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;

/**
 * A block that joins the pipes as a feed of its own, a source or a sink (a boiler's valves, a
 * condenser's parts, an oven's offtake and heating walls, a barrel stand, a machine's slot): what
 * the flood sees it as, and what the network builds it as. What it gives or takes each tick is
 * its {@link FluidPort}.
 */
public interface PipeFeed {
    /** As PipeFlood sees it: its fluid ("" for any) and the sides pipes join it on. */
    PipeFlood.At at();

    /** What the network builds it as. */
    Feed feed();
}
