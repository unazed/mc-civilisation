package dev.concord.block;

import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.room.Box;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Smelters;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.Optional;

/**
 * A shaft furnace's top, its controller (the owner's design, 2026-12-22): set on a shaft one block
 * across walled in masonry, a flue over it, a tuyere at the foot of its wall. Ore and charcoal used
 * on it are its charge; lit with flint and steel or a torch (Smelters.light); tapped at its tuyere.
 * Its smelt is a heat body (ShaftFurnaceBlockEntity) in its flue's network.
 */
public class ShaftFurnaceBlock extends Block implements ControllerBlock, EntityBlock, Carded {
    public static final MapCodec<ShaftFurnaceBlock> CODEC = simpleCodec(ShaftFurnaceBlock::new);

    public ShaftFurnaceBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ShaftFurnaceBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel sl) || !(placer instanceof ServerPlayer player)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        String dim = SettlementService.dimensionId(sl);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            player.displayClientMessage(Component.translatable("concord.furnace.outside"), true);
            return;
        }
        data.setMarks(dim, pos, List.of(Box.of(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ())));
        DebugLog.log(sl.getServer(), "controller", "Shaft furnace placed at " + pos.toShortString() + " in " + s.get().name());
    }

    /** Ore or anything that burns charges it; flint and steel or a torch lights it, if it's a closed shaft, charged, with a flue. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
                                              BlockHitResult hit) {
        boolean lights = stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.TORCH);
        if (!lights && !Smelters.charges(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return ItemInteractionResult.FAIL;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty() || !SettlementService.canBuild(sp, data, s.get())) {
            sp.displayClientMessage(Component.translatable("concord.furnace.outside"), true);
            return ItemInteractionResult.FAIL;
        }
        if (!lights) {
            sp.displayClientMessage(Smelters.chargeByHand(sl, pos, stack, sp.isCreative()), true);
            level.playSound(null, pos, SoundEvents.GRAVEL_PLACE, SoundSource.BLOCKS, 0.6f, 1);
            return ItemInteractionResult.CONSUME;
        }
        String why = Smelters.light(sl, data, pos, true);
        if (why != null) {
            sp.displayClientMessage(Component.translatable("concord.furnace.state." + why), true);
            return ItemInteractionResult.FAIL;
        }
        level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 1, 1);
        if (stack.is(Items.FLINT_AND_STEEL)) stack.hurtAndBreak(1, sp, LivingEntity.getSlotForHand(hand));
        sp.displayClientMessage(Component.translatable("concord.furnace.lit"), true);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return net.minecraft.world.InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return net.minecraft.world.InteractionResult.PASS;
        Smelters.forget(sl, pos);
        Smelters.sendView(sp, sl, pos, false);
        return net.minecraft.world.InteractionResult.CONSUME;
    }

    /** Set down: a flue over it may join it now. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.heat.Flues.changed(level, pos);
    }

    /** Broken: what it was charged with falls out (a smelt under way is lost). */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            for (ItemStack drop : Smelters.held(sl, pos)) Block.popResource(level, pos, drop);
            ConcordData.get(sl.getServer()).forgetStructure(SettlementService.dimensionId(sl), pos);
            Smelters.forget(sl, pos);
            dev.concord.heat.Flues.changed(level, pos);
            DebugLog.log(sl.getServer(), "controller", "Shaft furnace removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
