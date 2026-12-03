package dev.concord.block;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A well head's place in the liquid networks (it holds nothing: its water is the chunk's aquifer). */
public class WellBlockEntity extends BlockEntity {
    public WellBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.WELL_ENTITY.get(), pos, state);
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
