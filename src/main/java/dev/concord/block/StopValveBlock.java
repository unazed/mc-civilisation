package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A stop valve (the owner's ask, 2026-12-10): a cock in a pipe run, open or shut, for any liquid or
 * piped gas. In the networks it's joined as a check valve is (LiquidGraphs.ports), a 50 mm link
 * between its ends, both ways, its valve set each tick from its state (LiquidSteps.pump). Placed, it
 * runs along what it's set against; the wrench on a face turns it that way, and sneak-used opens or
 * shuts it.
 */
public class StopValveBlock extends Block implements Wrenchable {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    public static final MapCodec<StopValveBlock> CODEC = simpleCodec(StopValveBlock::new);
    /** Its bore (m): a medium pipe's. */
    public static final double BORE = 0.05;
    private static final java.util.Map<Direction.Axis, VoxelShape> SHAPES = new java.util.EnumMap<>(Direction.Axis.class);

    static {
        // The body, its spindle and handwheel (on top lying down, to the north standing up), and the flanged ends.
        SHAPES.put(Direction.Axis.X, Shapes.or(box(4, 4, 4, 12, 16, 12), box(0, 5, 5, 16, 11, 11)));
        SHAPES.put(Direction.Axis.Y, Shapes.or(box(4, 4, 0, 12, 12, 12), box(5, 0, 5, 11, 16, 11)));
        SHAPES.put(Direction.Axis.Z, Shapes.or(box(4, 4, 4, 12, 16, 12), box(5, 5, 0, 11, 11, 16)));
    }

    public StopValveBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(OPEN, true));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, OPEN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(AXIS, context.getClickedFace().getAxis());
    }

    /** Its two ends: the way it runs. */
    public static Direction[] ends(BlockState state) {
        Direction.Axis a = state.getValue(AXIS);
        return new Direction[]{Direction.fromAxisAndDirection(a, Direction.AxisDirection.NEGATIVE), Direction.fromAxisAndDirection(a, Direction.AxisDirection.POSITIVE)};
    }

    public static boolean isOpen(BlockState state) {
        return state.getValue(OPEN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(AXIS));
    }

    /** The wrench on a face runs it that way. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (side.getAxis() == state.getValue(AXIS)) return false;
        level.setBlock(pos, state.setValue(AXIS, side.getAxis()), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        return true;
    }

    /** Sneak-used or -hit: opened or shut. */
    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        boolean open = !state.getValue(OPEN);
        level.setBlock(pos, state.setValue(OPEN, open), 3);
        player.displayClientMessage(Component.translatable(open ? "concord.stop_valve.opened" : "concord.stop_valve.shut"), true);
        return true;
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return side.getAxis() == state.getValue(AXIS);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        Direction.Axis a = state.getValue(AXIS);
        if (a == Direction.Axis.Y || rotation == Rotation.NONE || rotation == Rotation.CLOCKWISE_180) return state;
        return state.setValue(AXIS, a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(ConduitBlock.tip("stop_valve").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
