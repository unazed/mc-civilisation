package dev.concord.settlement;

import dev.concord.debug.DebugLog;
import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

/** Server-side rules for founding and removing settlements. */
public final class SettlementService {
    private SettlementService() {
    }

    public static String dimensionId(Level level) {
        return level.dimension().location().toString();
    }

    /** The chunks a new Town Hall at this position would claim. */
    public static long[] startingClaim(BlockPos hall) {
        int r = ConcordConfig.CLAIM_RADIUS.get();
        ChunkPos centre = new ChunkPos(hall);
        long[] out = new long[(2 * r + 1) * (2 * r + 1)];
        int i = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                out[i++] = ChunkPos.asLong(centre.x + dx, centre.z + dz);
            }
        }
        return out;
    }

    /**
     * Checks everything except the names. Returns an error message, or empty if founding is allowed.
     * Called when the player opens the founding screen and again when they confirm.
     */
    public static Optional<Component> checkSite(ServerPlayer player, ServerLevel level, BlockPos hall) {
        if (!level.getBlockState(hall).is(ConcordRegistry.TOWN_HALL.get())) {
            return Optional.of(Component.translatable("concord.found.not_town_hall"));
        }
        int range = ConcordConfig.USE_RANGE.get();
        if (player.distanceToSqr(hall.getCenter()) > (double) range * range) {
            return Optional.of(Component.translatable("concord.found.too_far"));
        }
        ConcordData data = ConcordData.get(level.getServer());
        String dim = dimensionId(level);
        if (data.settlementAtHall(dim, hall).isPresent()) {
            return Optional.of(Component.translatable("concord.found.already_founded"));
        }
        for (long chunk : startingClaim(hall)) {
            Optional<Settlement> owner = data.claimOwner(dim, chunk);
            if (owner.isPresent()) {
                return Optional.of(Component.translatable("concord.found.overlaps", owner.get().name()));
            }
        }
        RoomScanner.Result room = RoomCheck.around(level, hall, ConcordConfig.MAX_ROOM_VOLUME.get());
        return switch (room.outcome()) {
            case ENCLOSED -> Optional.empty();
            case NO_DOOR -> Optional.of(Component.translatable("concord.found.no_door"));
            case LEAKS -> Optional.of(Component.translatable("concord.found.leaks"));
            case TOO_BIG -> Optional.of(Component.translatable("concord.found.too_big", ConcordConfig.MAX_ROOM_VOLUME.get()));
            case NO_SPACE -> Optional.of(Component.translatable("concord.found.no_space"));
            case OUTSIDE_CLAIM -> Optional.of(Component.translatable("concord.found.outside_claim"));
        };
    }

    /** Trims a name and checks it. Returns empty if it isn't usable. */
    public static Optional<String> cleanName(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String name = raw.strip();
        if (name.isEmpty() || name.length() > ConcordConfig.MAX_NAME_LENGTH.get()) {
            return Optional.empty();
        }
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i)) || name.charAt(i) == '§') {
                return Optional.empty();
            }
        }
        return Optional.of(name);
    }

    /** Founds a settlement (and the player's colony, if this is their first). */
    /** How many villagers a settlement can spare: everyone above the minimum it must keep. */
    public static int spare(ConcordData data, Settlement s) {
        return Math.max(0, data.villagersOf(s).size() - ConcordConfig.MIN_VILLAGERS_KEPT.get());
    }

    public static void found(ServerPlayer player, BlockPos hall, String colonyNameRaw, String settlementNameRaw,
                             List<dev.concord.network.Allocation> takes) {
        ServerLevel level = player.serverLevel();
        Optional<Component> problem = checkSite(player, level, hall);
        if (problem.isPresent()) {
            player.sendSystemMessage(problem.get());
            return;
        }
        ConcordData data = ConcordData.get(level.getServer());
        Optional<String> settlementName = cleanName(settlementNameRaw);
        if (settlementName.isEmpty()) {
            player.sendSystemMessage(Component.translatable("concord.found.bad_name", ConcordConfig.MAX_NAME_LENGTH.get()));
            return;
        }

        Colony colony = data.colonyOf(player.getUUID()).orElse(null);
        // A settlement after the capital has to be founded by villagers moving there from the colony's others.
        // Settlers come from the newest arrivals of each chosen settlement, which must keep its minimum.
        List<VillagerRecord> settlers = new java.util.ArrayList<>();
        if (colony != null) {
            java.util.Set<UUID> seen = new java.util.HashSet<>();
            for (dev.concord.network.Allocation t : takes) {
                Optional<Settlement> from = data.settlement(t.settlement());
                if (from.isEmpty() || !from.get().colonyId().equals(colony.id()) || !seen.add(t.settlement())) continue;
                List<VillagerRecord> there = data.villagersOf(from.get());
                int n = Math.min(Math.max(0, t.count()), spare(data, from.get()));
                for (int i = 0; i < n; i++) settlers.add(there.get(there.size() - 1 - i));
            }
            if (settlers.size() < ConcordConfig.SETTLERS_REQUIRED.get()) {
                player.sendSystemMessage(Component.translatable("concord.found.need_settlers", ConcordConfig.SETTLERS_REQUIRED.get()));
                return;
            }
        }
        if (colony == null) {
            Optional<String> colonyName = cleanName(colonyNameRaw);
            if (colonyName.isEmpty()) {
                player.sendSystemMessage(Component.translatable("concord.found.bad_name", ConcordConfig.MAX_NAME_LENGTH.get()));
                return;
            }
            colony = data.createColony(player.getUUID(), colonyName.get());
            DebugLog.log(level.getServer(), "colony", "Created " + colony.name() + " for " + player.getName().getString());
        }

        Settlement s = data.addSettlement(colony, settlementName.get(), dimensionId(level), hall,
                level.getGameTime(), startingClaim(hall));
        // The working space starts as the whole room; the marking tool can shrink it later.
        RoomScanner.Result room = RoomCheck.around(level, hall, ConcordConfig.MAX_ROOM_VOLUME.get());
        data.setMarks(dimensionId(level), hall, Marking.defaultWorking(level, hall, RoomCheck.space(level, room)));
        DebugLog.log(level.getServer(), "settlement", "Founded " + s.name() + (s.capital() ? " (capital)" : "") + " at "
                + hall.toShortString() + ": " + s.chunkCount() + " chunks, room " + room.volume() + " cells, "
                + data.marks(dimensionId(level), hall).size() + " working box(es)");
        ChunkLoading.claim(level.getServer(), s);
        if (s.capital()) {
            Villagers.spawnStarting(level, s, room.cells(), ConcordConfig.STARTING_VILLAGERS.get());
        } else {
            Villagers.relocate(level.getServer(), data, settlers, s);
        }
        player.sendSystemMessage(Component.translatable(
                s.capital() ? "concord.found.capital" : "concord.found.settlement",
                s.name(), colony.name(), s.chunkCount()));
    }

    /** One chunk more or fewer for a settlement, kept loaded or let go with it: false if it can't be (ConcordData.claim, unclaim). */
    public static boolean claim(ServerLevel level, Settlement s, long chunk, boolean add) {
        ConcordData data = ConcordData.get(level.getServer());
        if (!add) ChunkLoading.release(level.getServer(), s);
        boolean done = add ? data.claim(s, chunk) : data.unclaim(s, chunk);
        ChunkLoading.claim(level.getServer(), s);
        Claims.changed(s);
        if (done) dev.concord.block.Grates.changed(level); // a grate ends at a claim's edge
        return done;
    }

    /** Called whenever a Town Hall block disappears. Disbands its settlement and tells the owner. */
    /**
     * Called whenever a Town Hall block disappears some other way than disbanding (commands,
     * world edits): its settlement goes with it, by the same rules as disbanding.
     */
    public static void onTownHallGone(ServerLevel level, BlockPos hall) {
        ConcordData data = ConcordData.get(level.getServer());
        data.settlementAtHall(dimensionId(level), hall).ifPresent(s -> disband(level.getServer(), s, List.of()));
    }

    /**
     * Disbands a settlement: its claims are freed, its villagers leave and its Town Hall stops
     * being founded (it can then be broken). Disbanding the capital frees the whole colony;
     * the capital is never handed on.
     */
    public static void disband(net.minecraft.server.MinecraftServer server, Settlement s, List<dev.concord.network.Allocation> moves) {
        ConcordData data = ConcordData.get(server);
        Optional<Colony> colony = data.colony(s.colonyId());
        UUID owner = colony.map(Colony::owner).orElse(null);
        List<Settlement> going = s.capital() && colony.isPresent() ? List.copyOf(data.settlementsOf(colony.get())) : List.of(s);
        int moved = 0;
        if (!s.capital()) {
            // Longest-serving villagers move first; anyone not sent somewhere is forgotten.
            List<VillagerRecord> leaving = new java.util.ArrayList<>(data.villagersOf(s));
            for (dev.concord.network.Allocation m : moves) {
                Optional<Settlement> to = data.settlement(m.settlement());
                if (to.isEmpty() || to.get() == s || !to.get().colonyId().equals(s.colonyId())) continue;
                int n = Math.min(Math.max(0, m.count()), leaving.size());
                List<VillagerRecord> group = new java.util.ArrayList<>(leaving.subList(0, n));
                leaving.subList(0, n).clear();
                Villagers.relocate(server, data, group, to.get());
                moved += n;
            }
        }
        for (Settlement each : going) {
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.ResourceLocation.parse(each.dimension())));
            if (level != null) Villagers.removeBodies(level, data, each);
            DebugLog.log(server, "settlement", "Disbanded " + each.name() + " (" + data.villagersOf(each).size() + " villager(s))");
            data.forgetStructure(each.dimension(), each.townHall()); // its name, links and rules go with its marks
            ChunkLoading.release(server, each);
            data.removeSettlement(each);
        }
        ServerPlayer online = owner == null ? null : server.getPlayerList().getPlayer(owner);
        if (online != null) {
            online.sendSystemMessage(going.size() > 1 || s.capital()
                    ? Component.translatable("concord.disbanded_colony", colony.map(Colony::name).orElse("?"), going.size())
                    : Component.translatable("concord.disbanded_moved", s.name(), moved));
        }
    }

    /** Founded Town Halls can't be broken by hand; they're disbanded from the admin menu. */
    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent.class, e -> {
            if (e.getState().getBlock() instanceof dev.concord.block.TownHallBlock
                    && e.getLevel() instanceof ServerLevel level
                    && ConcordData.get(level.getServer()).settlementAtHall(dimensionId(level), e.getPos()).isPresent()) {
                e.setCanceled(true);
                e.getPlayer().displayClientMessage(Component.translatable("concord.townhall.locked", net.minecraft.network.chat.Component.keybind("key.concord.admin")), true);
            }
        });
        // Explosions skip founded Town Halls too.
        bus.addListener(net.neoforged.neoforge.event.level.ExplosionEvent.Detonate.class, e -> {
            if (!(e.getLevel() instanceof ServerLevel level)) return;
            ConcordData data = ConcordData.get(level.getServer());
            e.getAffectedBlocks().removeIf(p -> level.getBlockState(p).getBlock() instanceof dev.concord.block.TownHallBlock
                    && data.settlementAtHall(dimensionId(level), p).isPresent());
        });
    }

    /** Whether this player may change blocks inside this settlement. */
    public static boolean canBuild(ServerPlayer player, ConcordData data, Settlement s) {
        if (player.hasPermissions(2)) {
            return true;
        }
        return data.colony(s.colonyId()).map(c -> c.owner().equals(player.getUUID())).orElse(true);
    }
}
