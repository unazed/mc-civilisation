package dev.concord.block;

import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.settlement.Forests;
import dev.concord.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Optional;

/**
 * A forester's lodge. Open-air, like a farm: its working boundary is the ground marked with the
 * marking tool within a farm's range, its stands every third block of it from here, each reachable
 * from the top of this block (Forests). Until one is saved, it does nothing.
 */
public class ForesterLodgeBlock extends Block implements ControllerBlock, Carded {
    public static final MapCodec<ForesterLodgeBlock> CODEC = simpleCodec(ForesterLodgeBlock::new);

    public ForesterLodgeBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel sl) || !(placer instanceof ServerPlayer player)) {
            return;
        }
        Optional<Settlement> s = ConcordData.get(sl.getServer()).claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            player.displayClientMessage(Component.translatable("concord.lodge.outside"), true);
            return;
        }
        DebugLog.log(sl.getServer(), "controller", "Lodge placed at " + pos.toShortString() + " in " + s.get().name());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) {
            return InteractionResult.PASS;
        }
        Forests.forget(sl, pos); // a fresh reach check, so the screen is current
        sendView(sp, sl, pos, false);
        return InteractionResult.CONSUME;
    }

    /** Sends the lodge screen's data; quiet (a refresh of an open screen) skips the chat messages. */
    public static void sendView(ServerPlayer sp, ServerLevel sl, BlockPos pos, boolean quiet) {
        if (!Forests.isLodge(sl, pos)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.lodge.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        PacketDistributor.sendToPlayer(sp, Forests.view(sl, data, s.get(), pos));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData.get(sl.getServer()).forgetStructure(SettlementService.dimensionId(sl), pos);
            Forests.forget(sl, pos);
            DebugLog.log(sl.getServer(), "controller", "Lodge removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
