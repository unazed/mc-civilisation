package dev.concord.settlement;

import dev.concord.debug.DebugLog;
import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.RoomScanner;
import dev.concord.room.StandSpot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Teleporting between a player's own Town Halls from the claim map. */
public final class Travel {
    /** Game time of each player's last trip, for the cooldown. Not saved: a restart resets it. */
    private static final Map<UUID, Long> LAST_TRIP = new HashMap<>();

    private Travel() {
    }

    public static void toTownHall(ServerPlayer player, BlockPos hall) {
        if (!ConcordConfig.TELEPORT_ENABLED.get()) {
            fail(player, "concord.travel.disabled");
            return;
        }
        ServerLevel level = player.serverLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> dest = data.settlementAtHall(dim, hall);
        if (dest.isEmpty()) {
            fail(player, "concord.travel.no_hall");
            return;
        }
        Optional<Colony> colony = data.colony(dest.get().colonyId());
        if (colony.isEmpty() || !colony.get().owner().equals(player.getUUID())) {
            fail(player, "concord.travel.not_yours");
            return;
        }
        int range = ConcordConfig.USE_RANGE.get();
        if (hall.closerToCenterThan(player.position(), range)) {
            fail(player, "concord.travel.already_here");
            return;
        }
        if (ConcordConfig.TELEPORT_FROM_TOWN_HALL_ONLY.get() && !nearOwnHall(player, data, colony.get(), dim, range)) {
            fail(player, "concord.travel.not_at_hall", range);
            return;
        }
        long now = level.getGameTime();
        long cooldown = ConcordConfig.TELEPORT_COOLDOWN.get() * 20L;
        Long last = LAST_TRIP.get(player.getUUID());
        if (last != null && now >= last && now - last < cooldown) {
            fail(player, "concord.travel.cooldown", (cooldown - (now - last) + 19) / 20);
            return;
        }

        RoomScanner.Result room = RoomCheck.around(level, hall, ConcordConfig.MAX_ROOM_VOLUME.get());
        Optional<Long> spot = room.ok() ? StandSpot.nearest(room.cells(), hall.getX(), hall.getY(), hall.getZ())
                : Optional.empty();
        if (spot.isEmpty()) {
            fail(player, "concord.travel.no_room", dest.get().name());
            return;
        }
        long p = spot.get();
        double x = RoomScanner.unpackX(p) + 0.5, y = RoomScanner.unpackY(p), z = RoomScanner.unpackZ(p) + 0.5;
        // Face the Town Hall on arrival.
        float yaw = (float) Math.toDegrees(Math.atan2(-(hall.getX() + 0.5 - x), hall.getZ() + 0.5 - z));
        DebugLog.log(level.getServer(), "travel", player.getName().getString() + " travelled to " + dest.get().name());
        player.teleportTo(level, x, y, z, yaw, 0f);
        LAST_TRIP.put(player.getUUID(), now);
        player.displayClientMessage(Component.translatable("concord.travel.arrived", dest.get().name()), true);
    }

    /** Cooldowns belong to one world. */
    public static void forget() {
        LAST_TRIP.clear();
    }

    private static boolean nearOwnHall(ServerPlayer player, ConcordData data, Colony colony, String dim, int range) {
        for (Settlement s : data.settlementsOf(colony)) {
            if (s.dimension().equals(dim) && s.townHall().closerToCenterThan(player.position(), range)) {
                return true;
            }
        }
        return false;
    }

    private static void fail(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(Component.translatable(key, args));
    }
}
