package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/**
 * A flue pipe (slice 3 of heat, gas and liquids): one of three bores (0.1, 0.2, 0.4 m) of the same
 * iron pipe, joining any flue, flue port or firebox beside it (a firebox on any face but its mouth). A pipe end vents through
 * the face opposite its one neighbour: under the sky that's a chimney, indoors its smoke fills the
 * room. Its damper is stepped by sneaking with an empty hand (open, ¾, ½, ¼, shut). Heat's Flues works the gas.
 */
public class FlueBlock extends Block implements net.minecraft.world.level.block.SimpleWaterloggedBlock {
    public static final MapCodec<FlueBlock> CODEC = simpleCodec(p -> new FlueBlock(p, 0.2));
    public static final Map<Direction, BooleanProperty> SIDES = new EnumMap<>(Map.of(
            Direction.NORTH, BlockStateProperties.NORTH, Direction.SOUTH, BlockStateProperties.SOUTH,
            Direction.EAST, BlockStateProperties.EAST, Direction.WEST, BlockStateProperties.WEST,
            Direction.UP, BlockStateProperties.UP, Direction.DOWN, BlockStateProperties.DOWN));
    /** How far the damper is open, in quarters. */
    public static final IntegerProperty DAMPER = IntegerProperty.create("damper", 0, 4);

    private final double bore;
    private final Map<BlockState, VoxelShape> shapes = new java.util.HashMap<>();

    public FlueBlock(Properties properties, double bore) {
        super(properties);
        this.bore = bore;
        BlockState s = stateDefinition.any().setValue(DAMPER, 4);
        for (BooleanProperty p : SIDES.values()) s = s.setValue(p, false);
        registerDefaultState(s.setValue(BlockStateProperties.WATERLOGGED, false));
    }

    /** Its bore (m). */
    public double bore() {
        return bore;
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.NORTH, BlockStateProperties.SOUTH, BlockStateProperties.EAST, BlockStateProperties.WEST,
                BlockStateProperties.UP, BlockStateProperties.DOWN, DAMPER, BlockStateProperties.WATERLOGGED);
    }

    /** Whether a flue joins what's on that side: another flue or a port, or a firebox anywhere but at its mouth. */
    public static boolean joins(BlockGetter level, BlockPos pos, Direction side) {
        BlockState o = level.getBlockState(pos.relative(side));
        return o.getBlock() instanceof FlueBlock || o.getBlock() instanceof FluePortBlock
                || (o.getBlock() instanceof FireboxBlock && o.getValue(FireboxBlock.FACING) != side.getOpposite());
    }

    private BlockState joined(BlockGetter level, BlockPos pos, BlockState s) {
        for (var e : SIDES.entrySet()) s = s.setValue(e.getValue(), joins(level, pos, e.getKey()));
        return s;
    }

    /** Set in water it holds the water (waterlogged), so it isn't washed away. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        boolean wet = context.getLevel().getFluidState(context.getClickedPos()).getType() == net.minecraft.world.level.material.Fluids.WATER;
        return joined(context.getLevel(), context.getClickedPos(), defaultBlockState()).setValue(BlockStateProperties.WATERLOGGED, wet);
    }

    @Override
    protected net.minecraft.world.level.material.FluidState getFluidState(BlockState state) {
        return state.getValue(BlockStateProperties.WATERLOGGED) ? net.minecraft.world.level.material.Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        if (state.getValue(BlockStateProperties.WATERLOGGED)) {
            level.scheduleTick(pos, net.minecraft.world.level.material.Fluids.WATER, net.minecraft.world.level.material.Fluids.WATER.getTickDelay(level));
        }
        if (level instanceof Level l) dev.concord.heat.Flues.neighbour(l, otherPos, other);
        return state.setValue(SIDES.get(side), joins(level, pos, side));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.heat.Flues.touched(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) dev.concord.heat.Flues.touched(level);
    }

    /** Sneaking with an empty hand steps the damper: open, ¾, ½, ¼, shut, open again. Otherwise a flue is built on like any block. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isSecondaryUseActive() || !player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        int next = (state.getValue(DAMPER) + 4) % 5;
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(DAMPER, next), 3);
            dev.concord.heat.Flues.touched(level);
            player.displayClientMessage(Component.translatable("concord.flue.damper", next * 25), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** The pipe's outside, in pixels across. */
    private int width() {
        return bore >= 0.4 ? 8 : bore >= 0.2 ? 6 : 4;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.computeIfAbsent(state, s -> {
            double lo = 8 - width() / 2.0, hi = 8 + width() / 2.0;
            VoxelShape shape = box(lo, lo, lo, hi, hi, hi);
            for (var e : SIDES.entrySet()) {
                if (!s.getValue(e.getValue())) continue;
                shape = Shapes.or(shape, switch (e.getKey()) {
                    case DOWN -> box(lo, 0, lo, hi, lo, hi);
                    case UP -> box(lo, hi, lo, hi, 16, hi);
                    case NORTH -> box(lo, lo, 0, hi, hi, lo);
                    case SOUTH -> box(lo, lo, hi, hi, hi, 16);
                    case WEST -> box(0, lo, lo, lo, hi, hi);
                    case EAST -> box(hi, lo, lo, 16, hi, hi);
                });
            }
            return shape;
        });
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
