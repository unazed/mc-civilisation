package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A Solar Still: a pan of water under sloping glass (SolarStillBlockEntity). It draws water, salty or
 * not, from a tank against its side, the sun evaporates it, and the fresh water runs into the tank
 * under it; the salt is left in the pan. Used, it hands over its salt and says how it's doing.
 * Inside a Workshop's working space (under a glass roof) its workers take the salt.
 */
public class SolarStillBlock extends Block implements EntityBlock {
    public static final String MACHINE = "concord:solar_still";
    public static final MapCodec<SolarStillBlock> CODEC = simpleCodec(SolarStillBlock::new);

    public SolarStillBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    private static final net.minecraft.world.phys.shapes.VoxelShape SHAPE = Block.box(0, 0, 0, 16, 10, 16);

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                                                  net.minecraft.world.phys.shapes.CollisionContext context) {
        return SHAPE;
    }

    /** Furniture: villagers walk round it, not over it. */
    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        dev.concord.settlement.Workshops.changed();
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, java.util.List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("concord.solar_still.tip").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("concord.solar_still.tip_water").withStyle(ChatFormatting.GRAY));
    }

    /** The tools that read blocks pass through to the item. */
    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                               net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (dev.concord.item.Instruments.reads(stack)) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    /** Used: its salt into the player's hands, and how it's doing. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof SolarStillBlockEntity still) {
            ItemStack salt = still.take(dev.concord.settlement.Planting.id(dev.concord.ConcordRegistry.SALT.get()), 64);
            if (!salt.isEmpty() && !sp.getInventory().add(salt)) sp.drop(salt, false);
            sp.displayClientMessage(still.status(), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SolarStillBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.SOLAR_STILL_ENTITY.get()) return null;
        return (l, p, s, still) -> ((SolarStillBlockEntity) still).serverTick((ServerLevel) l);
    }

    /** Broken: its salt falls out. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            if (level.getBlockEntity(pos) instanceof SolarStillBlockEntity still) {
                ItemStack salt = still.take(dev.concord.settlement.Planting.id(dev.concord.ConcordRegistry.SALT.get()), 64);
                if (!salt.isEmpty()) Block.popResource(level, pos, salt);
            }
            dev.concord.settlement.Workshops.changed();
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
