package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.Box;
import dev.concord.room.RoomScanner;
import dev.concord.settlement.Bakehouses;
import dev.concord.debug.DebugLog;
import dev.concord.settlement.Marking;
import dev.concord.settlement.RoomCheck;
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
 * A bakehouse's controller. Placed inside a settlement, in an enclosed room; its working boundary
 * defaults to whatever part of the room isn't already used, and the Querns and Ovens in that
 * space (or lining it) are its stations. See Bakehouses.
 */
public class BakehouseBlock extends Block implements ControllerBlock {
    public static final MapCodec<BakehouseBlock> CODEC = simpleCodec(BakehouseBlock::new);

    public BakehouseBlock(Properties properties) {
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
            player.sendSystemMessage(Component.translatable("concord.bakehouse.outside"));
            return;
        }
        RoomScanner.Result room = RoomCheck.around(sl, pos, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) {
            player.sendSystemMessage(Component.translatable("concord.bakehouse.broken"));
            return;
        }
        if (dev.concord.settlement.Accessories.isHallRoom(sl, data, room)) {
            player.sendSystemMessage(Component.translatable("concord.structure.in_hall"));
            return;
        }
        List<Box> working = Marking.defaultWorking(sl, pos, RoomCheck.space(sl, room));
        data.setMarks(dim, pos, working);
        DebugLog.log(sl.getServer(), "controller", "Bakehouse placed at " + pos.toShortString() + " in " + s.get().name()
                + ": " + working.size() + " working box(es) from a room of " + room.volume() + " cells");
        player.sendSystemMessage(Component.translatable(
                working.isEmpty() ? "concord.bakehouse.no_space" : "concord.bakehouse.placed", s.get().name()));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        sendView(sp, sl, pos, false);
        return InteractionResult.CONSUME;
    }

    /** Sends the bakehouse screen's data; quiet (a refresh of an open screen) skips the chat messages. */
    public static void sendView(ServerPlayer sp, ServerLevel sl, BlockPos pos, boolean quiet) {
        if (!Bakehouses.isBakehouse(sl, pos)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.bakehouse.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, Bakehouses.view(sl, data, s.get(), pos));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData data = ConcordData.get(sl.getServer());
            String dim = SettlementService.dimensionId(sl);
            data.setMarks(dim, pos, List.of());
            data.setStructureName(dim, pos, "");
            data.forgetLinks(dim, pos);
            DebugLog.log(sl.getServer(), "controller", "Bakehouse removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
