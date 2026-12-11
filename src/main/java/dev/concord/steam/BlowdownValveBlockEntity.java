package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A blowdown valve in the liquid networks: a source of water, a reservoir standing for the drum's
 * water at the valve (FluidPorts sets its pressure, its temperature and what it carries each tick,
 * and shuts it while the valve's shut or dry).
 */
public class BlowdownValveBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    public BlowdownValveBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.BLOWDOWN_VALVE_ENTITY.get(), pos, state);
    }

    public boolean open() {
        return getBlockState().hasProperty(BlowdownValveBlock.OPEN) && getBlockState().getValue(BlowdownValveBlock.OPEN);
    }

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed("water", Cells.ALL);
    }

    @Override
    public Feed feed() {
        return new Feed(true, BlowdownValveBlock.MOST, 0, dev.concord.sim.flows.Boiler.BOILS - 1, null);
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

    /**
     * The drum's water at it, no hotter than the boil (what's over flashes off as it leaves),
     * carrying what the drum's does; shut while it's shut, dry or cold of water.
     */
    @Override
    public Offer offers(String fluid) {
        BoilerBlockEntity drum = level == null ? null : Boilers.owner(level, worldPosition);
        if (drum == null || !drum.formed() || !"water".equals(fluid) || !open() || !drum.wet(worldPosition) || drum.blowable() <= 1e-6) return null;
        double most = Math.min(BlowdownValveBlock.MOST * dev.concord.liquid.FluidPort.TICK, drum.blowable());
        return Offer.at(drum.blown().weighing(most), drum.pressureAt(worldPosition));
    }

    @Override
    public void gave(dev.concord.sim.flows.Parcel water) {
        BoilerBlockEntity drum = level == null ? null : Boilers.owner(level, worldPosition);
        if (drum != null && "water".equals(water.fluid())) drum.blew(water.kg());
    }
}
