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
 * water at the valve (BoilerPorts sets its pressure, its temperature and what it carries each tick,
 * and shuts it while the valve's shut or dry).
 */
public class BlowdownValveBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed {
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
}
