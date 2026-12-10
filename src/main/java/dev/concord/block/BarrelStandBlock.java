package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.settlement.Barrels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A barrel stand (BarrelStandBlockEntity): set against a store (its facing), filling barrels from the
 * pipes or emptying them into them. Placed, it faces what it was set against; the wrench on a face
 * turns it to the store that way, and sneak-used switches filling and emptying. A barrel in hand puts
 * one on it; used with nothing, it says what it's doing.
 */
public class BarrelStandBlock extends BaseEntityBlock implements Wrenchable {
    /** Its store's side: only round it (on end, its barrel's round showed gaps). */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Filling barrels (else emptying them). */
    public static final BooleanProperty FILLING = BooleanProperty.create("filling");
    public static final MapCodec<BarrelStandBlock> CODEC = simpleCodec(BarrelStandBlock::new);

    public BarrelStandBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(FILLING, true));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FILLING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // Set against a side, that way; on a floor or under a ceiling, the way the player's looking.
        Direction against = context.getClickedFace().getOpposite();
        return defaultBlockState().setValue(FACING, against.getAxis().isHorizontal() ? against : context.getHorizontalDirection());
    }

    public static boolean filling(BlockState state) {
        return state.getValue(FILLING);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BarrelStandBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.BARREL_STAND_ENTITY.get()) return null;
        return (l, p, s, be) -> ((BarrelStandBlockEntity) be).serverTick();
    }

    /** The wrench on a face: its store is that way. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (!side.getAxis().isHorizontal() || side == state.getValue(FACING)) return false;
        level.setBlock(pos, state.setValue(FACING, side), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        return true;
    }

    /** Sneak-used or -hit: filling or emptying. */
    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        boolean fill = !filling(state);
        level.setBlock(pos, state.setValue(FILLING, fill), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable(fill ? "concord.barrel_stand.filling" : "concord.barrel_stand.emptying"), true);
        return true;
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return side != state.getValue(FACING);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
                                              BlockHitResult hit) {
        if (stack.getItem() instanceof dev.concord.item.WrenchItem || dev.concord.item.Instruments.reads(stack)) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (!id.equals(Barrels.EMPTY) && Barrels.fluidOf(id) == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof BarrelStandBlockEntity be && be.load(stack)) {
            if (!player.getAbilities().instabuild) stack.shrink(1);
            return ItemInteractionResult.CONSUME;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof BarrelStandBlockEntity be) player.displayClientMessage(status(be), true);
        return InteractionResult.CONSUME;
    }

    /** What it's doing, in a line. */
    static Component status(BarrelStandBlockEntity be) {
        String mode = be.filling() ? "filling" : "emptying";
        if (!be.waiting().isEmpty()) return Component.translatable("concord.barrel_stand." + mode + "." + be.waiting());
        if (!be.hasBarrel()) return Component.translatable("concord.barrel_stand." + mode + ".none");
        double litres = be.fluid().isEmpty() ? 0 : be.kg() / Barrels.kg(be.fluid()) * Barrels.LITRES;
        Component what = be.fluid().isEmpty() ? Component.translatable("concord.barrel_stand.nothing")
                : Component.translatable("concord.fluid." + be.fluid());
        return Component.translatable("concord.barrel_stand." + mode + ".at", what, Math.round(litres), Math.round(Barrels.LITRES));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!newState.is(this)) {
            if (level instanceof ServerLevel && level.getBlockEntity(pos) instanceof BarrelStandBlockEntity be) {
                ItemStack drop = be.dropped();
                if (!drop.isEmpty()) Block.popResource(level, pos, drop);
            }
            dev.concord.liquid.Liquids.changed(level, pos);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.item.Item.TooltipContext context, java.util.List<Component> tooltip,
                                net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(ConduitBlock.tip("barrel_stand").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
