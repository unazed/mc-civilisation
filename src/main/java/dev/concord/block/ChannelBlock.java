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
public class ChannelBlock extends Block {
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

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = defaultBlockState();
        for (var e : SIDES.entrySet()) s = s.setValue(e.getValue(), joins(context.getLevel(), context.getClickedPos(), e.getKey()));
        return s;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        BooleanProperty p = SIDES.get(side);
        return p == null ? state : state.setValue(p, other.getBlock() instanceof ChannelBlock);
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
        if (!old.is(this)) dev.concord.liquid.Liquids.touched(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        super.onRemove(state, level, pos, now, moved);
        if (!now.is(this)) dev.concord.liquid.Liquids.touched(level);
    }
}
