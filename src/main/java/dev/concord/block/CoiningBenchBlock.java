package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A Coining Bench: billets struck into its settlement's coin by hand (CoiningBenchBlockEntity). Inside a
 * Workshop's working space, or lining it, it's one of the workshop's machines, worked by its workers.
 */
public class CoiningBenchBlock extends Block implements net.minecraft.world.level.block.EntityBlock {
    public static final MapCodec<CoiningBenchBlock> CODEC = simpleCodec(CoiningBenchBlock::new);

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** A squared timber on its side, and the frame over it that holds the punch. */
    private static final java.util.Map<Direction, VoxelShape> SHAPES = java.util.Map.of(
            Direction.NORTH, Shapes.or(Block.box(0, 0, 3, 16, 7, 13), Block.box(1, 7, 7, 15, 16, 11)),
            Direction.SOUTH, Shapes.or(Block.box(0, 0, 3, 16, 7, 13), Block.box(1, 7, 5, 15, 16, 9)),
            Direction.EAST, Shapes.or(Block.box(3, 0, 0, 13, 7, 16), Block.box(5, 7, 1, 9, 16, 15)),
            Direction.WEST, Shapes.or(Block.box(3, 0, 0, 13, 7, 16), Block.box(7, 7, 1, 11, 16, 15)));

    public CoiningBenchBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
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
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /** It lies across the way it faces; the frame stands towards its back. */
    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        dev.concord.settlement.Workshops.changed();
        if (level instanceof ServerLevel sl && placer instanceof ServerPlayer player) {
            boolean in = dev.concord.settlement.Workshops.stationOf(sl, pos) != null;
            player.sendSystemMessage(Component.translatable(in ? "concord.station.placed" : "concord.station.outside", Component.translatable("block.concord.coining_bench")));
        }
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CoiningBenchBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.COINING_BENCH_ENTITY.get()) return null;
        return (l, p, s, machine) -> ((CoiningBenchBlockEntity) machine).serverTick();
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.player.Player player,
                                                                   net.minecraft.world.phys.BlockHitResult hit) {
        if (level.isClientSide) return net.minecraft.world.InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof CoiningBenchBlockEntity machine) {
            dev.concord.menu.MachineMenu.open(sp, machine, dev.concord.menu.MachineMenu.Kind.COINING);
        }
        return net.minecraft.world.InteractionResult.CONSUME;
    }

    /** Broken: what it held falls out. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof MachineBlockEntity machine) {
            net.minecraft.world.Containers.dropContents(level, pos, machine.contents());
        }
        if (!state.is(newState.getBlock())) dev.concord.settlement.Workshops.changed();
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
