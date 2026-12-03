package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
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
 * Blower (slice 3 of heat): a fan, like a smith's crank blower, set against a firebox's mouth,
 * pushing air through the grate on top of what the flue draws. Cranked by hand (right-click, or a
 * workshop's worker while what the firebox heats is short of its heat), each crank a push that fades
 * over a few seconds; or driven from
 * behind by a shaft, blowing all the time, its push growing as the square of its speed (a fan's law),
 * the shaft paying for it.
 */
public class BlowerBlock extends dev.concord.power.KineticBlock {
    public static final MapCodec<BlowerBlock> CODEC = simpleCodec(BlowerBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Its body (kg·m²), rating, and friction idle (N·m); blowing takes more (BlowerBlockEntity.load). */
    public static final double INERTIA = 2, RATING = 200, IDLE = 0.5;

    public BlowerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    /** Its nozzle points the way the player looks: set down facing a firebox's mouth. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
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
    public Direction.Axis axis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    /** Driven from behind. */
    @Override
    public boolean axle(BlockState state, Direction face) {
        return face == state.getValue(FACING).getOpposite();
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public dev.concord.sim.kinetics.Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        double blowing = 0;
        if (level.getBlockEntity(pos) instanceof BlowerBlockEntity b) {
            var n = dev.concord.power.Power.networkAt(level, pos);
            blowing = n == null ? 0 : b.load(n.speed(pos.asLong()));
        }
        return new dev.concord.sim.kinetics.Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, IDLE + blowing);
    }

    @Override
    protected void tips(java.util.List<Component> out) {
        out.add(tip("shears", RATING));
        out.add(tip("blower", BlowerBlockEntity.HAND_PA, Math.round(BlowerBlockEntity.SHAFT_PA * 60 * 60), Math.round(BlowerBlockEntity.EFFICIENCY * 100)));
        out.add(tip("body", INERTIA, IDLE));
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                               net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (dev.concord.item.Instruments.reads(stack)) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    /** A crank by hand. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BlowerBlockEntity b) {
            if (b.powered()) player.displayClientMessage(Component.translatable("concord.blower.driven", Math.round(b.pascals())), true);
            else {
                b.crank(BlowerBlockEntity.CRANK);
                player.displayClientMessage(Component.translatable("concord.blower.cranked", Math.round(b.pascals())), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        dev.concord.settlement.Workshops.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) dev.concord.settlement.Workshops.changed();
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.BLOWER_ENTITY.get()) return null;
        return (l, p, s, be) -> ((BlowerBlockEntity) be).serverTick();
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlowerBlockEntity(pos, state);
    }
}
