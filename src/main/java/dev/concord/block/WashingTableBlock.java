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
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A Washing Table: crushed ore raked across a sloping table under running water, which carries the
 * light waste off and leaves the heavy mineral (WashingTableBlockEntity). Worked by hand, or shaken
 * by a shaft from below, as a quern is turned. Its water comes from tanks, as a kneading trough's
 * does. Inside a Workshop's working space, or lining it, it's one of the workshop's machines.
 */
public class WashingTableBlock extends dev.concord.power.KineticBlock {
    public static final String MACHINE = "concord:washing_table";
    /** Its shaking frame (kg·m²), its rating, its friction idle, and the torque washing takes (N·m). */
    public static final double INERTIA = 5, RATING = 600, IDLE = 1, WASH = 150;
    public static final MapCodec<WashingTableBlock> CODEC = simpleCodec(WashingTableBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public WashingTableBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    private static final net.minecraft.world.phys.shapes.VoxelShape SHAPE = Block.box(0, 0, 0, 16, 13, 16);

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                                                  net.minecraft.world.phys.shapes.CollisionContext context) {
        return SHAPE;
    }

    private static Component where(ServerLevel level, BlockPos pos) {
        boolean in = dev.concord.settlement.Workshops.stationOf(level, pos) != null;
        return Component.translatable(in ? "concord.station.placed" : "concord.station.outside", Component.translatable("block.concord.washing_table"));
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
        if (dev.concord.item.Instruments.reads(stack)) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof WashingTableBlockEntity machine) {
            dev.concord.menu.MachineMenu.open(sp, machine, dev.concord.menu.MachineMenu.Kind.WASHING);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return Direction.Axis.Y;
    }

    /** Driven from below: the crank that shakes the table comes up through the floor. */
    @Override
    public boolean axle(BlockState state, Direction face) {
        return face == Direction.DOWN;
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
        boolean washing = level.getBlockEntity(pos) instanceof WashingTableBlockEntity w && w.shaking();
        return new dev.concord.sim.kinetics.Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, washing ? WASH : IDLE);
    }

    @Override
    protected void tips(java.util.List<Component> out) {
        out.add(Component.translatable("concord.washing_table.tip").withStyle(net.minecraft.ChatFormatting.GRAY));
        out.add(Component.translatable("concord.washing_table.tip_water").withStyle(net.minecraft.ChatFormatting.GRAY));
        out.add(tip("shears", RATING));
        out.add(tip("washing_power", WASH));
        out.add(tip("body", INERTIA, IDLE));
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WashingTableBlockEntity(pos, state);
    }

    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.WASHING_TABLE_ENTITY.get()) return null;
        return (l, p, s, machine) -> ((WashingTableBlockEntity) machine).serverTick();
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    /** Broken: what it held falls out. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof MachineBlockEntity machine) {
            net.minecraft.world.Containers.dropContents(level, pos, machine.contents());
        }
        if (!state.is(newState.getBlock())) {
            dev.concord.settlement.Workshops.changed();
            dev.concord.liquid.Liquids.changed(level, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
