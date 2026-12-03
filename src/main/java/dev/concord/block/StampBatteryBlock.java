package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A Stamp Battery: a horizontal camshaft lifting heavy stamps that drop on ore, crushing it
 * (ShaftMachineBlockEntity, by its recipes). Only a shaft works it, through either end of the
 * camshaft. Inside a Workshop's working space, or lining it, it's one of the workshop's machines.
 */
public class StampBatteryBlock extends dev.concord.power.KineticBlock {
    /** The camshaft and stamps (kg·m²), its rating, its friction idle, and the torque crushing takes (N·m). */
    public static final double INERTIA = 60, RATING = 2000, IDLE = 5, CRUSH = 750;
    public static final String MACHINE = "concord:stamp_battery";
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    public static final MapCodec<StampBatteryBlock> CODEC = simpleCodec(StampBatteryBlock::new);

    public StampBatteryBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /** The camshaft runs across the player's view, or along the face clicked when that's a side. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        Direction.Axis axis = face.getAxis().isHorizontal() ? face.getAxis() : context.getHorizontalDirection().getClockWise().getAxis();
        BlockState s = defaultBlockState().setValue(AXIS, axis);
        return dev.concord.power.Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(AXIS);
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return face.getAxis() == state.getValue(AXIS);
    }

    @Override
    public boolean seals() {
        return true;
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public dev.concord.sim.kinetics.Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        boolean crushing = level.getBlockEntity(pos) instanceof ShaftMachineBlockEntity m && m.working();
        return new dev.concord.sim.kinetics.Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, crushing ? CRUSH : IDLE);
    }

    @Override
    protected void tips(java.util.List<Component> out) {
        out.add(tip("shears", RATING));
        out.add(tip("stamp_power", CRUSH));
        out.add(tip("body", INERTIA, IDLE));
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ShaftMachineBlockEntity(dev.concord.ConcordRegistry.STAMP_BATTERY_ENTITY.get(), pos, state, MACHINE, CRUSH);
    }

    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.STAMP_BATTERY_ENTITY.get()) return null;
        return (l, p, s, machine) -> ((ShaftMachineBlockEntity) machine).serverTick();
    }

    private static Component where(ServerLevel level, BlockPos pos) {
        boolean in = dev.concord.settlement.Workshops.stationOf(level, pos) != null;
        return Component.translatable(in ? "concord.station.placed" : "concord.station.outside", Component.translatable("block.concord.stamp_battery"));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        dev.concord.settlement.Workshops.changed();
        if (level instanceof ServerLevel sl && placer instanceof ServerPlayer player) player.sendSystemMessage(where(sl, pos));
    }

    /** The tachometer reads it rather than opening it. */
    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                               net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (stack.is(dev.concord.ConcordRegistry.TACHOMETER.get())) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof ShaftMachineBlockEntity machine) {
            dev.concord.menu.MachineMenu.open(sp, machine, dev.concord.menu.MachineMenu.Kind.STAMPS);
        }
        return InteractionResult.CONSUME;
    }

    /** Broken: what it held falls out. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof MachineBlockEntity machine) {
            net.minecraft.world.Containers.dropContents(level, pos, machine.contents());
        }
        if (!state.is(newState.getBlock())) dev.concord.settlement.Workshops.changed();
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
