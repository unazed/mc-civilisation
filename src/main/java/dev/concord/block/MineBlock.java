package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.room.Box;
import dev.concord.settlement.Mines;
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

import java.util.List;
import java.util.Optional;

/**
 * A mine's controller. It works the chunk it's in. Its only rule is the shaft: the 3 × 3 under
 * it open down to bedrock. It has no room and no working space; its one marked box is itself,
 * which is what makes it one of its settlement's structures. See Mines.
 */
public class MineBlock extends Block implements ControllerBlock {
    public static final MapCodec<MineBlock> CODEC = simpleCodec(MineBlock::new);

    public MineBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel sl) || !(placer instanceof ServerPlayer player)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        String dim = SettlementService.dimensionId(sl);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            player.sendSystemMessage(Component.translatable("concord.mine.outside"));
            return;
        }
        data.setMarks(dim, pos, List.of(Box.of(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ())));
        int blocked = Mines.shaft(sl, pos);
        DebugLog.log(sl.getServer(), "controller", "Mine placed at " + pos.toShortString() + " in " + s.get().name()
                + (blocked == Integer.MIN_VALUE ? ", shaft open" : ", shaft blocked at y " + blocked));
        player.sendSystemMessage(blocked == Integer.MIN_VALUE ? Component.translatable("concord.mine.placed", s.get().name())
                : Component.translatable("concord.mine.blocked", blocked));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        sendView(sp, sl, pos, false);
        return InteractionResult.CONSUME;
    }

    /** Sends the mine screen's data; quiet (a refresh of an open screen) skips the chat messages. */
    public static void sendView(ServerPlayer sp, ServerLevel sl, BlockPos pos, boolean quiet) {
        if (!Mines.isMine(sl, pos)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.mine.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, Mines.view(sl, data, s.get(), pos));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData data = ConcordData.get(sl.getServer());
            String dim = SettlementService.dimensionId(sl);
            data.setMarks(dim, pos, List.of());
            data.setStructureName(dim, pos, "");
            data.forgetLinks(dim, pos);
            data.forgetCropMix(dim, pos);
            data.setMineTarget(dim, pos, null);
            DebugLog.log(sl.getServer(), "controller", "Mine removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
