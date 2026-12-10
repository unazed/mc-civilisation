package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An offtake in the liquid networks: a source of coal gas (sim/flows/Feed), given each tick its share of the raw gas its oven makes (ByProductPorts).
 */
public class OfftakeBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed {
    /** The most it passes (kg/s), and how hard it pushes before the rest flares off its bleeder (Pa over the outside). */
    public static final double MOST = 0.2, BLEEDS = 3000;

    public OfftakeBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.OFFTAKE_ENTITY.get(), pos, state);
    }

    /** A pipe joins it on its opening only. */
    @Override
    public PipeFlood.At at() {
        BlockState st = getBlockState();
        int open = st.hasProperty(OfftakeBlock.FACING) ? 1 << st.getValue(OfftakeBlock.FACING).ordinal() : Cells.ALL;
        return PipeFlood.At.feed(dev.concord.sim.flows.Fluid.COAL_GAS.name(), open);
    }

    @Override
    public Feed feed() {
        return new Feed(true, MOST, BLEEDS, 873.15, null);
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
