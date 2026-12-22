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
    private static final String[] SURNAMES = {
            "Ashby", "Barrow", "Bellwether", "Brook", "Carder", "Cobb", "Cooper", "Dunmore", "Fairweather", "Fallow",
            "Fenwick", "Fletcher", "Furrow", "Glover", "Hallett", "Harrow", "Hawthorne", "Holt", "Kettle", "Linden",
            "Marsh", "Mercer", "Miller", "Moss", "Oakes", "Pennick", "Quarry", "Reed", "Rook", "Sallow",
            "Sedge", "Shaw", "Stone", "Tanner", "Thatcher", "Thorne", "Tilly", "Underhill", "Wheeler", "Yarrow"};

    private Villagers() {
    }

    /** A first name and a surname, both at random (a founder, or anyone arriving). */
    public static String randomName(ServerLevel level) {
        return childName(level, SURNAMES[level.random.nextInt(SURNAMES.length)]);
    }

    /** A first name at random, with this surname. */
    public static String childName(ServerLevel level, String surname) {
        String first = NAMES[level.random.nextInt(NAMES.length)];
        return surname.isEmpty() ? first : first + " " + surname;
    }

    /** A name's surname: its last word, or "" for a single name. */
    public static String surname(String name) {
        int space = name.trim().lastIndexOf(' ');
        return space < 0 ? "" : name.trim().substring(space + 1);
    }

    /** A surname for someone who has none (from before surnames): picked by their id, so it's the same every time. */
    public static String surnameFor(UUID id) {
        return SURNAMES[Math.floorMod(id.hashCode(), SURNAMES.length)];
    }

    /** The founding villagers, standing beside the Town Hall. */
    public static void spawnStarting(ServerLevel level, Settlement s, Set<Long> room, int count) {
        ConcordData data = ConcordData.get(level.getServer());
        BlockPos hall = s.townHall();
        Optional<Long> spot = StandSpot.nearest(room, hall.getX(), hall.getY(), hall.getZ());
        for (int i = 0; i < count; i++) {
            VillagerRecord v = data.addVillager(s, randomName(level), level.getGameTime(), level.random.nextDouble(),
                    level.random.nextDouble());
            data.log(s, "joined", v.name(), s.name());
            DebugLog.log(level.getServer(), "villager", v.name() + " joined " + s.name() + (spot.isPresent() ? "" : " (no spot to stand: simulated)"));
            if (spot.isPresent() && i < ConcordConfig.PHYSICAL_CAP.get()) {
                long p = spot.get();
                spawnBody(level, data, s, v, RoomScanner.unpackX(p) + 0.5, RoomScanner.unpackY(p), RoomScanner.unpackZ(p) + 0.5);
            }
        }
    }

    /**
     * So many more villagers at once, for trying things at size: records only, and the next pass
     * gives them bodies up to the cap. Not noted as events (they'd push everything else off the list).
     */
    public static void add(ServerLevel level, ConcordData data, Settlement s, int count) {
        for (int i = 0; i < count; i++) {
            data.addVillager(s, randomName(level), level.getGameTime(), level.random.nextDouble(), level.random.nextDouble());
        }
        DebugLog.log(level.getServer(), "villager", count + " villagers added to " + s.name());
    }

    private static void spawnBody(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, double x, double y, double z) {
        ConcordVillager body = ConcordRegistry.VILLAGER.get().create(level);
        if (body == null) return;
        body.moveTo(x, y, z, level.random.nextFloat() * 360f, 0f);
        body.bind(v, s);
        body.hold(data.takeHands(v.id())); // what they carried without a body, they now carry with it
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

    /**
     * Starts a colony's people over: every villager in every settlement goes (bodies and records),
     * and the capital gets the starting villagers again, as when it was founded. Returns how many
     * went, or -1 if the capital isn't loaded (then nothing changes).
     */
    public static int reset(net.minecraft.server.MinecraftServer server, ConcordData data, dev.concord.data.Colony colony) {
        Settlement capital = null;
        for (Settlement s : data.settlementsOf(colony)) if (s.capital()) capital = s;
        ServerLevel home = capital == null ? null : levelOf(server, capital.dimension());
        if (home == null || !home.isLoaded(capital.townHall())) return -1;
        int gone = 0;
        for (Settlement s : data.settlementsOf(colony)) {
            ServerLevel level = levelOf(server, s.dimension());
            for (VillagerRecord v : List.copyOf(data.villagersOf(s))) {
                if (level != null && v.entity() != null) {
                    Entity e = level.getEntity(v.entity());
                    if (e instanceof ConcordVillager c && c.isSleeping()) c.stopSleeping(); // or the bed stays marked occupied
                    if (e != null) e.discard();
                }
                Unseen.forget(v.id());
                data.removeVillager(v.id());
                gone++;
            }
        }
        RoomScanner.Result room = RoomCheck.around(home, capital.townHall(), ConcordConfig.MAX_ROOM_VOLUME.get());
        spawnStarting(home, capital, room.cells(), ConcordConfig.STARTING_VILLAGERS.get());
        DebugLog.log(server, "villager", colony.name() + ": villagers reset (" + gone + " gone, "
                + ConcordConfig.STARTING_VILLAGERS.get() + " start again)");
        return gone;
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
            Purses.inherit(level, v);
            data.removeVillager(recordId);
            DebugLog.log(level.getServer(), "villager", v.name() + " died: " + source.getLocalizedDeathMessage(body).getString());
            data.settlement(v.settlementId()).ifPresent(s -> tellOwner(level, data, s,
                    Component.translatable("concord.villager.died", s.name(), source.getLocalizedDeathMessage(body))
                            .withStyle(ChatFormatting.RED)));
        });
    }

    /** With deaths off, what would have killed a villager (/kill aside) only sends them back to their Town Hall, well again. False: it kills them. */
    public static boolean spared(ServerLevel level, UUID recordId, ConcordVillager body, DamageSource source) {
        ConcordData data = ConcordData.get(level.getServer());
        if (!data.deathsOff() || source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)) return false;
        VillagerRecord v = data.villager(recordId).orElse(null);
        Settlement s = v == null ? null : data.settlement(v.settlementId()).orElse(null);
        if (s == null) return false;
        net.minecraft.core.BlockPos to = Walking.hallSpot(level, data, s);
        if (to == null) to = s.townHall().above();
        if (body.isSleeping()) body.stopSleeping();
        body.setHealth(body.getMaxHealth());
        body.clearFire();
        body.removeAllEffects();
        body.setAirSupply(body.getMaxAirSupply());
        body.resetFallDistance();
        body.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        body.getNavigation().stop();
        body.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
        return true;
    }

    /** How long a villager picked out in the People list glows (ticks). */
    private static final int LOCATE_TICKS = 600;

    /**
     * A villager picked out in the People list: their body glows through walls for 30 s, or until
     * one of the mod's screens is opened again (show false). For those who may run the settlement.
     */
    public static void locate(net.minecraft.server.level.ServerPlayer player, java.util.UUID villager, boolean show) {
        ServerLevel level = player.serverLevel();
        ConcordData data = ConcordData.get(level.getServer());
        VillagerRecord v = data.villager(villager).orElse(null);
        Settlement s = v == null ? null : data.settlement(v.settlementId()).orElse(null);
        if (s == null || !SettlementService.canBuild(player, data, s) || v.entity() == null) return;
        if (level.getEntity(v.entity()) instanceof ConcordVillager body) {
            if (!show) {
                body.removeEffect(net.minecraft.world.effect.MobEffects.GLOWING);
                return;
            }
            body.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.GLOWING,
                    LOCATE_TICKS, 0, false, false));
        }
    }

    /** A villager dies of old age: the body goes (dropping what it carried), and so does the villager. */
    static void oldAge(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
        if (v.entity() != null && level.getEntity(v.entity()) instanceof ConcordVillager body) {
            if (body.isSleeping()) body.stopSleeping(); // or the bed stays marked occupied
            for (net.minecraft.world.item.ItemStack it : body.carried()) body.spawnAtLocation(it);
            body.dropCarried();
            body.discard();
        }
        Unseen.forget(v.id());
        Purses.inherit(level, v);
        data.removeVillager(v.id());
        data.log(s, "died", v.name(), s.name());
        double age = (level.getGameTime() - v.birthday()) / 24000.0;
        DebugLog.log(level.getServer(), "villager", v.name() + " died of old age in " + s.name() + " (" + Economy.fmt(age) + " d)");
        tellOwner(level, data, s, Component.translatable("concord.villager.old_age", v.name(), s.name()).withStyle(ChatFormatting.GRAY));
    }

    public static void tellOwner(ServerLevel level, ConcordData data, Settlement s, Component message) {
        data.colony(s.colonyId()).map(Colony::owner).map(level.getServer().getPlayerList()::getPlayer)
                .ifPresent(p -> p.sendSystemMessage(message));
    }

    /**
     * What a villager is doing right now, in a word (lang concord.status.*): "stranded", "asleep",
     * "working", then for one who isn't at work "idle" (no work: none at all, or none for
     * today's blocks), "day_off" (a day with no blocks) or "off_duty".
     */
    public static String doing(ServerLevel level, ConcordData data, VillagerRecord v) {
        if (Stranded.is(v.id())) return "stranded";
        if (Sleep.asleep(level, data, v)) return "asleep";
        if (Shifts.workingAt(level, v) != null) return "working";
        if (!Shifts.employed(data, v)) return "idle";
        if (Shifts.of(data, v).blocks().isEmpty()) return "day_off";
        // Blocks today but nowhere to work them (a job block and no job): no work, not a day off.
        return Shifts.placesToday(data, v).isEmpty() ? "idle" : "off_duty";
    }

    public static Component statusLine(ServerLevel level, ConcordData data, VillagerRecord v) {
        Optional<Settlement> s = data.settlement(v.settlementId());
        if (s.isEmpty()) return Component.literal(v.name());
        Homes.Bed bed = Homes.compute(level, data, s.get()).homes().get(v.id());
        double housing = bed == null ? 0 : bed.quality();
        Loyalty.Factors f = Productivity.loyalty(level.getServer(), data, v, housing);
        double food = f.food(), score = f.score();
        return Component.translatable("concord.villager.status", v.name(), s.get().name(), Math.round(score),
                Component.translatable("concord.loyalty." + Loyalty.band(score).name().toLowerCase()),
                Math.round(food * 100),
                Component.translatable(bed != null && bed.house() != null ? "concord.villager.housed" : bed != null ? "concord.villager.makeshift" : "concord.villager.unhoused"))
                .withStyle(ChatFormatting.WHITE)
                .append(Component.translatable(Shifts.employed(data, v) ? "concord.villager.employed" : "concord.villager.unemployed"))
                .append(Stranded.state(v.id()).map(st -> Component.translatable("concord.villager.stranded",
                        Math.max(1, Math.round(Stranded.ticksLeft(st, level.getGameTime()) / 1200.0))).withStyle(ChatFormatting.GOLD))
                        .orElse(Component.empty()));
    }
}
