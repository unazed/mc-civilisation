package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A gas outlet in the liquid networks: a source of coal gas (sim/flows/Feed) with no push of its own,
 * its reservoir held each tick at its shell's pressure (FluidPorts), so the gas goes only where
 * the pipes take it; joined on every face but the shell's.
 */
public class GasOutletBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    /** The most it passes (kg/s). */
    public static final double MOST = 0.2;

    public GasOutletBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.GAS_OUTLET_ENTITY.get(), pos, state);
    }

    /** Its shell's place. */
    public BlockPos shell() {
        return worldPosition.relative(GasOutletBlock.shell(getBlockState()));
    }

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed(dev.concord.sim.flows.Fluid.COAL_GAS.name(), Cells.ALL & ~(1 << GasOutletBlock.shell(getBlockState()).ordinal()));
    }

    @Override
    public Feed feed() {
        return new Feed(true, MOST, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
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

    /** Its shell's clean gas at the shell's pressure, no more than there is. */
    @Override
    public Offer offers(String fluid) {
        dev.concord.sim.flows.Fluid gas = dev.concord.sim.flows.Fluid.COAL_GAS;
        Condensers.Unit u = level == null || !gas.name().equals(fluid) ? null : Condensers.at(level, shell());
        if (u == null || !u.gas(level.getGameTime()) || u.state.gas <= 1e-6) return null;
        double most = Math.min(MOST * dev.concord.liquid.FluidPort.TICK, u.state.gas);
        return Offer.at(new dev.concord.sim.flows.Parcel(gas.name(), most, u.state.gasKelvin, u.state.clean.clone()), u.state.pascals - dev.concord.sim.flows.Fluid.ATMOSPHERE);
    }

    @Override
    public void gave(dev.concord.sim.flows.Parcel gas) {
        Condensers.Unit u = level == null ? null : Condensers.at(level, shell());
        if (u != null) u.gasDrawn += gas.kg() / dev.concord.liquid.FluidPort.TICK;
    }
}
