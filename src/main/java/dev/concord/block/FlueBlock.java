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
 * iron pipe, joining any flue, flue port or firebox beside it (a firebox on any face but its mouth). It joins only on the sides it's open on: set down it opens toward what it was set
 * against, and the wrench opens and shuts the rest. An open side with nothing on it vents: under
 * the sky that's a chimney, indoors its smoke fills the room. The wrench, sneaking, steps its damper (open, ¾, ½, ¼, shut). Heat's Flues works the gas.
 */
public class FlueBlock extends Block implements net.minecraft.world.level.block.SimpleWaterloggedBlock, Wrenchable {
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

    /** The flue on that side is opened or shut toward this one, to match. */
    private static void meet(Level level, BlockPos pos, Direction side, boolean open) {
        BlockPos at = pos.relative(side);
        BlockState o = level.getBlockState(at);
        BooleanProperty back = SIDES.get(side.getOpposite());
        if (o.getBlock() instanceof FlueBlock && o.getValue(back) != open) level.setBlock(at, o.setValue(back, open), 3);
    }

    /** The wrench: opens or shuts a side, and the flue on it to match. An open side with nothing on it is an open end. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        boolean open = !state.getValue(SIDES.get(side));
        level.setBlock(pos, state.setValue(SIDES.get(side), open), 3);
        meet(level, pos, side, open);
        dev.concord.heat.Flues.touched(level);
        return true;
    }

    /** The wrench, sneaking: use opens its damper a quarter, a hit shuts it one (open, ¾, ½, ¼, shut; it stops at each end). */
    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int next = Math.max(0, Math.min(4, state.getValue(DAMPER) + by));
        if (next != state.getValue(DAMPER)) {
            level.setBlock(pos, state.setValue(DAMPER, next), 3);
            dev.concord.heat.Flues.touched(level);
        }
        player.displayClientMessage(Component.translatable("concord.flue.damper", next * 25), true);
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
        if (level instanceof Level l) dev.concord.heat.Flues.neighbour(l, otherPos, other);
        return state; // its sides are the wrench's to set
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

    /** The pipe's outside, in pixels across. */
    private int width() {
        return bore >= 0.4 ? 8 : bore >= 0.2 ? 6 : 4;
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
