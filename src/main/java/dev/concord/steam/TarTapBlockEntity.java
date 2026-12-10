package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A tar tap in the liquid networks: a source of tar (sim/flows/Feed) with no push of its own, its
 * reservoir held each tick at the pressure at the foot of the hotwell over it (ByProductPorts), so
 * the tar comes out only as the pipes draw; joined on every face but the top.
 */
public class TarTapBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed {
    public TarTapBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.TAR_TAP_ENTITY.get(), pos, state);
    }

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed(dev.concord.sim.flows.Fluid.TAR.name(), Cells.ALL & ~(1 << Direction.UP.ordinal()));
    }

    @Override
    public Feed feed() {
        return new Feed(true, BoilerPortBlockEntity.MOST, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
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
