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
 * A liquid pipe (slice 4 of heat, gas and liquids): one of three bores (25, 50, 100 mm) of the same
 * iron pipe, joining any pipe, pipe port, tank or intake beside it. A pipe end spills through the face
 * opposite its one neighbour (it can't draw: an end in the air lets nothing in). Sneak-use with an
 * empty hand steps its valve (open, ¾, ½, ¼, shut); shutting a fast flow hits back (water hammer). Past
 * its rating it bursts. Liquids works the flow.
 */
public class PipeBlock extends Block implements net.minecraft.world.level.block.SimpleWaterloggedBlock {
    public static final MapCodec<PipeBlock> CODEC = simpleCodec(p -> new PipeBlock(p, 0.05));
    public static final Map<Direction, BooleanProperty> SIDES = new EnumMap<>(Map.of(
            Direction.NORTH, BlockStateProperties.NORTH, Direction.SOUTH, BlockStateProperties.SOUTH,
            Direction.EAST, BlockStateProperties.EAST, Direction.WEST, BlockStateProperties.WEST,
            Direction.UP, BlockStateProperties.UP, Direction.DOWN, BlockStateProperties.DOWN));
    /** How far the valve is open, in quarters. */
    public static final IntegerProperty VALVE = IntegerProperty.create("valve", 0, 4);

    private final double bore;
    private final Map<BlockState, VoxelShape> shapes = new java.util.HashMap<>();

    public PipeBlock(Properties properties, double bore) {
        super(properties);
        this.bore = bore;
        BlockState s = stateDefinition.any().setValue(VALVE, 4);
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
                BlockStateProperties.UP, BlockStateProperties.DOWN, VALVE, BlockStateProperties.WATERLOGGED);
    }

    /**
     * Whether a pipe joins what's on that side: another pipe or a pipe port, a tank, an intake or a channel, a
     * pump's inlet or outlet (not its sides), or a well head above or below (pipes pass up through it).
     */
    public static boolean joins(BlockGetter level, BlockPos pos, Direction side) {
        BlockState o = level.getBlockState(pos.relative(side));
        if (o.getBlock() instanceof PumpBlock) return PumpBlock.inlet(o) == side.getOpposite() || PumpBlock.outlet(o) == side.getOpposite();
        if (o.getBlock() instanceof WellBlock) return side.getAxis() == Direction.Axis.Y;
        return o.getBlock() instanceof PipeBlock || o.getBlock() instanceof PipePortBlock || o.getBlock() instanceof TankBlock
                || o.getBlock() instanceof IntakeBlock || o.getBlock() instanceof ChannelBlock;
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
        if (level instanceof Level l) dev.concord.liquid.Liquids.neighbour(l, otherPos, other);
        return state.setValue(SIDES.get(side), joins(level, pos, side));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.touched(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) dev.concord.liquid.Liquids.touched(level);
    }

    /** Sneaking with an empty hand steps the valve: open, ¾, ½, ¼, shut, open again. Otherwise a pipe is built on like any block. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isSecondaryUseActive() || !player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        int next = (state.getValue(VALVE) + 4) % 5;
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(VALVE, next), 3);
            dev.concord.liquid.Liquids.touched(level);
            player.displayClientMessage(Component.translatable("concord.pipe.valve", next * 25), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** The pipe's outside, in pixels across (wider than its bore, to be seen). */
    private int width() {
        return bore >= 0.1 ? 6 : bore >= 0.05 ? 4 : 3;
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
