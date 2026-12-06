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
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A check valve (the owner's ask, 2026-12-06): a swing flap in a pipe run that lets the water through
 * toward its outlet and shuts against it coming back. In the networks it's joined as a pump is
 * (LiquidGraphs.ports), a one-way 50 mm link between its faces that nothing drives. Placed, it lets
 * water on away from what it's set against; the wrench on a face makes that the outlet.
 */
public class CheckValveBlock extends Block implements Wrenchable {
    /** Its outlet: the way the water goes. */
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final MapCodec<CheckValveBlock> CODEC = simpleCodec(CheckValveBlock::new);
    /** Its bore (m): a medium pipe's. */
    public static final double BORE = 0.05;
    private static final java.util.Map<Direction.Axis, VoxelShape> SHAPES = new java.util.EnumMap<>(Direction.Axis.class);

    static {
        // The body and its bonnet (on top lying down, to the north standing up), and the flanged ends.
        SHAPES.put(Direction.Axis.X, Shapes.or(box(3, 3, 3, 13, 14, 13), box(0, 5, 5, 16, 11, 11)));
        SHAPES.put(Direction.Axis.Y, Shapes.or(box(3, 3, 2, 13, 13, 13), box(5, 0, 5, 11, 16, 11)));
        SHAPES.put(Direction.Axis.Z, Shapes.or(box(3, 3, 3, 13, 14, 13), box(5, 5, 0, 11, 11, 16)));
    }

    public CheckValveBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    /** The water comes from what it's set against and goes on away from it. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
    }

    public static Direction outlet(BlockState state) {
        return state.getValue(FACING);
    }

    public static Direction inlet(BlockState state) {
        return state.getValue(FACING).getOpposite();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING).getAxis());
    }

    /** The wrench on a face makes it the outlet (on the outlet, the valve turns round). */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        Direction now = side == state.getValue(FACING) ? side.getOpposite() : side;
        level.setBlock(pos, state.setValue(FACING, now), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable("concord.check_valve.set", Component.translatable("concord.side." + now.getOpposite().getName()),
                Component.translatable("concord.side." + now.getName())), true);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return side.getAxis() == state.getValue(FACING).getAxis();
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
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
        tooltip.add(ConduitBlock.tip("check_valve").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
