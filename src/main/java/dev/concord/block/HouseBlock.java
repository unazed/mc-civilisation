package dev.concord.block;

import dev.concord.debug.DebugLog;
import com.mojang.serialization.MapCodec;
import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.Box;
import dev.concord.room.RoomScanner;
import dev.concord.settlement.Marking;
import dev.concord.settlement.RoomCheck;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Homes;
import dev.concord.room.RoomBoxes;
import dev.concord.sim.Housing;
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
import dev.concord.network.HouseViewPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.Set;
import java.util.Optional;

/**
 * A home. Placed inside a settlement, in an enclosed room; its working boundary defaults to
 * whatever part of the room isn't already used. Beds lining that space house villagers, as
 * many as its walkable floor area allows (see Homes and sim.Housing).
 */
public class HouseBlock extends Block implements ControllerBlock {
    public static final MapCodec<HouseBlock> CODEC = simpleCodec(HouseBlock::new);

    public HouseBlock(Properties properties) {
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
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            player.sendSystemMessage(Component.translatable("concord.house.outside"));
            return;
        }
        RoomScanner.Result room = RoomCheck.around(sl, pos, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) {
            player.sendSystemMessage(Component.translatable("concord.house.broken"));
            return;
        }
        if (dev.concord.settlement.Accessories.isHallRoom(sl, data, room)) {
            player.sendSystemMessage(Component.translatable("concord.structure.in_hall"));
            return;
        }
        Set<Long> space = RoomCheck.space(sl, room);
        List<Box> working = Marking.defaultWorking(sl, pos, space);
        data.setMarks(SettlementService.dimensionId(sl), pos, working);
        DebugLog.log(sl.getServer(), "controller", "House placed at " + pos.toShortString() + " in " + s.get().name()
                + ": " + working.size() + " working box(es) from a room of " + room.volume() + " cells");
        int floor = RoomBoxes.floorArea(RoomBoxes.clip(space, working));
        player.sendSystemMessage(working.isEmpty()
                ? Component.translatable("concord.stockpile.no_space", s.get().name())
                : Component.translatable("concord.house.placed", s.get().name(), floor,
                Housing.capacity(floor, ConcordConfig.HOUSE_FIRST_AREA.get(), ConcordConfig.HOUSE_EXTRA_AREA.get())));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) {
            return InteractionResult.PASS;
        }
        sendView(sp, sl, pos, false);
        return InteractionResult.CONSUME;
    }

    /** Sends the House screen's data; quiet (a refresh of an open screen) skips the chat messages. */
    public static void sendView(ServerPlayer sp, ServerLevel sl, BlockPos pos, boolean quiet) {
        if (!(sl.getBlockState(pos).getBlock() instanceof HouseBlock)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.house.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        Homes.Result homes = Homes.refresh(sl, data, s.get());
        // Check reach from the Town Hall now (if stale) so the screen is current, then work it out again.
        Homes.checkFromHall(sl, data, s.get(), homes.usable());
        homes = Homes.refresh(sl, data, s.get());
        Optional<Homes.House> house = homes.houses().stream().filter(h -> h.controller().equals(pos)).findFirst();
        if (house.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.house.broken"), true);
        } else {
            Homes.House h = house.get();
            List<HouseViewPayload.Slot> slots = h.slots().stream()
                    .map(sl2 -> new HouseViewPayload.Slot(sl2.head(), sl2.foot(), sl2.state().ordinal(), sl2.resident()))
                    .toList();
            PacketDistributor.sendToPlayer(sp, new HouseViewPayload(pos, dev.concord.settlement.Naming.place(sl, pos),
                    new HouseViewPayload.Floor(h.floorArea(), h.capacity(), new HouseViewPayload.Rule(ConcordConfig.HOUSE_FIRST_AREA.get(), ConcordConfig.HOUSE_EXTRA_AREA.get())),
                    new HouseViewPayload.Living(h.living().light(), h.living().celsius(), h.living().people()), slots,
                    dev.concord.settlement.Groups.fuels(sl, data, s.get(), pos)));
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData.get(sl.getServer()).forgetStructure(SettlementService.dimensionId(sl), pos);
            DebugLog.log(sl.getServer(), "controller", "House removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
