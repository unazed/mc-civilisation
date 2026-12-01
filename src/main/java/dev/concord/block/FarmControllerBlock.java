package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.settlement.FarmView;
import dev.concord.settlement.Farms;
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

import java.util.List;
import java.util.Optional;

/**
 * A farm. Open-air: no room needed. Its working boundary is the farmland marked with the marking
 * tool within its range boundary, every plot reachable from the top of this block. Until one is
 * saved, it does nothing.
 */
public class FarmControllerBlock extends Block implements ControllerBlock {
    public static final MapCodec<FarmControllerBlock> CODEC = simpleCodec(FarmControllerBlock::new);

    public FarmControllerBlock(Properties properties) {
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
            player.sendSystemMessage(Component.translatable("concord.farm.outside"));
            return;
        }
        DebugLog.log(sl.getServer(), "controller", "Farm placed at " + pos.toShortString() + " in " + s.get().name());
        player.sendSystemMessage(Component.translatable("concord.farm.placed", s.get().name(), ConcordConfig.FARM_RANGE.get()));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) {
            return InteractionResult.PASS;
        }
        Farms.forget(sl, pos); // a fresh reach check, so the screen is current
        sendView(sp, sl, pos, false);
        return InteractionResult.CONSUME;
    }

    /** Sends the farm screen's data; quiet (a refresh of an open screen) skips the chat messages. */
    public static void sendView(ServerPlayer sp, ServerLevel sl, BlockPos pos, boolean quiet) {
        if (!Farms.isFarm(sl, pos)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.farm.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        PacketDistributor.sendToPlayer(sp, FarmView.build(sl, data, s.get(), pos));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData.get(sl.getServer()).setMarks(SettlementService.dimensionId(sl), pos, List.of());
            ConcordData.get(sl.getServer()).setStructureName(SettlementService.dimensionId(sl), pos, "");
            Farms.forget(sl, pos);
            ConcordData.get(sl.getServer()).forgetCropMix(SettlementService.dimensionId(sl), pos);
            ConcordData.get(sl.getServer()).forgetLinks(SettlementService.dimensionId(sl), pos);
            DebugLog.log(sl.getServer(), "controller", "Farm removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
