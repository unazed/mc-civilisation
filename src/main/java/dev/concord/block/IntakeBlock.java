package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An intake (slice 4): a strainer set in a river, lake or the sea, under water. It feeds the pipes
 * joined to it at the pressure of the water over it (9.8 kPa a block of depth), as much as they take:
 * the source of water. In the sea (an ocean or beach biome) the water is salty, 3.5%.
 */
public class IntakeBlock extends Block implements EntityBlock {
    public static final MapCodec<IntakeBlock> CODEC = simpleCodec(IntakeBlock::new);

    public IntakeBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new IntakeBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        dev.concord.liquid.Liquids.touched(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        dev.concord.liquid.Liquids.touched(level);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        dev.concord.liquid.Liquids.touched(level);
    }
}
