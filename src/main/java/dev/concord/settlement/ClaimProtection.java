package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.Optional;

/**
 * Stops other players breaking or placing blocks inside a settlement's claims.
 * Border push-back and access levels come later.
 */
public final class ClaimProtection {
    private ClaimProtection() {
    }

    public static void register(IEventBus gameBus) {
        gameBus.addListener(ClaimProtection::onBreak);
        gameBus.addListener(ClaimProtection::onPlace);
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && event.getLevel() instanceof Level level
                && denied(player, level, event.getPos())) {
            event.setCanceled(true);
        }
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getLevel() instanceof Level level
                && denied(player, level, event.getPos())) {
            event.setCanceled(true);
        }
    }

    /** Whether a player may not change this block (a claim of a settlement they can't build in); tells them so. Server side. */
    public static boolean denied(net.minecraft.world.entity.player.Player who, Level level, BlockPos pos) {
        return who instanceof ServerPlayer player && denied(player, level, pos);
    }

    private static boolean denied(ServerPlayer player, Level level, BlockPos pos) {
        if (level.getServer() == null) {
            return false;
        }
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> owner = data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(pos));
        if (owner.isEmpty() || SettlementService.canBuild(player, data, owner.get())) {
            return false;
        }
        player.displayClientMessage(Component.translatable("concord.claim.protected", owner.get().name()), true);
        return true;
    }
}
