package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A feed or steam valve's anchor in the liquid networks. The pipes see it as a feed (sim/flows/Feed)
 * joined one way: a feed valve a sink into the drum, a steam valve a source of steam out of it. Its
 * reservoir stands for the drum, held each tick at the drum's pressure (and a steam valve's at its
 * temperature) by FluidPorts, so the boiler's pressure changing rebuilds nothing.
 */
public class BoilerPortBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    /**
     * No cap of its own (kg/s, past anything a pipe carries): a valve passes what the pressure across
     * its opening and the pipes on it let through (the owner's call: filling took minutes at 2 kg/s).
     */
    public static final double MOST = 1000;

    public BoilerPortBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.BOILER_PORT_ENTITY.get(), pos, state);
    }

    public boolean feedValve() {
        return getBlockState().getBlock() instanceof BoilerPortBlock b && b.feed();
    }

    @Override
    public dev.concord.sim.flows.PipeFlood.At at() {
        return dev.concord.sim.flows.PipeFlood.At.feed(fluid());
    }

    /** The feed the liquid network builds it as: no push of its own, the drum's pressure set on it each tick. */
    @Override
    public Feed feed() {
        return feedValve() ? new Feed(false, MOST, 0, Boilers.STEAM_FALLBACK, null)
                : new Feed(true, MOST, 0, Boilers.STEAM_FALLBACK, null);
    }

    /** What it gives the network: steam (a steam valve), or nothing of its own (a feed valve takes what comes). */
    public String fluid() {
        return feedValve() ? "" : "steam";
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

    // ---- as a port (liquid/FluidPorts): its reservoir stands for the drum

    private BoilerBlockEntity drum() {
        BoilerBlockEntity b = level == null ? null : Boilers.owner(level, worldPosition);
        return b != null && b.formed() ? b : null;
    }

    /** A steam valve: the drum's steam at its pressure, no more a tick than the drum still holds (its step is once a second). */
    @Override
    public Offer offers(String fluid) {
        BoilerBlockEntity b = drum();
        if (b == null || feedValve() || b.drum().gauge() <= 0) return null;
        double most = Math.min(MOST * dev.concord.liquid.FluidPort.TICK, b.drawable());
        return Offer.at(new dev.concord.sim.flows.Parcel("steam", most, b.drum().kelvin(), b.steamShares()), b.pressureAt(worldPosition));
    }

    /** A feed valve: against the drum's pressure, its check valve shut by its float at the working level. */
    @Override
    public Take takes(String fluid, java.util.function.Supplier<dev.concord.sim.flows.Parcel> line) {
        BoilerBlockEntity b = drum();
        if (b == null || !feedValve()) return null;
        return (b.feeding() ? Take.open() : Take.SHUT).against(b.pressureAt(worldPosition));
    }

    @Override
    public void gave(dev.concord.sim.flows.Parcel steam) {
        BoilerBlockEntity b = level == null ? null : Boilers.owner(level, worldPosition);
        if (b != null && !steam.empty()) b.drew(steam);
    }

    @Override
    public void took(dev.concord.sim.flows.Parcel water) {
        BoilerBlockEntity b = level == null ? null : Boilers.owner(level, worldPosition);
        if (b != null && !water.empty()) b.fed(water);
    }
}
