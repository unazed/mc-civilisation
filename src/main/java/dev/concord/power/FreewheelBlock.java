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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/**
 * A freewheel (an overrunning clutch, either way round): its input is the block it was placed
 * against. The input drives the output; when the output would drive the input (it's running ahead,
 * a flywheel coasting, a stronger source beyond) it lets go, and locks again once the input
 * catches up. LOCKED is set by {@link Power}.
 */
public class FreewheelBlock extends KineticBlock implements Coupling {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty LOCKED = BooleanProperty.create("locked");
    public static final MapCodec<FreewheelBlock> CODEC = simpleCodec(FreewheelBlock::new);
    public static final double INERTIA = 1, RATING = 1200, FRICTION = 2;

    public FreewheelBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LOCKED, true));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LOCKED);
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
        Direction f = state.getValue(FACING);
        return face == f || face == f.getOpposite() && state.getValue(LOCKED);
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
        out.add(tip("freewheel"));
        out.add(tip("clutch_side"));
        out.add(tip("body", INERTIA, FRICTION));
    }

    @Override
    public Direction input(BlockState state) {
        return state.getValue(FACING);
    }

    @Override
    public boolean active(BlockState state) {
        return true;
    }

    @Override
    public boolean joined(BlockState state) {
        return state.getValue(LOCKED);
    }

    @Override
    public BlockState join(BlockState state, boolean on) {
        return state.setValue(LOCKED, on);
    }

    @Override
    public double capacity() {
        return 0;
    }
}
