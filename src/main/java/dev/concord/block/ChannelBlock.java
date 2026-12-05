package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;

/**
 * An irrigation channel (irrigation slice 3, the owner's choice over a sprinkler): a shallow lined
 * ditch laid along a field. Channels side by side are one run; a pipe against any of a run's blocks
 * feeds it, and the water in it goes onto the settlement's plots within RANGE blocks, as much as is
 * fed whether they need it or not (the pipe's valve and the pump's speed set that: too little leaves
 * them dry, too much runs off and can leave them sodden). It holds a little water itself (CAPACITY a
 * block) and spills what's past that. Low enough to walk over.
 */
public class ChannelBlock extends Block implements Wrenchable {
    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        java.util.List<net.minecraft.network.chat.Component> out = new java.util.ArrayList<>();
        out.add(ConduitBlock.tip("channel", CAPACITY, DEPTH * 100));
        out.add(ConduitBlock.tip("channel_reach", RANGE));
        out.add(ConduitBlock.tip("channel_end"));
        for (var c : out) tooltip.add(c.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    public static final MapCodec<ChannelBlock> CODEC = simpleCodec(ChannelBlock::new);
    /** Whether there's water in it. */
    public static final BooleanProperty WET = BooleanProperty.create("wet");
    private static final Map<Direction, BooleanProperty> SIDES = Map.of(Direction.NORTH, BlockStateProperties.NORTH, Direction.SOUTH, BlockStateProperties.SOUTH,
            Direction.EAST, BlockStateProperties.EAST, Direction.WEST, BlockStateProperties.WEST);
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 10, 16);
    /** How far from a channel plots are watered (blocks), what a block of it holds (kg of water) and how deep that stands (m). */
    public static final int RANGE = 4;
    public static final double CAPACITY = 50, DEPTH = 0.25;

    public ChannelBlock(Properties properties) {
        super(properties);
        BlockState s = stateDefinition.any().setValue(WET, false);
        for (BooleanProperty side : SIDES.values()) s = s.setValue(side, false);
        registerDefaultState(s);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.NORTH, BlockStateProperties.SOUTH, BlockStateProperties.EAST, BlockStateProperties.WEST, WET);
    }

    private static boolean joins(BlockGetter level, BlockPos pos, Direction side) {
        return level.getBlockState(pos.relative(side)).getBlock() instanceof ChannelBlock;
    }

    /** Whether it's open to the channel on that side (never above or below). */
    public static boolean opens(BlockState state, Direction side) {
        BooleanProperty p = SIDES.get(side);
        return p != null && state.getValue(p);
    }

    /** Its open sides as bits (down, up, north, south, west, east), as the network reads them. */
    public static int sides(BlockState state) {
        int mask = 0;
        for (var e : SIDES.entrySet()) if (state.getValue(e.getValue())) mask |= 1 << e.getKey().ordinal();
        return mask;
    }

    /**
     * Set down it opens only toward the channel it was set against, or else the one on the placer's side
     * (laid along the ground, the one before it): nothing else. The wrench does the rest.
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = defaultBlockState();
        Direction against = context.getClickedFace().getOpposite(), near = context.getHorizontalDirection().getOpposite();
        for (Direction d : new Direction[]{against, near}) {
            if (SIDES.containsKey(d) && joins(context.getLevel(), context.getClickedPos(), d)) return s.setValue(SIDES.get(d), true);
        }
        return s;
    }

    /** And the channel it opened toward opens back. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) return;
        for (var e : SIDES.entrySet()) if (state.getValue(e.getValue())) meet(level, pos, e.getKey(), true);
    }

    private static void meet(Level level, BlockPos pos, Direction side, boolean open) {
        BlockPos at = pos.relative(side);
        BlockState o = level.getBlockState(at);
        BooleanProperty back = SIDES.get(side.getOpposite());
        if (o.getBlock() instanceof ChannelBlock && o.getValue(back) != open) level.setBlock(at, o.setValue(back, open), 3);
    }

    /** A pipe open toward it on that side: it pours in over the wall there, so that side stays shut. */
    private static boolean spout(BlockState other, Direction side) {
        return other.getBlock() instanceof PipeBlock && other.getValue(ConduitBlock.SIDES.get(side.getOpposite()));
    }

    /**
     * The wrench: opens or shuts it to the channel on a side, and that one to match. Opened with no
     * channel there, it's an open end, and its water runs out; never open against a pipe pouring in.
     */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, net.minecraft.world.entity.player.Player player) {
        BooleanProperty p = SIDES.get(side);
        if (p == null) return false;
        boolean open = !state.getValue(p);
        if (open && spout(level.getBlockState(pos.relative(side)), side)) return false;
        level.setBlock(pos, state.setValue(p, open), 3);
        meet(level, pos, side, open);
        dev.concord.liquid.Liquids.changed(level, pos);
        return true;
    }

    /**
     * A pipe opened toward it shuts its side there (the pipe's spout pours over the wall); and what's
     * beside an open end changing (a block set against it, or taken away) changes where its water goes.
     */
    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        BooleanProperty p = SIDES.get(side);
        if (p == null || !state.getValue(p)) return state;
        if (spout(other, side)) state = state.setValue(p, false);
        // (A channel beside it changing is only its water showing: it changes nothing here.) Anything else
        // there matters only when it opens or shuts the end, as the network last saw it.
        if (spout(other, side) && level instanceof Level l && !l.isClientSide) dev.concord.liquid.Liquids.changed(l, pos);
        else if (!(other.getBlock() instanceof ChannelBlock) && level instanceof Level l && !l.isClientSide) dev.concord.liquid.Liquids.neighbour(l, otherPos, other);
        return state;
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return opens(state, side);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) {
        return true;
    }

    /** Only a channel set down or taken up changes the liquid networks: its water coming and going doesn't. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        super.onRemove(state, level, pos, now, moved);
        if (!now.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }
}
