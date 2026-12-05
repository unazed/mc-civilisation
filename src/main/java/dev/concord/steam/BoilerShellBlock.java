package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.flows.BoilerShape;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Boiler plate: riveted wrought iron, the drum of a boiler joined face to face to its front
 * (BoilerShape). Lagged: each face open to the air loses a little heat. Feed valves, steam valves and
 * safety valves are plate with a fitting in it.
 */
public class BoilerShellBlock extends Block {
    public static final MapCodec<BoilerShellBlock> CODEC = simpleCodec(BoilerShellBlock::new);

    public BoilerShellBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /** What it is in a boiler's shell. */
    public BoilerShape.Part part() {
        return BoilerShape.Part.SHELL;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) Boilers.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) Boilers.changed(level, pos);
    }
}
