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
 * every 100 ticks (TickSchedule.RESEARCH).
 */
public final class Research {
    /** How many ticks a pass counts for: as often as TickSchedule runs it. */
    private static final int PASS = dev.concord.TickSchedule.RESEARCH_TICKS;

    private Research() {
    }

    // ---- desks ----

    /** Study Desks a settlement can staff: in its libraries' working spaces, with somewhere to stand. */
    public static List<BlockPos> desks(ServerLevel level, ConcordData data, Settlement s) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos lib : Library.of(level, data, s)) {
            Library.Contents c = Library.contents(level, lib);
            for (BlockPos d : c.desks()) if (stand(level, c, d) != null) out.add(d);
        }
        out.sort(java.util.Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** Beside the desk, in its library's working space, never on it. */
    public static Access.Destination deskDestination(ServerLevel level, ConcordData data, Settlement s, BlockPos desk) {
        Optional<BlockPos> lib = Library.ofDesk(level, data, desk);
        return lib.isEmpty() ? null : stand(level, Library.contents(level, lib.get()), desk);
    }

    private static Access.Destination stand(ServerLevel level, Library.Contents c, BlockPos desk) {
        Access.Destination d = Access.destination(level, desk, List.of(desk), c.working());
        if (d == null) return null;
        List<BlockPos> beside = d.spots().stream().filter(p -> !p.equals(desk.above())).toList();
        return beside.isEmpty() ? null : new Access.Destination(d.key(), d.blocks(), beside);
    }

    public static boolean isDesk(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof StudyDeskBlock;
    }

    /** A scholar's points per day at a desk. */
    public static double deskRate(VillagerRecord v) {
        return ConcordConfig.RESEARCH_DESK.get() * Techs.skill(v.worked(dev.concord.sim.Professions.SCHOLAR.work().id())).multiplier * Productivity.multiplier(v);
    }

    /** Right-clicking a desk: who works it, their skill, and their rate. */
    public static Component deskStatus(ServerLevel level, ConcordData data, BlockPos desk) {
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(desk));
        if (s.isEmpty() || Library.ofDesk(level, data, desk).isEmpty()) return Component.translatable("concord.desk.outside_library");
        if (deskDestination(level, data, s.get(), desk) == null) return Component.translatable("concord.desk.no_stand");
        for (VillagerRecord v : data.villagersOf(s.get())) {
            if (Shifts.placesOf(data, v).contains(desk)) {
                Techs.Skill skill = Techs.skill(v.worked(dev.concord.sim.Professions.SCHOLAR.work().id()));
                return Component.translatable("concord.desk.status", v.name(),
                        Component.translatable("concord.skill." + skill.name().toLowerCase()), Math.round(deskRate(v) * Library.factor(level, desk)));
            }
        }
        return Component.translatable("concord.desk.unstaffed");
    }

    // ---- the tick ----

    /** Research's pass (TickSchedule.RESEARCH, for the overworld). */
    public static void tick(MinecraftServer server) {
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
                    double rate = deskRate(v) * Library.factor(level, w) * Walking.workShare(level, data, s, v, w); // walking to the Hall eats into study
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
        List<Settlement> owners = new ArrayList<>(); // each stockpile's settlement, in step
        for (Settlement s : data.settlementsOf(c)) {
            ServerLevel level = Villagers.levelOf(server, s.dimension());
            if (level == null || !level.isLoaded(s.townHall())) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, s.townHall())) {
                stockpiles.add(sp);
                owners.add(s);
            }
        }
        for (Techs.Sample sm : tech.samples()) {
            if (count(stockpiles, sm) < sm.count()) return false;
        }
        for (Techs.Sample sm : tech.samples()) {
            int left = sm.count();
            ItemStack item = stack(sm);
            for (int i = 0; i < stockpiles.size() && left > 0; i++) {
                ItemStack took = stockpiles.get(i).extract(item, left);
                left -= took.getCount();
                // Told to the stock, as every other taker does: it read stale until the next count, and the samples were no one's use.
                Economy.drew(server, owners.get(i), took, took.getCount(), dev.concord.data.EconomyData.USE);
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
        announce(server, c, tech); // an open admin menu shows it at its next refresh; pushing a snapshot would open one
        return true;
    }

    /** Takes a tech back (the debug command). Techs needing it stay researched. False if it wasn't. */
    public static boolean revoke(MinecraftServer server, Colony c, Techs.Tech tech) {
        ConcordData data = ConcordData.get(server);
        if (!c.research().isDone(tech.id())) return false;
        data.revokeResearch(c, tech.id());
        DebugLog.log(server, "research", c.name() + " lost " + tech.id());
        return true;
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
                    if (desks.contains(w)) d += deskRate(v) * Library.factor(level, w) * Shifts.hoursAt(level, data, v, w) / day;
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
                    scholars.add(v.name() + "|" + Techs.skill(v.worked(dev.concord.sim.Professions.SCHOLAR.work().id())).name().toLowerCase() + "|"
                            + Math.round(deskRate(v) * Library.factor(level, w) * Shifts.hoursAt(level, data, v, w) / day) + "|" + Productivity.multiplier(v));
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
