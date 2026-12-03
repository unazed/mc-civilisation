package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.settlement.Bakehouses;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A Quern: it mills wheat into flour, and holds what it's working on (QuernBlockEntity). Inside a
 * Bakehouse's working space, or lining it, it's one of the bakehouse's stations, worked by its
 * bakers and only to be looked at; anywhere else it's its user's own, like a furnace.
 */
public class QuernBlock extends dev.concord.power.KineticBlock {
    /** The millstone (kg·m²: 300 kg, 0.5 m), its rating, its spindle's friction idle, and the torque grinding takes (N·m). */
    public static final double INERTIA = 37, RATING = 1200, IDLE = 2, GRIND = 300;
    public static final MapCodec<QuernBlock> CODEC = simpleCodec(QuernBlock::new);

    /** Turning right now: the stone's top and side are animated. */
    public static final BooleanProperty WORKING = BooleanProperty.create("working");

    public QuernBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(WORKING, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WORKING);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    private static Component where(ServerLevel level, BlockPos pos) {
        boolean in = Bakehouses.of(level, ConcordData.get(level.getServer()), pos).isPresent();
        return Component.translatable(in ? "concord.station.placed" : "concord.station.outside", Component.translatable("block.concord.quern"));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        Bakehouses.changed();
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
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof QuernBlockEntity machine) {
            dev.concord.menu.MachineMenu.open(sp, machine, dev.concord.menu.MachineMenu.Kind.QUERN);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public net.minecraft.core.Direction.Axis axis(BlockState state) {
        return net.minecraft.core.Direction.Axis.Y;
    }

    /** Driven from below, like a watermill's stone: the spindle comes up through the floor. */
    @Override
    public boolean axle(BlockState state, net.minecraft.core.Direction face) {
        return face == net.minecraft.core.Direction.DOWN;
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
        boolean grinding = level.getBlockEntity(pos) instanceof QuernBlockEntity q && q.grinding();
        return new dev.concord.sim.kinetics.Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, grinding ? GRIND : IDLE);
    }

    @Override
    protected void tips(java.util.List<Component> out) {
        out.add(tip("shears", RATING));
        out.add(tip("quern_power", GRIND));
        out.add(tip("body", INERTIA, IDLE));
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new QuernBlockEntity(pos, state);
    }

    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.QUERN_ENTITY.get()) return null;
        return (l, p, s, machine) -> ((QuernBlockEntity) machine).serverTick();
    }

    /** Broken: what it held falls out. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof MachineBlockEntity machine) {
            net.minecraft.world.Containers.dropContents(level, pos, machine.contents());
        }
        if (!state.is(newState.getBlock())) Bakehouses.changed();
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
