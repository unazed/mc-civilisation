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
 * iron pipe, joining any pipe, pipe port, tank or intake beside it. It joins only on the sides
 * it's open on: set down it opens toward what it was set against, and the wrench opens and
 * shuts the rest. An open side with nothing on it spills (it can't draw: an end in the air lets
 * nothing in). The wrench, sneaking, steps its valve (open, ¾, ½, ¼, shut); shutting a fast flow hits back (water hammer). Past
 * its rating it bursts. Liquids works the flow.
 */
public class PipeBlock extends Block implements net.minecraft.world.level.block.SimpleWaterloggedBlock, Wrenchable {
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

    /** Its open sides as bits (down, up, north, south, west, east), as the network reads them. */
    public static int sides(BlockState state) {
        int mask = 0;
        for (var e : SIDES.entrySet()) if (state.getValue(e.getValue())) mask |= 1 << e.getKey().ordinal();
        return mask;
    }

    /**
     * Set down it opens only toward what it was set against, if that joins it, or else toward what joins it
     * on the placer's side (laid along a floor, the one before it): nothing else. The wrench does the rest.
     * Set in water it holds the water (waterlogged), so it isn't washed away.
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        boolean wet = level.getFluidState(pos).getType() == net.minecraft.world.level.material.Fluids.WATER;
        BlockState s = defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, wet);
        Direction against = context.getClickedFace().getOpposite(), near = context.getNearestLookingDirection().getOpposite();
        if (joins(level, pos, against)) return s.setValue(SIDES.get(against), true);
        if (joins(level, pos, near)) return s.setValue(SIDES.get(near), true);
        return s;
    }

    /** And what it opened toward opens back, if it's one of these. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) return;
        for (var e : SIDES.entrySet()) if (state.getValue(e.getValue())) meet(level, pos, e.getKey(), true);
    }

    /** The pipe on that side is opened or shut toward this one, to match. */
    private static void meet(Level level, BlockPos pos, Direction side, boolean open) {
        BlockPos at = pos.relative(side);
        BlockState o = level.getBlockState(at);
        BooleanProperty back = SIDES.get(side.getOpposite());
        if (o.getBlock() instanceof PipeBlock && o.getValue(back) != open) level.setBlock(at, o.setValue(back, open), 3);
    }

    /** The wrench: opens or shuts a side, and the pipe on it to match. An open side with nothing on it is an open end. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        boolean open = !state.getValue(SIDES.get(side));
        level.setBlock(pos, state.setValue(SIDES.get(side), open), 3);
        meet(level, pos, side, open);
        dev.concord.liquid.Liquids.touched(level);
        return true;
    }

    /** The wrench, sneaking: use opens its valve a quarter, a hit shuts it one (open, ¾, ½, ¼, shut; it stops at each end). */
    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int next = Math.max(0, Math.min(4, state.getValue(VALVE) + by));
        if (next != state.getValue(VALVE)) {
            level.setBlock(pos, state.setValue(VALVE, next), 3);
            dev.concord.liquid.Liquids.touched(level);
        }
        player.displayClientMessage(Component.translatable("concord.pipe.valve", next * 25), true);
        return true;
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return state.getValue(SIDES.get(side));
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
        return state; // its sides are the wrench's to set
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

    /** The pipe's outside, in pixels across (wider than its bore, to be seen). */
    private int width() {
        return bore >= 0.1 ? 6 : bore >= 0.05 ? 4 : 3;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // Wrench in hand it's picked as a whole block, so every square of the wrench's grid can be reached.
        if (context.isHoldingItem(dev.concord.ConcordRegistry.WRENCH.get())) return Shapes.block();
        return thin(state);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return thin(state);
    }

    private VoxelShape thin(BlockState state) {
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
