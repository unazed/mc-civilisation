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
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * A wall bearing: a block of masonry with a shaft running through it on a bushing. Mechanically
 * a shaft (an axle out of both ends along its axis); as a building block, a full piece of wall.
 */
public class WallBearingBlock extends KineticBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final MapCodec<WallBearingBlock> CODEC = simpleCodec(WallBearingBlock::new);
    public static final double INERTIA = 0.5, RATING = 1600, FRICTION = 2;

    public WallBearingBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(AXIS, context.getClickedFace().getAxis());
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(AXIS);
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return face.getAxis() == state.getValue(AXIS);
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, FRICTION);
    }

    @Override
    protected void tips(java.util.List<net.minecraft.network.chat.Component> out) {
        out.add(tip("shears", RATING));
        out.add(tip("wall_bearing"));
        out.add(tip("body", INERTIA, FRICTION));
    }
}
