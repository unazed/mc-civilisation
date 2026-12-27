package dev.concord.block;

import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.room.Box;
import dev.concord.room.RoomScanner;
import dev.concord.settlement.Marking;
import dev.concord.settlement.RoomCheck;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Workshops;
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
 * A workshop's controller: a machine room. Placed inside a settlement in an enclosed room; its
 * working boundary defaults to whatever part of the room isn't already used, and every machine
 * (a block with recipes) in that space or lining it is one of its stations. See Workshops.
 */
public class WorkshopBlock extends Block implements ControllerBlock, Carded {
    public static final MapCodec<WorkshopBlock> CODEC = simpleCodec(WorkshopBlock::new);

    public WorkshopBlock(Properties properties) {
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
            player.displayClientMessage(Component.translatable("concord.workshop.outside"), true);
            return;
        }
        RoomScanner.Result room = RoomCheck.around(sl, pos, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) {
            player.displayClientMessage(Component.translatable("concord.workshop.broken"), true);
            return;
        }
        if (dev.concord.settlement.Accessories.isHallRoom(sl, data, room)) {
            player.displayClientMessage(Component.translatable("concord.structure.in_hall"), true);
            return;
        }
        List<Box> working = Marking.defaultWorking(sl, pos, RoomCheck.space(sl, room));
        data.setMarks(dim, pos, working);
        DebugLog.log(sl.getServer(), "controller", "Workshop placed at " + pos.toShortString() + " in " + s.get().name()
                + ": " + working.size() + " working box(es) from a room of " + room.volume() + " cells");
        if (working.isEmpty()) player.displayClientMessage(Component.translatable("concord.workshop.no_space"), true);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData.get(sl.getServer()).forgetStructure(SettlementService.dimensionId(sl), pos);
            Workshops.changed();
            DebugLog.log(sl.getServer(), "controller", "Workshop removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** Its screen. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        Workshops.sendView(sp, sl, pos);
        return InteractionResult.CONSUME;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
