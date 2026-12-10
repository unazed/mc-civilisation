package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.Coking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A coal bed in a beehive oven once it's coked: drawn by its collier or broken by hand, it gives its
 * share of the coke the oven made (Beehives.draw); it drops nothing of itself.
 */
public class CokeBedBlock extends Block {
    public static final MapCodec<CokeBedBlock> CODEC = simpleCodec(CokeBedBlock::new);

    public CokeBedBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(CoalBedBlock.LAYERS, Coking.FULL));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CoalBedBlock.LAYERS);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Block.box(0, 0, 0, 16, state.getValue(CoalBedBlock.LAYERS) * 16.0 / Coking.FULL, 16);
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (level instanceof ServerLevel sl && !player.isCreative()) dev.concord.settlement.Beehives.brokenByHand(sl, pos);
        return super.playerWillDestroy(level, pos, state, player);
    }
}
