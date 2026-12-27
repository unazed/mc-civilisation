package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import dev.concord.debug.DebugLog;
import com.mojang.serialization.MapCodec;
import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.OpenFoundingScreenPayload;
import dev.concord.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The settlement controller. Using an unfounded one starts founding; using a founded one
 * opens the administration menu. Breaking it disbands the settlement.
 */
public class TownHallBlock extends Block implements ControllerBlock, Carded {
    public static final MapCodec<TownHallBlock> CODEC = simpleCodec(TownHallBlock::new);

    public TownHallBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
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
        if (data.settlementAtHall(SettlementService.dimensionId(sl), pos).isPresent()) {
            PacketDistributor.sendToPlayer(sp, AdminSnapshotPayload.forPlayer(sp));
            return InteractionResult.CONSUME;
        }

        Optional<Component> problem = SettlementService.checkSite(sp, sl, pos);
        if (problem.isPresent()) {
            sp.sendSystemMessage(problem.get());
            return InteractionResult.CONSUME;
        }
        Optional<Colony> colony = data.colonyOf(sp.getUUID());
        List<OpenFoundingScreenPayload.Source> sources = new ArrayList<>();
        int required = ConcordConfig.SETTLERS_REQUIRED.get();
        if (colony.isPresent()) {
            int spare = 0;
            for (Settlement other : data.settlementsOf(colony.get())) {
                int n = SettlementService.spare(data, other);
                if (n > 0) sources.add(new OpenFoundingScreenPayload.Source(other.id(), other.name(), data.villagersOf(other).size(), n));
                spare += n;
            }
            if (spare < required) {
                sp.sendSystemMessage(Component.translatable("concord.found.not_enough_villagers", required, spare,
                        ConcordConfig.MIN_VILLAGERS_KEPT.get()));
                return InteractionResult.CONSUME;
            }
        }
        PacketDistributor.sendToPlayer(sp, new OpenFoundingScreenPayload(pos, colony.isEmpty(),
                colony.map(Colony::name).orElse(""), ConcordConfig.MAX_NAME_LENGTH.get(), sources, required));
        return InteractionResult.CONSUME;
    }

    /** Runs however the block disappears (player, explosion, commands), so no settlement is left without a hall. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!oldState.is(state.getBlock()) && level instanceof ServerLevel sl) {
            DebugLog.log(sl.getServer(), "controller", "Town Hall placed at " + pos.toShortString());
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            SettlementService.onTownHallGone(sl, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
