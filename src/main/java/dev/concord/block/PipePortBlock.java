package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A pipe port (slice 4): a block a liquid pipe passes through, so a pipe can leave a room without a
 * hole in its wall (a room sees a full block). Its bore is the narrowest pipe joined to it.
 */
public class PipePortBlock extends Block {
    public static final MapCodec<PipePortBlock> CODEC = simpleCodec(PipePortBlock::new);

    public PipePortBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /** The narrowest pipe beside it (m); 50 mm with none. */
    public static double bore(BlockGetter level, BlockPos pos) {
        double b = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            if (level.getBlockState(pos.relative(d)).getBlock() instanceof PipeBlock f) b = Math.min(b, f.bore());
        }
        return b == Double.MAX_VALUE ? 0.05 : b;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }
}
