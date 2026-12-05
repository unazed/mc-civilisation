package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A condenser's water box (steam slice 6): the cover on an end of its row of shells, cooling water in
 * on one face across the shell's axis (the inlet) and out of the opposite one, through the tubes
 * between. In the liquid networks it's joined as a pump is (LiquidGraphs.ports), its tubes the link
 * between its faces, one way; the heat the steam gives up goes into the water leaving it
 * (CondenserPorts). The wrench turns the inlet to the side picked (picked again, in and out swap).
 */
public class WaterBoxBlock extends Block implements EntityBlock, dev.concord.block.Wrenchable {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    public static final DirectionProperty INLET = DirectionProperty.create("inlet");
    public static final MapCodec<WaterBoxBlock> CODEC = simpleCodec(WaterBoxBlock::new);
    /** Its tubes, as one bore (m). */
    public static final double BORE = 0.1;

    public WaterBoxBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(INLET, Direction.DOWN));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, INLET);
    }

    /** Against a shell, on its axis; else along the way the player faces. Cold water in underneath, out on top. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(context.getClickedFace().getOpposite()));
        Direction.Axis axis = context.getHorizontalDirection().getAxis();
        if (against.getBlock() instanceof CondenserBlock) axis = against.getValue(CondenserBlock.AXIS);
        return defaultBlockState().setValue(AXIS, axis).setValue(INLET, Direction.DOWN);
    }

    public static Direction inlet(BlockState state) {
        return state.getValue(INLET);
    }

    public static Direction outlet(BlockState state) {
        return state.getValue(INLET).getOpposite();
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (side.getAxis() == state.getValue(AXIS)) {
            player.displayClientMessage(Component.translatable("concord.condenser.inlet_across"), true);
            return true;
        }
        Direction now = side == state.getValue(INLET) ? side.getOpposite() : side;
        level.setBlock(pos, state.setValue(INLET, now), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable("concord.condenser.inlet_set", Component.translatable("concord.side." + now.getName()),
                Component.translatable("concord.side." + now.getOpposite().getName())), true);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(INLET);
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return side.getAxis() == state.getValue(INLET).getAxis();
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        boolean quarter = rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90;
        Direction.Axis a = state.getValue(AXIS);
        if (quarter) a = a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        return state.setValue(AXIS, a).setValue(INLET, rotation.rotate(state.getValue(INLET)));
    }

    @Override
    protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
        return state.setValue(INLET, mirror.mirror(state.getValue(INLET)));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) CondenserView.send(sp, sl, pos, true);
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WaterBoxBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) {
            dev.concord.liquid.Liquids.changed(level, pos);
            Condensers.changed(level);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) {
            dev.concord.liquid.Liquids.changed(level, pos);
            Condensers.changed(level);
        }
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(BoilerShellBlock.tip("water_box"));
    }
}
