package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.settlement.Markets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A market's counter: customers stand at its front, the way it faces, and the shopkeeper behind it (settlement/Markets). It's set down facing whoever places it; the wrench turns it. */
public class MarketCounterBlock extends Block implements Wrenchable, Carded {
    public static final MapCodec<MarketCounterBlock> CODEC = simpleCodec(MarketCounterBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape TOP = Block.box(0, 14, 0, 16, 16, 16),
            ALONG_X = Shapes.or(Block.box(0, 0, 1, 16, 14, 15), TOP), ALONG_Z = Shapes.or(Block.box(1, 0, 0, 15, 14, 16), TOP);

    public MarketCounterBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.Z ? ALONG_X : ALONG_Z;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (side.getAxis() != Direction.Axis.Y && state.getValue(FACING) != side) level.setBlock(pos, state.setValue(FACING, side), 3);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this) && !level.isClientSide) Markets.refitted();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        if (!now.is(this) && !level.isClientSide) Markets.refitted();
        super.onRemove(state, level, pos, now, moved);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.WRENCH, "faces");
    }
}
