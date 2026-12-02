package dev.concord.power;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Creative only: a load on the face it was placed against, to try stress before there are machines.
 * Right-click steps it through LOADS (N·m against whichever way it turns; sneak to step back).
 */
public class TestLoadBlock extends KineticBlock {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final double[] LOADS = {0, 100, 250, 500, 750, 1000, 1500, 2000};
    public static final IntegerProperty LOAD = IntegerProperty.create("load", 0, LOADS.length - 1);
    public static final MapCodec<TestLoadBlock> CODEC = simpleCodec(TestLoadBlock::new);

    public TestLoadBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LOAD, 3));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LOAD);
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
        return new Kinetics.Part(pos.asLong(), 2, Double.POSITIVE_INFINITY, 0, 0, LOADS[state.getValue(LOAD)]);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        int n = LOADS.length, i = (state.getValue(LOAD) + (player.isShiftKeyDown() ? n - 1 : 1)) % n;
        BlockState now = state.setValue(LOAD, i);
        level.setBlock(pos, now, 3);
        if (level instanceof ServerLevel sl) Power.update(sl, pos, part(sl, pos, now));
        player.displayClientMessage(Component.translatable("concord.power.test_load", Math.round(LOADS[i])), true);
        return InteractionResult.CONSUME;
    }
}
