package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.flows.BoilerShape;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Boiler plate with a pipe fitting: a feed valve (a check valve with a float: water pipes open toward
 * it feed the drum, never the other way, and it shuts at the working level) or a steam valve (steam
 * pipes open toward it take the drum's steam). Pipes join it on any face, as a creative feed's do.
 */
public class BoilerPortBlock extends BoilerShellBlock implements EntityBlock {
    public static final MapCodec<BoilerPortBlock> CODEC = simpleCodec(p -> new BoilerPortBlock(p, true));

    private final boolean feed;

    public BoilerPortBlock(Properties properties, boolean feed) {
        super(properties);
        this.feed = feed;
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /** A feed valve (else a steam valve). */
    public boolean feed() {
        return feed;
    }

    @Override
    public BoilerShape.Part part() {
        return feed ? BoilerShape.Part.FEED : BoilerShape.Part.STEAM;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BoilerPortBlockEntity(pos, state);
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
