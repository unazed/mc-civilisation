package dev.concord.power;

import com.mojang.serialization.MapCodec;
import dev.concord.ConcordRegistry;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A clutch: an axle straight through, the far one only while engaged. FACING is the side it stays
 * joined to (the block it was placed against); right-click engages or lets go. Letting go splits
 * the network and each side keeps its speed; engaging joins them at the speed that keeps their
 * momentum (`Network.join`).
 */
public class ClutchBlock extends KineticBlock implements Coupling {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty ENGAGED = BooleanProperty.create("engaged");
    /** Engaged but not locked: the plates slip, passing CAPACITY across (set by {@link Power}). */
    public static final BooleanProperty SLIPPING = BooleanProperty.create("slipping");
    public static final MapCodec<ClutchBlock> CODEC = simpleCodec(ClutchBlock::new);

    public static final double INERTIA = 1, RATING = 1200, FRICTION = 2, CAPACITY = 700;

    public ClutchBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ENGAGED, true).setValue(SLIPPING, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ENGAGED, SLIPPING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = defaultBlockState().setValue(FACING, context.getClickedFace().getOpposite());
        return Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        Direction f = state.getValue(FACING);
        return face == f || face == f.getOpposite() && joined(state);
    }

    @Override
    protected void tips(java.util.List<net.minecraft.network.chat.Component> out) {
        out.add(tip("shears", RATING));
        out.add(tip("clutch_side"));
        out.add(tip("clutch_use"));
        out.add(tip("clutch_slip", CAPACITY));
        out.add(tip("body", INERTIA, FRICTION));
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, FRICTION);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        // The tachometer reads it rather than working it.
        if (stack.is(ConcordRegistry.TACHOMETER.get())) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        boolean on = !state.getValue(ENGAGED);
        // Engaging starts slipping; Power locks it as soon as both sides turn together.
        level.setBlock(pos, state.setValue(ENGAGED, on).setValue(SLIPPING, on), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, on ? 0.6f : 0.5f);
        Power.changed(level, pos);
        return InteractionResult.CONSUME;
    }

    @Override
    public Direction input(BlockState state) {
        return state.getValue(FACING);
    }

    @Override
    public boolean active(BlockState state) {
        return state.getValue(ENGAGED);
    }

    @Override
    public boolean joined(BlockState state) {
        return state.getValue(ENGAGED) && !state.getValue(SLIPPING);
    }

    @Override
    public BlockState join(BlockState state, boolean on) {
        return state.setValue(SLIPPING, !on);
    }

    @Override
    public double capacity() {
        return CAPACITY;
    }
}
