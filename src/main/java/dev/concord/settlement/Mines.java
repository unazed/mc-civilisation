package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.sim.mining.Digging;
import dev.concord.sim.mining.Geology;
import dev.concord.sim.mining.Geology.Lode;
import dev.concord.sim.mining.Survey;
import dev.concord.world.DepositField;
import dev.concord.world.Family;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The ground in a running game: what a chunk holds ({@link Geology} over the deposit layer and
 * what's been taken), digging it, and what a colony knows of it. Nothing in the world changes:
 * a chunk's stock is a number.
 */
public final class Mines {
    private Mines() {
    }

    /** The chunk's minerals as they are now, most left first. */
    public static List<Lode> lodes(ServerLevel level, ChunkPos chunk) {
        DepositField field = Deposits.field(level);
        List<Geology.Seam> seams = new ArrayList<>();
        for (Family f : Deposits.families()) {
            double a = field.abundance(f, chunk.x, chunk.z);
            if (a > 0) seams.add(new Geology.Seam(f, a));
        }
        return Geology.lodes(seams, ConcordData.get(level.getServer()).taken(SettlementService.dimensionId(level), chunk.toLong()));
    }

    /**
     * Digs the chunk for the given miner-hours (skill and productivity already in them) and takes
     * what comes out off its stock.
     *
     * @param mix percent by mineral, as the chief set it; empty to take everything by what's there
     * @return units of each mineral, fractions and all
     */
    public static Map<String, Double> dig(ServerLevel level, ChunkPos chunk, Map<String, Integer> mix, double hours) {
        List<Lode> lodes = lodes(level, chunk);
        Map<String, Double> dug = Digging.dig(lodes, Digging.shares(mix, lodes), hours);
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        for (Lode l : lodes) {
            Double units = dug.get(l.mineral());
            if (units != null) data.setTaken(dim, chunk.toLong(), l.mineral(), l.less(units).taken());
        }
        return dug;
    }

    /**
     * Looks at the chunk for a colony: what it knows from now on, until it looks again. Its scholars
     * start reading any mineral there that's new to them.
     */
    public static Survey survey(ServerLevel level, Colony colony, ChunkPos chunk) {
        Survey s = Survey.of(level.getDayTime(), lodes(level, chunk));
        ConcordData data = ConcordData.get(level.getServer());
        data.setSurvey(colony, SettlementService.dimensionId(level), chunk.toLong(), s);
        data.beginMinerals(colony, s.abundance().keySet());
        sendLore(level.getServer(), colony);
        return s;
    }

    /** Tells the colony's owner, if they're on, how far it reads each mineral: names everywhere follow it. */
    public static void sendLore(net.minecraft.server.MinecraftServer server, Colony colony) {
        net.minecraft.server.level.ServerPlayer owner = server.getPlayerList().getPlayer(colony.owner());
        if (owner != null) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(owner,
                    new dev.concord.network.LorePayload(new java.util.HashMap<>(colony.research().minerals())));
        }
    }

    /** On joining, a player learns how far their colony reads each mineral. */
    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent.class, e -> {
            if (!(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)) return;
            ConcordData.get(p.server).colonyOf(p.getUUID()).ifPresent(c -> sendLore(p.server, c));
        });
    }

    public static Optional<Survey> known(ServerLevel level, Colony colony, ChunkPos chunk) {
        return ConcordData.get(level.getServer()).survey(colony, SettlementService.dimensionId(level), chunk.toLong());
    }

    /** A mineral's name as a colony can read it so far (null: nobody's, all of it in signs). */
    public static Component name(Colony colony, String mineral) {
        Item item = item(mineral);
        String name = item == null ? mineral : item.getDescription().getString();
        return dev.concord.Glyphs.name(name, colony == null ? -1 : dev.concord.sim.mining.Lore.fraction(colony.research().minerals(), mineral));
    }

    /** Every mineral the families have, in the creative tab's order, then any a data pack adds. */
    public static List<String> all() {
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (Family f : Deposits.families()) {
            seen.add(f.main());
            seen.addAll(f.companions().keySet());
        }
        List<String> out = new ArrayList<>();
        for (String id : dev.concord.ConcordRegistry.MINERAL_IDS) if (seen.remove("concord:" + id)) out.add("concord:" + id);
        out.addAll(seen);
        return out;
    }

    /** The families a mineral is found in, by id. */
    public static List<String> familiesOf(String mineral) {
        List<String> out = new ArrayList<>();
        for (Family f : Deposits.families()) if (f.main().equals(mineral) || f.companions().containsKey(mineral)) out.add(f.id());
        return out;
    }

    // ---- the structure ----

    /** A mineral's share of the work goes up and down in steps this big (percent). */
    public static final int STEP = 10;
    /** Blocks a shaft may hold and still be open: anything you can fall or climb through. */
    private static final int SHAFT = 1;

    public static boolean isMine(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return dev.concord.structure.StructureKinds.at(level, pos) == dev.concord.structure.StructureKinds.MINE;
    }

    /** A settlement's mines, in a set order. */
    public static List<net.minecraft.core.BlockPos> minesOf(ServerLevel level, ConcordData data, dev.concord.data.Settlement s) {
        return Structures.of(level, data, s, dev.concord.structure.StructureKinds.MINE);
    }

    /** The mine a villager is working now, else the first they're down for, or null. */
    public static net.minecraft.core.BlockPos of(ServerLevel level, ConcordData data, dev.concord.data.VillagerRecord v) {
        net.minecraft.core.BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isMine(level, now)) return now;
        for (net.minecraft.core.BlockPos p : Shifts.placesOf(data, v)) if (isMine(level, p)) return p;
        return null;
    }

    private record Shaft(int blockedAt, long at) {
    }

    private static final Map<String, Shaft> SHAFTS = new java.util.HashMap<>();
    private static final long FRESH = 100;

    /**
     * Where the shaft under a mine is blocked, or Integer.MIN_VALUE when it's open: the 3 × 3 under
     * the controller, every block down to bedrock one you can fall or climb through. Looked at every
     * five seconds at most.
     */
    public static int shaft(ServerLevel level, net.minecraft.core.BlockPos controller) {
        String key = SettlementService.dimensionId(level) + "@" + controller.asLong();
        long now = level.getGameTime();
        Shaft k = SHAFTS.get(key);
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.blockedAt();
        int found = Integer.MIN_VALUE;
        net.minecraft.core.BlockPos.MutableBlockPos c = new net.minecraft.core.BlockPos.MutableBlockPos();
        scan:
        for (int dx = -SHAFT; dx <= SHAFT; dx++) {
            for (int dz = -SHAFT; dz <= SHAFT; dz++) {
                for (int y = controller.getY() - 1; y >= level.getMinBuildHeight(); y--) {
                    c.set(controller.getX() + dx, y, controller.getZ() + dz);
                    net.minecraft.world.level.block.state.BlockState st = level.getBlockState(c);
                    if (st.is(net.minecraft.world.level.block.Blocks.BEDROCK)) break;
                    if (st.getCollisionShape(level, c).isEmpty() || st.is(net.minecraft.tags.BlockTags.CLIMBABLE)) continue;
                    found = y;
                    break scan;
                }
            }
        }
        SHAFTS.put(key, new Shaft(found, now));
        return found;
    }

    /** Why a mine can't be worked, as a translation key (with the blocked height), or empty if it can. */
    public static Optional<String> problem(ServerLevel level, net.minecraft.core.BlockPos controller) {
        ConcordData data = ConcordData.get(level.getServer());
        if (data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(controller)).isEmpty()) return Optional.of("concord.mine.outside");
        return shaft(level, controller) == Integer.MIN_VALUE ? Optional.empty() : Optional.of("concord.mine.blocked");
    }

    /** Where miners stand to go down: the standable cells round the controller. Null if there are none. */
    public static Access.Destination destination(ServerLevel level, net.minecraft.core.BlockPos controller) {
        List<net.minecraft.core.BlockPos> spots = new ArrayList<>(Walking.around(level, controller));
        spots.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(controller)));
        return spots.isEmpty() ? null : new Access.Destination(controller.immutable(), List.of(controller.immutable()), List.copyOf(spots));
    }

    /** The mineral mix the chief set (percent by mineral), or empty: then everything by what's there. */
    public static Map<String, Integer> mix(ServerLevel level, ConcordData data, net.minecraft.core.BlockPos mine) {
        return data.cropMix(SettlementService.dimensionId(level), mine);
    }

    /** Each mineral's share of the work at a mine. */
    public static Map<String, Double> shares(ServerLevel level, ConcordData data, net.minecraft.core.BlockPos mine, List<Lode> lodes) {
        return Digging.shares(mix(level, data, mine), lodes);
    }

    /** Hours in a standard day: what a novice's day is counted at. */
    public static double dayHours() {
        return dev.concord.ConcordConfig.FATIGUE_BASELINE.get();
    }

    /** A mine's target in units a day: the chief's, else what one novice brings up in a standard day. */
    public static double target(ServerLevel level, ConcordData data, net.minecraft.core.BlockPos mine, List<Lode> lodes, Map<String, Double> shares) {
        return data.mineTarget(SettlementService.dimensionId(level), mine).orElseGet(() -> Digging.total(lodes, shares, dayHours()));
    }

    /** Miners a mine wants: as many as it takes to bring up its target, none while it can't be worked. */
    public static int wanted(ServerLevel level, ConcordData data, net.minecraft.core.BlockPos mine) {
        if (problem(level, mine).isPresent()) return 0;
        List<Lode> lodes = lodes(level, new ChunkPos(mine));
        Map<String, Double> shares = shares(level, data, mine, lodes);
        return Digging.crew(target(level, data, mine, lodes, shares), lodes, shares, dayHours());
    }

    /** What's left over of each mineral after the whole units, per miner: a dig's fractions carry over to the next. */
    private static final Map<java.util.UUID, Map<String, Double>> FRACTIONS = new java.util.HashMap<>();
    /** What a miner dug and had no room for: it's theirs at the next dig (not on the floor of a mine nobody stands in). */
    private static final Map<java.util.UUID, List<net.minecraft.world.item.ItemStack>> OWED = new java.util.HashMap<>();

    public static void owe(java.util.UUID miner, List<net.minecraft.world.item.ItemStack> left) {
        if (!left.isEmpty()) OWED.computeIfAbsent(miner, k -> new ArrayList<>()).addAll(left);
    }

    /**
     * A miner digs for ticks of time: what comes out (whole units, as items) is taken off the chunk
     * and counted towards the minerals' labour; fractions wait for the next dig.
     */
    public static List<net.minecraft.world.item.ItemStack> dig(ServerLevel level, ConcordData data, dev.concord.data.Settlement s,
                                                                dev.concord.data.VillagerRecord v, net.minecraft.core.BlockPos mine, double ticks) {
        if (ticks <= 0) return List.of();
        double hours = ticks / 1000.0 * dev.concord.sim.Techs.skill(v.worked(dev.concord.sim.Professions.MINER.work().id())).multiplier
                * Productivity.multiplier(v) * Toolkits.speed(level, data, v, mine);
        ChunkPos chunk = new ChunkPos(mine);
        List<Lode> lodes = lodes(level, chunk);
        Map<String, Double> shares = shares(level, data, mine, lodes);
        Map<String, Double> dug = Digging.dig(lodes, shares, hours);
        String dim = SettlementService.dimensionId(level);
        Map<String, Double> left = FRACTIONS.computeIfAbsent(v.id(), k -> new java.util.HashMap<>());
        List<net.minecraft.world.item.ItemStack> out = new ArrayList<>();
        List<net.minecraft.world.item.ItemStack> owed = OWED.remove(v.id());
        if (owed != null) out.addAll(owed);
        for (Lode l : lodes) {
            Double units = dug.get(l.mineral());
            if (units == null) continue;
            data.setTaken(dim, chunk.toLong(), l.mineral(), l.less(units).taken());
            double have = left.getOrDefault(l.mineral(), 0.0) + units;
            int whole = (int) Math.floor(have + 1e-9);
            left.put(l.mineral(), have - whole);
            Item item = item(l.mineral());
            if (whole <= 0 || item == null) continue;
            out.add(new net.minecraft.world.item.ItemStack(item, whole));
            Economy.made(level.getServer(), s, mine, l.mineral(), whole, ticks * shares.getOrDefault(l.mineral(), 0.0));
        }
        return out;
    }

    /** A miner's status as a lang key: going, digging, hauling, waiting, blocked, unreachable or off_duty (concord.miner.*; set by MinerWork). */
    public static String status(ServerLevel level, dev.concord.data.VillagerRecord v, net.minecraft.core.BlockPos mine) {
        if (!mine.equals(Shifts.workingAt(level, v))) return "concord.miner.off_duty";
        String s = WorkPlan.status(v.id());
        return "concord.miner." + (s == null ? "waiting" : s);
    }

    /** A miner as their mine's screen and the People page show them. */
    public static dev.concord.network.StaffView.Worker worker(ServerLevel level, dev.concord.data.VillagerRecord v,
                                                                          net.minecraft.core.BlockPos mine) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (net.minecraft.world.item.ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, n)));
        held.sort(java.util.Comparator.comparingInt(dev.concord.network.FarmViewPayload.Held::count).reversed());
        return new dev.concord.network.StaffView.Worker(v.name(),
                dev.concord.sim.Techs.skill(v.worked(dev.concord.sim.Professions.MINER.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, mine), new dev.concord.network.FarmViewPayload.Hands(Carrier.limit(), held),
                Toolkits.view(level, dev.concord.data.ConcordData.get(level.getServer()), v, mine));
    }

    /** They're gone: what they had dug towards the next unit is dropped. */
    public static void forget(java.util.UUID villager) {
        FRACTIONS.remove(villager);
        OWED.remove(villager);
    }

    // ---- the screen ----

    /** The mine screen's data. */
    public static dev.concord.network.MineViewPayload view(ServerLevel level, ConcordData data, dev.concord.data.Settlement s,
                                                           net.minecraft.core.BlockPos mine) {
        String problem = problem(level, mine).orElse("");
        int blocked = problem.equals("concord.mine.blocked") ? shaft(level, mine) : 0;
        ChunkPos chunk = new ChunkPos(mine);
        List<Lode> lodes = lodes(level, chunk);
        Map<String, Double> shares = shares(level, data, mine, lodes);
        Map<String, Integer> mix = mix(level, data, mine);
        double one = Digging.total(lodes, shares, dayHours());
        double target = target(level, data, mine, lodes, shares);
        boolean set = data.mineTarget(SettlementService.dimensionId(level), mine).isPresent();
        List<dev.concord.network.StaffView.Worker> workers = new ArrayList<>();
        double crewDay = 0;
        for (dev.concord.data.VillagerRecord v : data.villagersOf(s)) {
            if (!Shifts.placesOf(data, v).contains(mine)) continue;
            workers.add(worker(level, v, mine));
            crewDay += Shifts.hoursAt(level, data, v, mine) * dev.concord.sim.Techs.skill(v.worked(dev.concord.sim.Professions.MINER.work().id())).multiplier
                    * Productivity.multiplier(v) * Toolkits.speed(level, data, v, mine);
        }
        Colony colony = data.colony(s.colonyId()).orElse(null);
        Optional<Survey> known = colony == null ? Optional.empty() : known(level, colony, chunk);
        List<dev.concord.network.MineViewPayload.Row> rows = new ArrayList<>();
        Map<String, Double> perDay = Digging.day(lodes, shares, crewDay);
        Map<String, Double> perTarget = new java.util.LinkedHashMap<>();
        Digging.day(lodes, shares, dayHours()).forEach((m, u) -> perTarget.put(m, one <= 0 ? 0 : u / one * target));
        if (known.isPresent()) {
            Map<String, Double> natural = Digging.natural(lodes);
            for (Map.Entry<String, Double> e : known.get().abundance().entrySet()) {
                String m = e.getKey();
                double read = colony == null ? -1 : dev.concord.sim.mining.Lore.fraction(colony.research().minerals(), m);
                int pct = mix.isEmpty() ? (int) Math.round(natural.getOrDefault(m, 0.0) * 100) : mix.getOrDefault(m, 0);
                rows.add(new dev.concord.network.MineViewPayload.Row(m, read,
                        dev.concord.sim.mining.Reading.of(e.getValue()).name().toLowerCase(java.util.Locale.ROOT), pct,
                        perDay.getOrDefault(m, 0.0), perTarget.getOrDefault(m, 0.0)));
            }
        }
        long surveyed = known.map(Survey::time).orElse(-1L);
        return new dev.concord.network.MineViewPayload(mine, Naming.place(level, mine), problem, blocked,
                new dev.concord.network.MineViewPayload.Plan(chunk.x, chunk.z, surveyed < 0 ? -1 : Math.max(0, level.getDayTime() - surveyed),
                        new dev.concord.network.MineViewPayload.Target(target, set, one, problem.isEmpty() ? Digging.crew(target, lodes, shares, dayHours()) : 0),
                        !mix.isEmpty()),
                rows, new dev.concord.network.StaffView.Staff(workers, problem.isEmpty() ? Digging.crew(target, lodes, shares, dayHours()) : 0,
                        Toolkits.choices(level, data, s, mine)),
                known.isPresent() ? Logistics.sharing(level, data, s, mine) : dev.concord.network.FarmViewPayload.Sharing.NONE);
    }

    /** The settlement whose mine this is, if this player may run it; nothing otherwise. */
    private static Optional<dev.concord.data.Settlement> runs(net.minecraft.server.level.ServerPlayer player, ServerLevel level, net.minecraft.core.BlockPos mine) {
        if (!isMine(level, mine) || player.distanceToSqr(mine.getCenter()) > 16 * 16) return Optional.empty();
        ConcordData data = ConcordData.get(level.getServer());
        return data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(mine)).filter(st -> SettlementService.canBuild(player, data, st));
    }

    /**
     * A change from the mine's screen: "share" (a mineral's share up or down a step; the first
     * change turns the natural shares into the mine's own mix), "target" (units a day, typed) or
     * "reset" (the target back to one novice's day).
     */
    public static void act(net.minecraft.server.level.ServerPlayer player, dev.concord.network.MinePayload p) {
        if (!(player.level() instanceof ServerLevel level)) return;
        Optional<dev.concord.data.Settlement> s = runs(player, level, p.mine());
        if (s.isEmpty()) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        switch (p.action()) {
            case "share" -> {
                if (Math.abs(p.step()) != 1) return;
                List<Lode> lodes = lodes(level, new ChunkPos(p.mine()));
                if (lodes.stream().noneMatch(l -> l.mineral().equals(p.mineral()))) return;
                Map<String, Integer> mix = new java.util.LinkedHashMap<>(mix(level, data, p.mine()));
                if (mix.isEmpty()) mix.putAll(Digging.asMix(Digging.natural(lodes), STEP));
                int total = mix.values().stream().mapToInt(Integer::intValue).sum();
                int now = mix.getOrDefault(p.mineral(), 0);
                int next = Math.max(0, Math.min(100, now + p.step() * STEP));
                if (next - now > 100 - total) return;
                mix.put(p.mineral(), next);
                data.setMineMix(dim, p.mine(), mix);
            }
            case "target" -> {
                try {
                    double units = Double.parseDouble(p.value().strip());
                    if (Double.isFinite(units) && units >= 0 && units <= 1_000_000) data.setMineTarget(dim, p.mine(), units);
                } catch (NumberFormatException e) {
                    return; // not a number: the target stays
                }
            }
            case "reset" -> data.setMineTarget(dim, p.mine(), null);
            default -> {
                return;
            }
        }
        dev.concord.block.MineBlock.sendView(player, level, p.mine(), true);
    }

    /** The item a unit of a mineral is: the mod's item of the same id, or null if there's none (a data pack's mineral). */
    public static Item item(String mineral) {
        ResourceLocation id = ResourceLocation.tryParse(mineral);
        return id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
    }

    /** What a mine gives (settlement/Freight): the minerals it digs (those with a share), most of it first; it takes nothing. */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            String dim = SettlementService.dimensionId(level);
            ChunkPos chunk = new ChunkPos(at);
            java.util.List<java.util.Map.Entry<String, Double>> shares = new java.util.ArrayList<>(shares(level, data, at, lodes(level, chunk)).entrySet());
            shares.sort(java.util.Map.Entry.<String, Double>comparingByValue().reversed());
            // Only what the colony knows is down there: an unsurveyed mine doesn't say what it digs.
            java.util.Set<String> seen = data.claimOwner(dim, ChunkPos.asLong(at)).flatMap(o -> data.colony(o.colonyId()))
                    .flatMap(c -> known(level, c, chunk)).map(sv -> sv.abundance().keySet()).orElse(java.util.Set.of());
            java.util.Set<String> dug = new java.util.LinkedHashSet<>();
            for (java.util.Map.Entry<String, Double> e : shares) {
                if (e.getValue() > 0 && seen.contains(e.getKey()) && item(e.getKey()) != null) dug.add(e.getKey());
            }
            dug.addAll(new java.util.TreeSet<>(data.rulesOf(dim, at).keySet()));
            return new java.util.ArrayList<>(dug);
        }
    };
}
