package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.StudyDeskBlock;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.ResearchState;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.sim.Techs;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Colony research: points from a base rate plus worked Study Desks (by day, times the scholar's
 * skill), split between available techs by share, sped up by samples where switched on. Runs
 * every 100 ticks.
 */
public final class Research {
    private static final int PASS = 100;

    private Research() {
    }

    // ---- desks ----

    /**
     * Study Desks a settlement can staff: anywhere in its claim (found through the desk's point of
     * interest, so nothing has to be scanned) outside every working space, with somewhere to stand.
     */
    public static List<BlockPos> desks(ServerLevel level, ConcordData data, Settlement s) {
        List<BlockPos> out = new ArrayList<>();
        if (!s.dimension().equals(SettlementService.dimensionId(level))) return out;
        net.minecraft.world.entity.ai.village.poi.PoiManager poi = level.getPoiManager();
        for (long c : s.chunks()) {
            net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(c);
            if (!level.hasChunk(cp.x, cp.z)) continue;
            poi.getInChunk(h -> h.is(dev.concord.ConcordRegistry.DESK_POI.getKey()), cp,
                            net.minecraft.world.entity.ai.village.poi.PoiManager.Occupancy.ANY)
                    .map(net.minecraft.world.entity.ai.village.poi.PoiRecord::getPos)
                    .filter(pos -> isDesk(level, pos) && Accessories.areaAt(level, data, pos).isEmpty()
                            && deskDestination(level, data, s, pos) != null)
                    .forEach(pos -> out.add(pos.immutable()));
        }
        out.sort(java.util.Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** Beside the desk, never on it. */
    public static Access.Destination deskDestination(ServerLevel level, ConcordData data, Settlement s, BlockPos desk) {
        Set<Long> near = new java.util.HashSet<>();
        for (BlockPos p : BlockPos.betweenClosed(desk.offset(-2, -2, -2), desk.offset(2, 2, 2))) {
            near.add(dev.concord.room.RoomScanner.pack(p.getX(), p.getY(), p.getZ()));
        }
        Access.Destination d = Access.destination(level, desk, List.of(desk), near);
        if (d == null) return null;
        List<BlockPos> beside = d.spots().stream().filter(c -> !c.equals(desk.above())).toList();
        return beside.isEmpty() ? null : new Access.Destination(d.key(), d.blocks(), beside);
    }

    public static boolean isDesk(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof StudyDeskBlock;
    }

    /** A scholar's points per day at a desk. */
    public static double deskRate(VillagerRecord v) {
        return ConcordConfig.RESEARCH_DESK.get() * Techs.skill(v.worked(dev.concord.sim.Professions.SCHOLAR.id())).multiplier * Productivity.multiplier(v);
    }

    /** Right-clicking a desk: who works it, their skill, and their rate. */
    public static Component deskStatus(ServerLevel level, ConcordData data, BlockPos desk) {
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(desk));
        if (s.isEmpty()) return Component.translatable("concord.desk.outside_claim");
        Optional<BlockPos> area = Accessories.areaAt(level, data, desk);
        if (area.isPresent()) {
            return Component.translatable("concord.accessory.wrong_area", Component.translatable("block.concord.study_desk"),
                    level.getBlockState(area.get()).getBlock().getName());
        }
        if (deskDestination(level, data, s.get(), desk) == null) return Component.translatable("concord.desk.no_stand");
        for (VillagerRecord v : data.villagersOf(s.get())) {
            if (Shifts.placesOf(data, v).contains(desk)) {
                Techs.Skill skill = Techs.skill(v.worked(dev.concord.sim.Professions.SCHOLAR.id()));
                return Component.translatable("concord.desk.status", v.name(),
                        Component.translatable("concord.skill." + skill.name().toLowerCase()), Math.round(deskRate(v)));
            }
        }
        return Component.translatable("concord.desk.unstaffed");
    }

    // ---- the tick ----

    /** Called every tick for the overworld; does a pass every 100 ticks. */
    public static void tick(MinecraftServer server, long gameTime) {
        if (gameTime % PASS != 0) return;
        ConcordData data = ConcordData.get(server);
        for (Colony c : List.copyOf(data.allColonies())) {
            double points = ConcordConfig.RESEARCH_BASE.get() * PASS / 24000.0;
            double day = ConcordConfig.FATIGUE_BASELINE.get() * 1000; // a desk's daily rate is for a standard day's ticks
            for (Settlement s : data.settlementsOf(c)) {
                ServerLevel level = Villagers.levelOf(server, s.dimension());
                // A Town Hall that isn't loaded stands still, like its meals.
                if (level == null || !level.isLoaded(s.townHall())) continue;
                Set<BlockPos> desks = Set.copyOf(desks(level, data, s));
                Map<BlockPos, Double> best = new java.util.HashMap<>(); // a desk seats one: the best scholar on it counts
                for (VillagerRecord v : data.villagersOf(s)) {
                    BlockPos w = Shifts.workingAt(level, v);
                    if (w == null || !desks.contains(w)) continue;
                    double rate = deskRate(v) * Walking.workShare(level, data, s, v, w); // walking to the Hall eats into study
                    best.merge(w, rate, Math::max);
                    Productivity.worked(level, data, v, dev.concord.sim.Professions.SCHOLAR, PASS);
                    Economy.studied(server, s, v, PASS, rate * PASS / day);
                }
                for (double rate : best.values()) points += rate * PASS / day;
            }
            spend(server, data, c, points);
            decipher(server, data, c, points);
        }
    }

    /**
     * Reading the minerals the colony has come across: paid for beside the techs, not out of them,
     * and out of the points waiting unspent, as fast as points are being made.
     */
    private static void decipher(MinecraftServer server, ConcordData data, Colony c, double points) {
        boolean reading = c.research().minerals().values().stream().anyMatch(v -> v < dev.concord.sim.mining.Lore.COST);
        if (!reading) return;
        double waiting = Math.min(c.research().pool(), points);
        if (waiting > 0) data.setResearchPool(c, c.research().pool() - waiting);
        List<String> read = data.studyMinerals(c, points * dev.concord.sim.mining.Lore.SHARE + waiting);
        Mines.sendLore(server, c); // names come a letter at a time: keep the owner's screens up to date
        for (String mineral : read) {
            net.minecraft.world.item.Item item = Mines.item(mineral);
            String name = item == null ? mineral : item.getDescription().getString();
            data.log(c, "deciphered", name);
            DebugLog.log(server, "research", c.name() + " can read " + mineral);
            ServerPlayer owner = server.getPlayerList().getPlayer(c.owner());
            if (owner != null) owner.sendSystemMessage(Component.translatable("concord.research.deciphered", name).withStyle(ChatFormatting.GREEN));
        }
    }

    private static void spend(MinecraftServer server, ConcordData data, Colony c, double points) {
        ResearchState r = c.research();
        List<String> open = Techs.available(r.done()).stream().map(Techs.Tech::id).toList();
        double total = points + r.pool();
        Map<String, Double> split = Techs.split(total, open, r.shares());
        if (split.isEmpty()) {
            data.setResearchPool(c, total);
            return;
        }
        double overflow = 0;
        for (Map.Entry<String, Double> e : split.entrySet()) {
            Techs.Tech tech = Techs.get(e.getKey()).orElseThrow();
            double pts = e.getValue();
            if (r.usesSamples(tech.id()) && !r.samplesTaken(tech.id()) && takeSamples(server, data, c, tech)) {
                data.markSamplesTaken(c, tech.id());
                DebugLog.log(server, "research", c.name() + " took samples for " + tech.id());
            }
            if (r.samplesTaken(tech.id())) pts *= ConcordConfig.SAMPLE_BOOST.get();
            data.addResearch(c, tech.id(), pts);
            if (r.progress(tech.id()) >= tech.cost()) {
                overflow += r.progress(tech.id()) - tech.cost();
                data.finishResearch(c, tech.id());
                announce(server, c, tech);
            }
        }
        data.setResearchPool(c, overflow);
    }

    /** Takes a tech's samples from the colony's stockpiles, all or nothing. */
    private static boolean takeSamples(MinecraftServer server, ConcordData data, Colony c, Techs.Tech tech) {
        List<Stockpile> stockpiles = new ArrayList<>();
        for (Settlement s : data.settlementsOf(c)) {
            ServerLevel level = Villagers.levelOf(server, s.dimension());
            if (level != null && level.isLoaded(s.townHall())) stockpiles.addAll(Logistics.sources(level, data, s, s.townHall()));
        }
        for (Techs.Sample sm : tech.samples()) {
            if (count(stockpiles, sm) < sm.count()) return false;
        }
        for (Techs.Sample sm : tech.samples()) {
            int left = sm.count();
            ItemStack item = stack(sm);
            for (Stockpile sp : stockpiles) {
                if (left <= 0) break;
                left -= sp.extract(item, left).getCount();
            }
        }
        return true;
    }

    static ItemStack stack(Techs.Sample sm) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(sm.item())));
    }

    static long count(List<Stockpile> stockpiles, Techs.Sample sm) {
        ItemStack item = stack(sm);
        long n = 0;
        for (Stockpile sp : stockpiles) {
            for (var e : sp.view().entries()) {
                if (ItemStack.isSameItem(e.item(), item)) n += e.count();
            }
        }
        return n;
    }

    private static void announce(MinecraftServer server, Colony c, Techs.Tech tech) {
        DebugLog.log(server, "research", c.name() + " researched " + tech.id());
        ServerPlayer owner = server.getPlayerList().getPlayer(c.owner());
        if (owner == null) return;
        List<String> names = new ArrayList<>();
        for (String b : tech.unlocks()) {
            names.add(BuiltInRegistries.ITEM.get(ResourceLocation.parse(b)).getDescription().getString());
        }
        Component name = Component.translatable("concord.tech." + tech.id());
        owner.sendSystemMessage((names.isEmpty() ? Component.translatable("concord.research.done_plain", name)
                : Component.translatable("concord.research.done", name, String.join(", ", names))).withStyle(ChatFormatting.GREEN));
    }

    /** Marks a tech researched without points (the debug command). False if it already was. */
    public static boolean grant(MinecraftServer server, Colony c, Techs.Tech tech) {
        ConcordData data = ConcordData.get(server);
        if (c.research().isDone(tech.id())) return false;
        data.finishResearch(c, tech.id());
        announce(server, c, tech);
        refresh(server, c);
        return true;
    }

    /** Takes a tech back (the debug command). Techs needing it stay researched. False if it wasn't. */
    public static boolean revoke(MinecraftServer server, Colony c, Techs.Tech tech) {
        ConcordData data = ConcordData.get(server);
        if (!c.research().isDone(tech.id())) return false;
        data.revokeResearch(c, tech.id());
        DebugLog.log(server, "research", c.name() + " lost " + tech.id());
        refresh(server, c);
        return true;
    }

    private static void refresh(MinecraftServer server, Colony c) {
        ServerPlayer owner = server.getPlayerList().getPlayer(c.owner());
        if (owner != null) PacketDistributor.sendToPlayer(owner, AdminSnapshotPayload.forPlayer(owner));
    }

    // ---- the admin menu ----

    public static double pointsPerDay(MinecraftServer server, ConcordData data, Colony c) {
        double d = ConcordConfig.RESEARCH_BASE.get();
        for (Settlement s : data.settlementsOf(c)) {
            ServerLevel level = Villagers.levelOf(server, s.dimension());
            if (level == null || !level.isLoaded(s.townHall())) continue;
            Set<BlockPos> desks = Set.copyOf(desks(level, data, s));
            double day = ConcordConfig.FATIGUE_BASELINE.get();
            for (VillagerRecord v : data.villagersOf(s)) {
                for (BlockPos w : Shifts.placesOf(data, v)) {
                    if (desks.contains(w)) d += deskRate(v) * Shifts.hoursAt(level, data, v, w) / day;
                }
            }
        }
        return d;
    }

    public static AdminSnapshotPayload.ResearchView view(MinecraftServer server, ConcordData data, Colony c) {
        ResearchState r = c.research();
        List<Stockpile> stockpiles = new ArrayList<>();
        int desks = 0;
        List<String> scholars = new ArrayList<>();
        for (Settlement s : data.settlementsOf(c)) {
            ServerLevel level = Villagers.levelOf(server, s.dimension());
            if (level == null || !level.isLoaded(s.townHall())) continue;
            stockpiles.addAll(Logistics.sources(level, data, s, s.townHall()));
            Set<BlockPos> ds = Set.copyOf(desks(level, data, s));
            desks += ds.size();
            double day = ConcordConfig.FATIGUE_BASELINE.get();
            for (VillagerRecord v : data.villagersOf(s)) {
                for (BlockPos w : Shifts.placesOf(data, v)) {
                    if (!ds.contains(w)) continue;
                    scholars.add(v.name() + "|" + Techs.skill(v.worked(dev.concord.sim.Professions.SCHOLAR.id())).name().toLowerCase() + "|"
                            + Math.round(deskRate(v) * Shifts.hoursAt(level, data, v, w) / day) + "|" + Productivity.multiplier(v));
                    break;
                }
            }
        }
        Set<String> done = r.done();
        double perDay = pointsPerDay(server, data, c);
        List<String> open = Techs.available(done).stream().map(Techs.Tech::id).toList();
        Map<String, Double> daily = Techs.split(perDay, open, r.shares());
        List<AdminSnapshotPayload.TechView> techs = new ArrayList<>();
        for (Techs.Tech t : Techs.ALL) {
            if (t.manual() && !done.contains(t.id())) continue;
            int state = done.contains(t.id()) ? 0 : done.containsAll(t.requires()) ? 1 : 2;
            List<String> parts = new ArrayList<>();
            boolean have = true;
            for (Techs.Sample sm : t.samples()) {
                parts.add(sm.count() + " " + stack(sm).getHoverName().getString());
                if (state == 1 && count(stockpiles, sm) < sm.count()) have = false;
            }
            techs.add(new AdminSnapshotPayload.TechView(t.id(), state, String.join(",", t.requires()),
                    new AdminSnapshotPayload.Progress(r.progress(t.id()), t.cost(), r.share(t.id()),
                            daily.getOrDefault(t.id(), 0.0) * (r.samplesTaken(t.id()) ? ConcordConfig.SAMPLE_BOOST.get() : 1)),
                    new AdminSnapshotPayload.Samples(r.usesSamples(t.id()), r.samplesTaken(t.id()), String.join(", ", parts), have)));
        }
        List<AdminSnapshotPayload.MineralView> minerals = new ArrayList<>();
        if (done.contains(Techs.MINING.id())) {
            for (String m : Mines.all()) {
                Double at = r.minerals().get(m);
                minerals.add(new AdminSnapshotPayload.MineralView(m, at == null ? -1 : at, Mines.familiesOf(m)));
            }
        }
        return new AdminSnapshotPayload.ResearchView(techs, perDay, r.pool(),
                new AdminSnapshotPayload.Sources(desks, ConcordConfig.RESEARCH_BASE.get(), scholars), minerals);
    }

    /** A change from the research tab: "more", "less" (share) or "samples" (toggle). */
    public static void act(ServerPlayer player, String tech, String action) {
        ConcordData data = ConcordData.get(player.server);
        Optional<Colony> c = data.colonyOf(player.getUUID());
        if (c.isEmpty() || Techs.get(tech).isEmpty() || Techs.get(tech).get().manual()
                || c.get().research().isDone(tech)) return;
        ResearchState r = c.get().research();
        switch (action) {
            case "more" -> data.setResearchShare(c.get(), tech, Math.min(10, r.share(tech) + 1));
            case "less" -> data.setResearchShare(c.get(), tech, Math.max(0, r.share(tech) - 1));
            case "samples" -> data.setUseSamples(c.get(), tech, !r.usesSamples(tech));
            default -> {
                return;
            }
        }
        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
    }
}
