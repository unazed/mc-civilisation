package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A hotwell in the liquid networks: a source of water (sim/flows/Feed) with no push of its own, its
 * reservoir held each tick at the pressure at its foot and its water's temperature (CondenserPorts),
 * so water comes out only as the pipes on it draw. It notes what was drawn.
 */
public class HotwellBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    private double drawn;
    private final dev.concord.sim.Since at = new dev.concord.sim.Since();

    public HotwellBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.HOTWELL_ENTITY.get(), pos, state);
    }

    @Override
    public dev.concord.sim.flows.PipeFlood.At at() {
        return dev.concord.sim.flows.PipeFlood.At.feed("water");
    }

    @Override
    public Feed feed() {
        return new Feed(true, BoilerPortBlockEntity.MOST, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    /** After a network's step: the water drawn off this tick (kg/s). */
    public void drew(double kgPerSecond, long now) {
        drawn = Math.max(0, kgPerSecond);
        at.mark(now);
    }

    double drawn(long now) {
        return at.within(now, 1) ? drawn : 0;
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

    /** Its condenser's water at the pressure at its foot, carrying the ammonia it caught (a gas cooler's liquor); never more a tick than it holds, shared over its hotwells. */
    @Override
    public Offer offers(String fluid) {
        Condensers.Unit u = level == null ? null : Condensers.at(level, worldPosition);
        if (u == null || !"water".equals(fluid) || u.state.water <= 0.01) return null;
        dev.concord.sim.flows.Fluid w = dev.concord.sim.flows.Fluid.WATER;
        double most = Math.min(BoilerPortBlockEntity.MOST * dev.concord.liquid.FluidPort.TICK, u.state.water / Math.max(1, u.hotwells()));
        dev.concord.sim.flows.Parcel water = dev.concord.sim.flows.Parcel.of("water", most, u.state.kelvin)
                .carrying(w.share("ammonia"), u.state.water > 1e-9 ? Math.min(1, u.state.ammonia / u.state.water) : 0, w.shares());
        return Offer.at(water, dev.concord.sim.flows.Condenser.hotwellGauge(u.hotwells(), u.state));
    }

    @Override
    public void gave(dev.concord.sim.flows.Parcel water) {
        if (level != null) drew(water.kg() / dev.concord.liquid.FluidPort.TICK, level.getGameTime());
    }
}
