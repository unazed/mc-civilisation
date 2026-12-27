package dev.concord.block;

import dev.concord.item.Carded;
import dev.concord.item.Card;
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
 * A Library: placed in an enclosed room in a settlement (not the Town Hall's); Study Desks in its
 * working space are its scholars' places, and bookshelves in or lining it make them quicker.
 */
public class LibraryBlock extends Block implements ControllerBlock, Carded {
    public static final MapCodec<LibraryBlock> CODEC = simpleCodec(LibraryBlock::new);

    public LibraryBlock(Properties properties) {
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
            player.displayClientMessage(Component.translatable("concord.library.outside"), true);
            return;
        }
        RoomScanner.Result room = RoomCheck.around(sl, pos, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) {
            player.displayClientMessage(Component.translatable("concord.library.broken"), true);
            return;
        }
        if (dev.concord.settlement.Accessories.isHallRoom(sl, data, room)) {
            player.displayClientMessage(Component.translatable("concord.structure.in_hall"), true);
            return;
        }
        List<Box> working = Marking.defaultWorking(sl, pos, RoomCheck.space(sl, room));
        data.setMarks(SettlementService.dimensionId(sl), pos, working);
        DebugLog.log(sl.getServer(), "controller", "Library placed at " + pos.toShortString() + " in " + s.get().name()
                + ": " + working.size() + " working box(es) from a room of " + room.volume() + " cells");
        if (working.isEmpty()) player.displayClientMessage(Component.translatable("concord.library.no_space"), true);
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
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            sp.displayClientMessage(Component.translatable("concord.library.outside"), true);
            return InteractionResult.CONSUME;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return InteractionResult.CONSUME;
        }
        Optional<String> problem = dev.concord.settlement.Library.problem(sl, pos);
        if (problem.isPresent()) {
            sp.displayClientMessage(Component.translatable(problem.get(), s.get().name()), true);
            return InteractionResult.CONSUME;
        }
        dev.concord.settlement.Library.Contents c = dev.concord.settlement.Library.contents(sl, pos);
        sp.displayClientMessage(Component.translatable("concord.library.status", c.desks().size(), c.shelves(),
                Math.round(c.bonus() * 100)), true);
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData.get(sl.getServer()).forgetStructure(SettlementService.dimensionId(sl), pos);
            DebugLog.log(sl.getServer(), "controller", "Library removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
