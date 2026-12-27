package dev.concord.block;

import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.debug.DebugLog;
import dev.concord.data.Settlement;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.TarStills;
import dev.concord.room.Box;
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
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.Optional;

/**
 * A tar still's pot, its controller (the owner's design, 2026-12-10): set over a firebox or a heating
 * wall, a worm tub beside it, receivers beside the worm and a pitch bay beside the pot; tar piped
 * into its sides. Its charge is a heat body (TarStillBlockEntity); worked by a stillman, or set to
 * run itself where everything is piped (settlement/TarStills).
 */
public class TarStillBlock extends Block implements ControllerBlock, EntityBlock, Carded {
    public static final MapCodec<TarStillBlock> CODEC = simpleCodec(TarStillBlock::new);

    public TarStillBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TarStillBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel sl) || !(placer instanceof ServerPlayer player)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        String dim = SettlementService.dimensionId(sl);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            player.displayClientMessage(Component.translatable("concord.still.outside"), true);
            return;
        }
        data.setMarks(dim, pos, List.of(Box.of(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ())));
        DebugLog.log(sl.getServer(), "controller", "Tar still placed at " + pos.toShortString() + " in " + s.get().name());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        TarStills.forget(sl, pos);
        TarStills.send(sp, sl, pos, false);
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            ConcordData.get(sl.getServer()).forgetStructure(SettlementService.dimensionId(sl), pos);
            TarStills.forget(sl, pos);
            dev.concord.liquid.Liquids.changed(level, pos);
            DebugLog.log(sl.getServer(), "controller", "Tar still removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
