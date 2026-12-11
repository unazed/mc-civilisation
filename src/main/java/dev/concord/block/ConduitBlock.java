package dev.concord.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * A pipe of some network (a liquid pipe, a flue): a bore, six sides each open or shut, and a valve
 * or damper stepped in quarters. It joins only on the sides it's open on: set down it opens toward
 * what it was set against if that joins it (else toward what joins it on the placer's side), one of
 * its own kind it opened toward opens back, and the wrench does the rest. An open side with nothing
 * on it is an open end. What joins it, and which network hears of a change, is the kind's own.
 */
public abstract class ConduitBlock extends Block implements SimpleWaterloggedBlock, Wrenchable {
    public static final Map<Direction, BooleanProperty> SIDES = new EnumMap<>(Map.of(
            Direction.NORTH, BlockStateProperties.NORTH, Direction.SOUTH, BlockStateProperties.SOUTH,
            Direction.EAST, BlockStateProperties.EAST, Direction.WEST, BlockStateProperties.WEST,
            Direction.UP, BlockStateProperties.UP, Direction.DOWN, BlockStateProperties.DOWN));

    private final double bore;
    private final Map<BlockState, VoxelShape> shapes = new HashMap<>();

    protected ConduitBlock(Properties properties, double bore) {
        super(properties);
        this.bore = bore;
        BlockState s = stateDefinition.any().setValue(stepper(), 4);
        for (BooleanProperty p : SIDES.values()) s = s.setValue(p, false);
        registerDefaultState(s.setValue(BlockStateProperties.WATERLOGGED, false));
    }

    /** Its valve or damper, in quarters open (a constant: it's asked before the subclass is built). */
    protected abstract IntegerProperty stepper();

    /** The message the wrench shows on stepping it, given the percent open. */
    protected abstract String stepKey();

    /** Whether it joins what's on that side of pos. */
    protected abstract boolean joinsAt(BlockGetter level, BlockPos pos, Direction side);

    /** Its network should be found again. */
    protected abstract void touched(Level level, BlockPos pos);

    /** A block beside it changed (an open end may have been shut in, or opened). */
    protected abstract void neighbour(Level level, BlockPos pos, BlockState state);

    /** Its outside, in pixels across (wider than its bore, to be seen). */
    protected abstract double width();

    /** Its bore (m). */
    public double bore() {
        return bore;
    }

    /** A tooltip line, `concord.liquid.tip.<key>`, numbers as the kinetic blocks write them. */
    public static Component tip(String key, Object... args) {
        Object[] a = args.clone();
        for (int i = 0; i < a.length; i++) if (a[i] instanceof Number n) a[i] = dev.concord.power.KineticBlock.num(n.doubleValue());
        return Component.translatable("concord.liquid.tip." + key, a);
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        java.util.List<Component> out = new java.util.ArrayList<>();
        tips(out);
        for (Component c : out) tooltip.add(c.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /** Its tooltip lines. */
    protected void tips(java.util.List<Component> out) {
    }

    /** How far its valve or damper is open, 0 to 1. */
    public double opening(BlockState state) {
        return state.getValue(stepper()) / 4.0;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.NORTH, BlockStateProperties.SOUTH, BlockStateProperties.EAST, BlockStateProperties.WEST,
                BlockStateProperties.UP, BlockStateProperties.DOWN, stepper(), BlockStateProperties.WATERLOGGED);
    }

    /** Its open sides as bits (down, up, north, south, west, east: Direction.ordinal), as the network reads them. */
    public static int sides(BlockState state) {
        int mask = 0;
        for (var e : SIDES.entrySet()) if (state.getValue(e.getValue())) mask |= 1 << e.getKey().ordinal();
        return mask;
    }

    /** Set in water it holds the water (waterlogged), so it isn't washed away. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        boolean wet = level.getFluidState(pos).getType() == Fluids.WATER;
        BlockState s = defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, wet);
        Direction against = context.getClickedFace().getOpposite(), near = context.getNearestLookingDirection().getOpposite();
        if (joinsAt(level, pos, against)) return shaped(s.setValue(SIDES.get(against), true), level, pos);
        if (joinsAt(level, pos, near)) return shaped(s.setValue(SIDES.get(near), true), level, pos);
        return shaped(s, level, pos);
    }

    /** What its look takes from what's round it, on top of its sides (a pipe's spout over a channel); as it is by default. */
    protected BlockState shaped(BlockState state, BlockGetter level, BlockPos pos) {
        return state;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) return;
        for (var e : SIDES.entrySet()) if (state.getValue(e.getValue())) meet(level, pos, e.getKey(), true);
    }

    /** One of its own kind on that side is opened or shut toward this one, to match. */
    private void meet(Level level, BlockPos pos, Direction side, boolean open) {
        BlockPos at = pos.relative(side);
        BlockState o = level.getBlockState(at);
        BooleanProperty back = SIDES.get(side.getOpposite());
        if (mates(o) && o.getValue(back) != open) level.setBlock(at, shaped(o.setValue(back, open), level, at), 3);
    }

    /** Whether another block is one of its own kind that it joins end to end (so opens and shuts with it). */
    protected boolean mates(BlockState other) {
        return other.getBlock().getClass() == getClass();
    }

    /** The wrench: opens or shuts a side, and the one on it to match. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        boolean open = !state.getValue(SIDES.get(side));
        level.setBlock(pos, shaped(state.setValue(SIDES.get(side), open), level, pos), 3);
        meet(level, pos, side, open);
        touched(level, pos);
        return true;
    }

    /** The wrench, sneaking: use opens it a quarter, a hit shuts it one (open, ¾, ½, ¼, shut; it stops at each end). */
    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int next = Math.max(0, Math.min(4, state.getValue(stepper()) + by));
        if (next != state.getValue(stepper())) {
            level.setBlock(pos, state.setValue(stepper(), next), 3);
            touched(level, pos);
        }
        player.displayClientMessage(Component.translatable(stepKey(), next * 25), true);
        return true;
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return state.getValue(SIDES.get(side));
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(BlockStateProperties.WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        if (state.getValue(BlockStateProperties.WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        if (level instanceof Level l) neighbour(l, otherPos, other);
        return shaped(state, level, pos); // its sides are the wrench's to set
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) touched(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) touched(level, pos);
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
