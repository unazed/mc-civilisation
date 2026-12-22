package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps each Town Hall's "enclosed room" status up to date. A settlement is re-checked on the
 * tick after a block changes inside its claims, and every loaded one is swept periodically to
 * catch anything else (explosions, fluids, commands).
 */
public final class SettlementIntegrity {
    /** Settlements waiting for a re-check, per dimension. */
    private static final Map<String, Set<UUID>> PENDING = new HashMap<>();

    private SettlementIntegrity() {
    }

    public static void register(IEventBus gameBus) {
        gameBus.addListener(SettlementIntegrity::onBreak);
        gameBus.addListener(SettlementIntegrity::onPlace);
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level) {
            queue(level, event.getPos());
            if (level instanceof ServerLevel sl) {
                Homes.touched(sl, event.getPos(), event.getState());
                Farms.touched(sl, event.getPos(), event.getState());
                Forests.touched(sl, event.getPos());
                Clamps.touched(sl, event.getPos());
                Kilns.touched(sl, event.getPos());
                Beehives.touched(sl, event.getPos());
                Smelters.touched(sl, event.getPos());
                Pens.touched(sl, event.getPos());
            }
        }
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel sl) {
            var refused = Accessories.refusal(sl, event.getPos(), event.getPlacedBlock().getBlock());
            if (refused.isPresent()) {
                event.setCanceled(true);
                if (event.getEntity() instanceof ServerPlayer player) player.displayClientMessage(refused.get(), true);
                return;
            }
        }
        if (event.getLevel() instanceof Level level) {
            queue(level, event.getPos());
            if (level instanceof ServerLevel sl) {
                Homes.touched(sl, event.getPos(), event.getPlacedBlock());
                Farms.touched(sl, event.getPos(), event.getPlacedBlock());
                Forests.touched(sl, event.getPos());
                Clamps.touched(sl, event.getPos());
                Kilns.touched(sl, event.getPos());
                Beehives.touched(sl, event.getPos());
                Smelters.touched(sl, event.getPos());
                Pens.touched(sl, event.getPos());
            }
        }
    }

    private static void queue(Level level, BlockPos pos) {
        if (level.isClientSide || level.getServer() == null) {
            return;
        }
        String dim = SettlementService.dimensionId(level);
        ConcordData.get(level.getServer()).claimOwner(dim, ChunkPos.asLong(pos))
                .ifPresent(s -> PENDING.computeIfAbsent(dim, k -> new HashSet<>()).add(s.id()));
    }

    /** Every tick (TickSchedule): the Town Halls whose rooms had a block change near them are checked again. */
    public static void touched(ServerLevel level) {
        ConcordData data = ConcordData.get(level.getServer());
        Set<UUID> pending = PENDING.remove(SettlementService.dimensionId(level));
        if (pending != null) {
            for (UUID id : pending) {
                data.settlement(id).ifPresent(s -> recheck(level, data, s));
            }
        }
    }

    /** Now and then (TickSchedule.TOWN_HALLS): every loaded Town Hall's room is checked again. */
    public static void sweep(ServerLevel level) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        for (Settlement s : data.allSettlements().stream().filter(s -> s.dimension().equals(dim)).toList()) {
            if (level.isLoaded(s.townHall())) {
                recheck(level, data, s);
            }
        }
    }

    /** Re-runs the room check and tells the owner if the status changed. */
    public static void recheck(ServerLevel level, ConcordData data, Settlement s) {
        RoomScanner.Result room = RoomCheck.around(level, s.townHall(), ConcordConfig.MAX_ROOM_VOLUME.get());
        boolean ok = room.ok();
        if (ok == s.enclosed()) {
            return;
        }
        data.setEnclosed(s, ok);
        UUID owner = data.colony(s.colonyId()).map(Colony::owner).orElse(null);
        ServerPlayer player = owner == null ? null : level.getServer().getPlayerList().getPlayer(owner);
        if (player == null) {
            return;
        }
        if (ok) {
            player.sendSystemMessage(Component.translatable("concord.integrity.repaired", s.name()));
        } else {
            player.sendSystemMessage(Component.translatable("concord.integrity.broken", s.name(),
                    Component.translatable("concord.integrity.reason." + room.outcome().name().toLowerCase())));
        }
    }
}
