package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.power.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** A bed's turning part (a KineticBlockEntity), which also tells Engines it's there. */
public class EngineBedBlockEntity extends KineticBlockEntity {
    public EngineBedBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.ENGINE_BED_ENTITY.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) Engines.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) Engines.remove(level, worldPosition);
    }
}
