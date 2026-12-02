package dev.concord.power;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/**
 * Creative only, for trying networks before the wheels: drives the face it was placed against,
 * STALL N·m held still, freewheeling at FREE rad/s (about 19 rpm).
 */
public class TestEngineBlock extends KineticBlock {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final MapCodec<TestEngineBlock> CODEC = simpleCodec(TestEngineBlock::new);
    public static final double STALL = 1500, FREE = 2;

    public TestEngineBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = defaultBlockState().setValue(FACING, context.getClickedFace().getOpposite());
        return Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return face == state.getValue(FACING);
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), 20, Double.POSITIVE_INFINITY, STALL, STALL / FREE, 0);
    }
}
