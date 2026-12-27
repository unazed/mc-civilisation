package dev.concord.power;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/**
 * Creative only, for trying networks: drives the face it was placed against, by default STALL N·m
 * held still and freewheeling at FREE rad/s (about 19 rpm); right-click to set both and its direction.
 */
public class TestEngineBlock extends KineticBlock implements dev.concord.block.Wrenchable {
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

    /** The wrench turns its shaft face to the side picked, unless a large cogwheel's teeth would be in the way there. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (state.getValue(FACING) == side) return true;
        BlockState turned = state.setValue(FACING, side);
        if (Cogs.blocked(level, pos, this, turned)) return false;
        level.setBlock(pos, turned, 3);
        Power.changed(level, pos);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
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
        return TestBench.part(level, pos, true);
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TestBenchBlockEntity(pos, state);
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                                                                  net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (level.isClientSide) return net.minecraft.world.InteractionResult.SUCCESS;
        if (player instanceof net.minecraft.server.level.ServerPlayer sp && level instanceof ServerLevel sl) TestBench.sendView(sp, sl, pos);
        return net.minecraft.world.InteractionResult.CONSUME;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.range(Card.Fact.STALL, 0, TestBench.MAX_TORQUE).range(Card.Fact.SPEED, TestBench.MIN_FREE, TestBench.MAX_FREE).does(Card.Button.USE, "screen");
    }
}
