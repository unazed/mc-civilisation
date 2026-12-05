package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A cylinder's inlet in the liquid networks: a feed that takes steam (the pipes see it as a sink
 * joined one way, out to the air). Each tick its engine says how much its strokes want (demand) and
 * EnginePorts lets that much through before the step; after it, it notes the steam's pressure and
 * temperature at the inlet and what went in. Nothing's kept: an engine starts from what's there.
 */
public class CylinderBlockEntity extends BlockEntity {
    private double demand, gauge, kelvin = dev.concord.sim.flows.Fluid.AMBIENT, taken;
    private long seen = Long.MIN_VALUE;

    public CylinderBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.CYLINDER_ENTITY.get(), pos, state);
    }

    /** As the network's built: no flow of its own until its engine asks. */
    public Feed feed() {
        return new Feed(false, 0, 0, Boilers.STEAM_FALLBACK, null);
    }

    /** What its strokes want (kg/s). */
    public double demand() {
        return demand;
    }

    void demand(double kgPerSecond) {
        demand = Math.max(0, kgPerSecond);
    }

    /** After a steam network's step: the inlet's gauge pressure (Pa) and temperature (K), and what went in (kg/s). */
    public void read(double gauge, double kelvin, double taken, long now) {
        this.gauge = gauge;
        this.kelvin = kelvin;
        this.taken = Math.max(0, taken);
        this.seen = now;
    }

    /** Whether a steam pipe fed it this tick (or the last). */
    boolean fed(long now) {
        return now - seen <= 1;
    }

    double gauge() {
        return gauge;
    }

    double kelvin() {
        return kelvin;
    }

    double taken() {
        return seen == Long.MIN_VALUE ? 0 : taken;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) dev.concord.liquid.Liquids.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) dev.concord.liquid.Liquids.remove(level, worldPosition);
    }
}
