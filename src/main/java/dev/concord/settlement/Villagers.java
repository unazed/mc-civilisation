package dev.concord.settlement;

import dev.concord.debug.DebugLog;
import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.entity.ConcordVillager;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import dev.concord.room.StandSpot;
import dev.concord.sim.Loyalty;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Villagers: starting population, deaths, housing and the loyalty they feel. */
public final class Villagers {
    private static final String[] NAMES = {
            "Ada", "Alder", "Bram", "Cass", "Corin", "Dara", "Edda", "Emrys", "Fenna", "Garrick",
            "Hale", "Ines", "Ivo", "Jory", "Kestrel", "Lark", "Linnea", "Maren", "Milo", "Nell",
            "Orrin", "Perrin", "Quill", "Rhea", "Roan", "Sabine", "Silas", "Tamsin", "Teo", "Ula",
            "Vesna", "Wren", "Yara", "Zeno", "Briar", "Calla", "Dunstan", "Elio", "Hollis", "Mira"};

    private Villagers() {
    }

    public static String randomName(ServerLevel level) {
        return NAMES[level.random.nextInt(NAMES.length)];
    }

    /** The founding villagers, standing beside the Town Hall. */
    public static void spawnStarting(ServerLevel level, Settlement s, Set<Long> room, int count) {
        ConcordData data = ConcordData.get(level.getServer());
        BlockPos hall = s.townHall();
        Optional<Long> spot = StandSpot.nearest(room, hall.getX(), hall.getY(), hall.getZ());
        for (int i = 0; i < count; i++) {
            VillagerRecord v = data.addVillager(s, randomName(level), level.getGameTime(), level.random.nextDouble(),
                    level.random.nextDouble());
            DebugLog.log(level.getServer(), "villager", v.name() + " joined " + s.name() + (spot.isPresent() ? "" : " (no spot to stand: simulated)"));
            if (spot.isPresent() && i < ConcordConfig.PHYSICAL_CAP.get()) {
                long p = spot.get();
                spawnBody(level, data, s, v, RoomScanner.unpackX(p) + 0.5, RoomScanner.unpackY(p), RoomScanner.unpackZ(p) + 0.5);
            }
        }
    }

    private static void spawnBody(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, double x, double y, double z) {
        ConcordVillager body = ConcordRegistry.VILLAGER.get().create(level);
        if (body == null) return;
        body.moveTo(x, y, z, level.random.nextFloat() * 360f, 0f);
        body.bind(v, s);
        body.carry(data.takeHands(v.id())); // what they carried without a body, they now carry with it
        Unseen.forget(v.id());
        level.addFreshEntity(body);
        data.setVillagerEntity(v, body.getUUID());
    }

    /**
     * Moves villagers to a newly founded settlement: their old bodies go (if loaded; an unloaded one
     * removes itself later) and new ones appear beside the new Town Hall. They keep their meal
     * history; tenure starts again.
     */
    public static void relocate(net.minecraft.server.MinecraftServer server, ConcordData data, List<VillagerRecord> settlers, Settlement to) {
        ServerLevel level = levelOf(server, to.dimension());
        Optional<Long> spot = level == null ? Optional.empty() : standSpot(level, to);
        for (VillagerRecord v : settlers) {
            String from = data.settlement(v.settlementId()).map(Settlement::name).orElse("?");
            data.settlement(v.settlementId()).ifPresent(old -> {
                ServerLevel oldLevel = levelOf(server, old.dimension());
                if (oldLevel != null && v.entity() != null) {
                    Entity e = oldLevel.getEntity(v.entity());
                    if (e != null) e.discard();
                }
            });
            data.setVillagerEntity(v, null);
            data.moveVillager(v, to, server.overworld().getGameTime());
            if (level != null && spot.isPresent() && embodied(data, to) < ConcordConfig.PHYSICAL_CAP.get()) {
                long p = spot.get();
                spawnBody(level, data, to, v, RoomScanner.unpackX(p) + 0.5, RoomScanner.unpackY(p), RoomScanner.unpackZ(p) + 0.5);
            }
            DebugLog.log(server, "villager", v.name() + " moved from " + from + " to " + to.name());
        }
    }

    public static ServerLevel levelOf(net.minecraft.server.MinecraftServer server, String dimension) {
        return server.getLevel(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.ResourceLocation.parse(dimension)));
    }

    /** Where a villager can stand beside a settlement's Town Hall, if it's loaded and its room works. */
    /** Somewhere to stand in the Town Hall's working space (its room if that has none), for reach checks. */
    public static Optional<Long> hallSpot(ServerLevel level, ConcordData data, Settlement s) {
        if (!level.isLoaded(s.townHall())) return Optional.empty();
        RoomScanner.Result room = RoomCheck.around(level, s.townHall(), ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) return Optional.empty();
        BlockPos hall = s.townHall();
        java.util.Set<Long> working = dev.concord.room.RoomBoxes.clip(room.cells(), data.marks(SettlementService.dimensionId(level), hall));
        Optional<Long> spot = StandSpot.nearest(working, hall.getX(), hall.getY(), hall.getZ());
        return spot.isPresent() ? spot : StandSpot.nearest(room.cells(), hall.getX(), hall.getY(), hall.getZ());
    }

    private static Optional<Long> standSpot(ServerLevel level, Settlement s) {
        if (!level.isLoaded(s.townHall())) return Optional.empty();
        RoomScanner.Result room = RoomCheck.around(level, s.townHall(), ConcordConfig.MAX_ROOM_VOLUME.get());
        BlockPos hall = s.townHall();
        return room.ok() ? StandSpot.nearest(room.cells(), hall.getX(), hall.getY(), hall.getZ()) : Optional.empty();
    }

    /**
     * Gives bodies to villagers that should have one but don't (they moved to a settlement that
     * wasn't loaded, or theirs was lost), up to the physical cap. Called periodically for loaded settlements.
     */
    public static void embodyMissing(ServerLevel level, ConcordData data, Settlement s) {
        int bodies = embodied(data, s);
        if (bodies >= ConcordConfig.PHYSICAL_CAP.get()) return;
        List<VillagerRecord> missing = new java.util.ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.entity() == null) missing.add(v);
        }
        if (missing.isEmpty()) return;
        Optional<Long> spot = standSpot(level, s);
        if (spot.isEmpty()) return;
        long p = spot.get();
        for (VillagerRecord v : missing) {
            if (bodies++ >= ConcordConfig.PHYSICAL_CAP.get()) break;
            spawnBody(level, data, s, v, RoomScanner.unpackX(p) + 0.5, RoomScanner.unpackY(p), RoomScanner.unpackZ(p) + 0.5);
        }
    }

    private static int embodied(ConcordData data, Settlement s) {
        int n = 0;
        for (VillagerRecord v : data.villagersOf(s)) if (v.entity() != null) n++;
        return n;
    }

    /** Removes a settlement's villager bodies (when it's disbanded). Records go with the settlement. */
    public static void removeBodies(ServerLevel level, ConcordData data, Settlement s) {
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.entity() == null) continue;
            Entity e = level.getEntity(v.entity());
            if (e != null) e.discard();
        }
    }

    public static void onDeath(ServerLevel level, UUID recordId, ConcordVillager body, DamageSource source) {
        ConcordData data = ConcordData.get(level.getServer());
        data.villager(recordId).ifPresent(v -> {
            data.removeVillager(recordId);
            DebugLog.log(level.getServer(), "villager", v.name() + " died: " + source.getLocalizedDeathMessage(body).getString());
            data.settlement(v.settlementId()).ifPresent(s -> tellOwner(level, data, s,
                    Component.translatable("concord.villager.died", s.name(), source.getLocalizedDeathMessage(body))
                            .withStyle(ChatFormatting.RED)));
        });
    }

    public static void tellOwner(ServerLevel level, ConcordData data, Settlement s, Component message) {
        data.colony(s.colonyId()).map(Colony::owner).map(level.getServer().getPlayerList()::getPlayer)
                .ifPresent(p -> p.sendSystemMessage(message));
    }

    public static Component statusLine(ServerLevel level, ConcordData data, VillagerRecord v) {
        Optional<Settlement> s = data.settlement(v.settlementId());
        if (s.isEmpty()) return Component.literal(v.name());
        double housing = Homes.compute(level, data, s.get()).housing(v.id());
        double food = Loyalty.foodFactor(v.meals());
        double score = Loyalty.score(food, housing, Economy.payFactor(level.getServer(), v), Productivity.work(data, v));
        return Component.translatable("concord.villager.status", v.name(), s.get().name(), Math.round(score),
                Component.translatable("concord.loyalty." + Loyalty.band(score).name().toLowerCase()),
                Math.round(food * 100),
                Component.translatable(housing >= 1 ? "concord.villager.housed" : housing > 0 ? "concord.villager.makeshift" : "concord.villager.unhoused"))
                .withStyle(ChatFormatting.WHITE)
                .append(Component.translatable(Shifts.employed(data, v) ? "concord.villager.employed" : "concord.villager.unemployed"))
                .append(Stranded.state(v.id()).map(st -> Component.translatable("concord.villager.stranded",
                        Math.max(1, Math.round(Stranded.ticksLeft(st, level.getGameTime()) / 1200.0))).withStyle(ChatFormatting.GOLD))
                        .orElse(Component.empty()));
    }
}
