package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.room.RoomScanner;
import dev.concord.sim.econ.Trace;
import dev.concord.sim.econ.TravelModule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Walking inside a settlement, in the game: path lengths between the places that matter (a
 * villager's home, the Town Hall, their work, the stockpile nearest a farm), each worker's day of
 * walking (TravelModule, traced), walking outside work counted as work, and learning how long real
 * walks take from villagers walking in the world.
 */
public final class Walking {
    /** How long a path length is trusted, and the Town Hall's stand spot. */
    private static final long FRESH = 24000, HALL_FRESH = 1200;
    /** Walks shorter than this teach nothing (starting and stopping swamp them). */
    private static final double LEARN_FROM = 8;
    private static final double LEARN_WEIGHT = 0.05;

    private record Key(String dim, long from, long to) {
    }

    private record Known(double blocks, long at) {
    }

    private record Plan(long day, Trace.TravelDay travel) {
    }

    private static final Map<Key, Known> LENGTHS = new HashMap<>();
    /** A Town Hall's stand spot (null: none) and when it was found. Kept as a BlockPos: a packed position doesn't fit a double. */
    private record HallSpot(BlockPos spot, long at) {
    }

    private static final Map<UUID, HallSpot> HALLS = new HashMap<>();
    private static final Map<UUID, Plan> PLANS = new HashMap<>();
    /** Walking ticks owed but not yet whole, per villager. */
    private static final Map<UUID, Double> OWED = new HashMap<>();

    private Walking() {
    }

    public static TravelModule.Rules rules() {
        return new TravelModule.Rules(ConcordConfig.WALK_SPEED.get() / 20.0, 1000, ConcordConfig.EAT_TICKS.get(),
                ConcordConfig.FARM_CARRY.get());
    }

    /** Ticks a walk of this many blocks is planned to take (before the day's multiplier). */
    public static double plannedTicks(double blocks) {
        return blocks / rules().blocksPerTick();
    }

    /** A path's walked length in blocks. */
    public static double length(Path p) {
        double total = 0;
        for (int i = 1; i < p.getNodeCount(); i++) {
            Node a = p.getNode(i - 1), b = p.getNode(i);
            double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
            total += Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        return total;
    }

    /**
     * Length in blocks of the path from a stand spot to a block, or NaN when there's none. Arriving
     * means standing anywhere in the 3 × 3 × 3 around the block, so a controller needn't be met
     * squarely or stood on. (Asked for a path to a solid block, vanilla aims at the space above it
     * and only counts a walker within a block of that: on top of it.) Kept for a day.
     */
    public static double length(ServerLevel level, BlockPos from, BlockPos to) {
        if (from == null || to == null) return Double.NaN;
        Key key = new Key(SettlementService.dimensionId(level), from.asLong(), to.asLong());
        long now = level.getGameTime();
        Known k = LENGTHS.get(key);
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.blocks();
        if (sparing && !Access.spare(level)) { // a day's plan being made: its other walks wait for a tick with searching to spare
            starved = true;
            return Double.NaN;
        }
        Path p = plan(level, from, to);
        double blocks = p == null ? Double.NaN : length(p);
        LENGTHS.put(key, new Known(blocks, now));
        return blocks;
    }

    /** The whole path from a stand spot to the space around a block, or null. */
    private static Path plan(ServerLevel level, BlockPos from, BlockPos to) {
        return plan(level, from, around(level, to));
    }

    /** The whole path from a stand spot to the nearest of some stand spots it can get to (accuracy 0), or null. */
    private static Path plan(ServerLevel level, BlockPos from, Set<BlockPos> spots) {
        if (spots.isEmpty()) return null;
        PathfinderMob probe = Access.standIn(level, from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
        if (probe == null) return null;
        Path p = probe.getNavigation().createPath(spots, 0);
        return p != null && p.canReach() ? p : null;
    }

    /** A walk to a destination: its length in blocks and the stand spot it ends at. */
    public record Walk(double blocks, BlockPos end) {
    }

    private record WalkKey(String dim, long from, long to, int spots) {
    }

    private record KnownWalk(Walk walk, long at) {
    }

    private static final Map<WalkKey, KnownWalk> WALKS = new HashMap<>();

    /**
     * The walk from a stand spot to a destination's own stand spots, as a body walks it (Access#path,
     * accuracy 0) and the reach checks look for it (Farms#findUnreachable): to the nearest spot that
     * can be got to. Null when none can. A place's spots are where it's used from, which a cell
     * standable round its block needn't be: a plot inside a field is stood at over farmland, whose
     * top isn't a full face. Kept for a day.
     */
    public static Walk walk(ServerLevel level, BlockPos from, Access.Destination to) {
        if (from == null || to == null || to.spots().isEmpty()) return null;
        WalkKey key = new WalkKey(SettlementService.dimensionId(level), from.asLong(), to.key().asLong(), to.spots().hashCode());
        long now = level.getGameTime();
        KnownWalk k = WALKS.get(key);
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.walk();
        Path p = plan(level, from, Set.copyOf(to.spots()));
        Walk walk = p == null ? null : new Walk(length(p), p.getTarget().immutable());
        WALKS.put(key, new KnownWalk(walk, now));
        return walk;
    }

    /** One walk for showing in the world: planned now, the way its length was measured. Nothing is added when there's no path. */
    private static void leg(ServerLevel level, List<dev.concord.network.WalkTracePayload.Leg> out, int kind, BlockPos from, BlockPos to) {
        Path p = from == null || to == null ? null : plan(level, from, to);
        if (p == null) return;
        List<BlockPos> nodes = new java.util.ArrayList<>();
        for (int i = 0; i < p.getNodeCount(); i++) nodes.add(p.getNode(i).asBlockPos());
        out.add(new dev.concord.network.WalkTracePayload.Leg(kind, nodes));
    }

    /**
     * Sends the paths behind a walking figure, for drawing in the world: a villager's day (home to
     * the Hall, the Hall to work, and a farmer's walk to the stockpile), or one farm's walk to a
     * stockpile. Only for someone who may build in the settlement, in its dimension.
     */
    public static void trace(net.minecraft.server.level.ServerPlayer player, dev.concord.network.WalkRequestPayload request) {
        ServerLevel level = player.serverLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        List<dev.concord.network.WalkTracePayload.Leg> legs = new java.util.ArrayList<>();
        if (request.villager().isPresent()) {
            VillagerRecord v = data.villager(request.villager().get()).orElse(null);
            Settlement s = v == null ? null : data.settlement(v.settlementId()).orElse(null);
            if (s == null || !s.dimension().equals(dim) || !SettlementService.canBuild(player, data, s)) return;
            List<BlockPos> places = Shifts.placesOf(data, v);
            BlockPos hall = hallSpot(level, data, s);
            if (places.isEmpty() || hall == null || !level.isLoaded(places.get(0))) return;
            BlockPos work = places.get(0), home = homeSpot(level, data, s, v);
            if (home != null && !home.equals(hall)) leg(level, legs, dev.concord.network.WalkTracePayload.HOME_TO_HALL, home, s.townHall());
            leg(level, legs, dev.concord.network.WalkTracePayload.HALL_TO_WORK, hall, work);
            if (Farms.isFarm(level, work)) {
                leg(level, legs, dev.concord.network.WalkTracePayload.WORK_TO_STOCKPILE, standNear(level, work), stockpileFor(level, data, s, work));
            }
        } else {
            if (!level.isLoaded(request.from()) || !level.isLoaded(request.to()) || !Farms.isFarm(level, request.from())) return;
            Settlement s = data.claimOwner(dim, ChunkPos.asLong(request.from())).orElse(null);
            if (s == null || !SettlementService.canBuild(player, data, s) || !Stockpile.places(level, data, s).contains(request.to())) return;
            leg(level, legs, dev.concord.network.WalkTracePayload.WORK_TO_STOCKPILE, standNear(level, request.from()), request.to());
        }
        if (legs.isEmpty()) player.displayClientMessage(net.minecraft.network.chat.Component.translatable("concord.walk.no_path"), true);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new dev.concord.network.WalkTracePayload(legs));
    }

    /** The standable cells in the 3 × 3 × 3 around a block (the block's own cell too, when it's one). */
    public static Set<BlockPos> around(ServerLevel level, BlockPos pos) {
        Set<BlockPos> out = new HashSet<>();
        for (BlockPos c : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            if (Access.standable(level, c)) out.add(c.immutable());
        }
        return out;
    }

    /** Somewhere to stand by a block: the nearest standable cell within two blocks, or null. */
    public static BlockPos standNear(ServerLevel level, BlockPos pos) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos c : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 1, 2))) {
            if (c.equals(pos) || !Access.standable(level, c)) continue;
            double d = c.distSqr(pos);
            if (d < bestD) {
                bestD = d;
                best = c.immutable();
            }
        }
        return best;
    }

    /** Where villagers stand in the Town Hall, or null. Kept a minute. */
    public static BlockPos hallSpot(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        HallSpot k = HALLS.get(s.id());
        if (k != null && now >= k.at() && now - k.at() < HALL_FRESH) return k.spot();
        Optional<Long> p = Villagers.hallSpot(level, data, s);
        BlockPos spot = p.map(x -> new BlockPos(RoomScanner.unpackX(x), RoomScanner.unpackY(x), RoomScanner.unpackZ(x))).orElse(null);
        HALLS.put(s.id(), new HallSpot(spot, now));
        return spot;
    }

    /** Where a villager starts and ends their day: by their bed, else in the Town Hall. */
    public static BlockPos homeSpot(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
        Homes.Bed bed = Homes.homeOf(v.id());
        if (bed != null && !bed.access().spots().isEmpty()) return bed.access().spots().get(0);
        return hallSpot(level, data, s);
    }

    /** The stockpile a farm's workers carry to: the first on its own list if it has one, else the nearest by path; or null. */
    public static BlockPos stockpileFor(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        List<BlockPos> listed = Logistics.deliveries(level, data, s, farm);
        if (listed != null) return listed.isEmpty() ? null : listed.get(0);
        return nearestStockpile(level, data, s, farm);
    }

    /** The stockpile controller nearest a farm by path, or null. */
    public static BlockPos nearestStockpile(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        BlockPos from = standNear(level, farm);
        if (from == null) return null;
        BlockPos best = null;
        double bestLen = Double.MAX_VALUE;
        for (BlockPos c : Stockpile.places(level, data, s)) {
            double len = length(level, from, c);
            if (!Double.isNaN(len) && len < bestLen) {
                bestLen = len;
                best = c;
            }
        }
        return best;
    }

    /** The day number for travel plans. */
    /** The day a plan is for: it's made again when the day of the week turns, as the places worked change. */
    private static long day(ServerLevel level) {
        return Math.floorDiv(level.getGameTime(), 24000L) * 8 + Shifts.today();
    }

    /** Today's walking for a villager with work, worked out once a day (traced); null without work or a Town Hall spot. */
    public static Trace.TravelDay today(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
        long day = day(level);
        Plan plan = PLANS.get(v.id());
        if (plan != null && plan.day() == day) return plan.travel();
        // The tick's searches are spent (Access.spare): yesterday's plan stands a pass or two more, and
        // one never planned waits as though without work.
        if (!Access.spare(level)) return plan == null ? null : plan.travel();
        sparing = true;
        starved = false;
        try {
            return planned(level, data, s, v, day, plan);
        } finally {
            sparing = false;
        }
    }

    /** Set while a day's plan is made: a walk not measured yet is only measured with searching to spare, and says so here when it wasn't. */
    private static boolean sparing, starved;

    private static Trace.TravelDay planned(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, long day, Plan plan) {
        List<BlockPos> places = Shifts.placesToday(data, v);
        BlockPos hall = hallSpot(level, data, s);
        if (places.isEmpty() || hall == null) {
            PLANS.put(v.id(), new Plan(day, null));
            return null;
        }
        BlockPos work = places.get(0);
        BlockPos home = homeSpot(level, data, s, v);
        BlockPos atWork = standNear(level, work);
        double homeToHall = home == null || home.equals(hall) ? 0 : length(level, home, s.townHall());
        double hallToWork = length(level, hall, work);
        double workToHall = length(level, atWork, s.townHall());
        double toStock = Double.NaN;
        if (WorkPlan.plannedAt(level, work) != null) {
            BlockPos stock = stockpileFor(level, data, s, work);
            if (stock != null) toStock = length(level, atWork, stock);
        }
        // Some walk went unmeasured (a plan is three to five of them, 10 ms and more together when none is
        // known yet): those measured are kept, and the plan is made a tick or two on.
        if (starved) return plan == null ? null : plan.travel();
        TravelModule.Legs legs = new TravelModule.Legs(homeToHall, hallToWork, workToHall, homeToHall, toStock);
        EconomyData.SettlementEcon se = EconomyData.get(level.getServer()).settlement(s.id());
        Trace.TravelDay t = TravelModule.day(legs, rules(), se.walking, level.random::nextDouble, level.getGameTime(), s.id().toString(),
                v.id().toString(), Traces.probe());
        PLANS.put(v.id(), new Plan(day, t));
        return t;
    }

    /** The share of a villager's shift at this workplace left after today's walking inside it (1 without a plan). */
    public static double workShare(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos work) {
        Trace.TravelDay t = today(level, data, s, v);
        return t == null ? 1 : TravelModule.share(Shifts.hoursAt(level, data, v, work) * 1000.0, t.inWork());
    }

    /** Today's walking for the People page's Work tab, or empty without work. */
    public static Optional<dev.concord.network.AdminSnapshotPayload.WalkView> view(ServerLevel level, ConcordData data, Settlement s,
                                                                                  VillagerRecord v) {
        Trace.TravelDay t = today(level, data, s, v);
        if (t == null) return Optional.empty();
        TravelModule.Legs l = t.legs();
        TravelModule.Rules r = t.rules();
        double m = t.multiplier();
        double beforeWork = TravelModule.ticks(l.homeToHall(), r, m) + r.eatTicks() + TravelModule.ticks(l.hallToWork(), r, m);
        double overrun = Math.max(0, t.inWork() - beforeWork);
        List<BlockPos> places = Shifts.placesToday(data, v);
        double shift = places.isEmpty() ? 0 : Shifts.hoursAt(level, data, v, places.get(0)) * 1000.0;
        return Optional.of(new dev.concord.network.AdminSnapshotPayload.WalkView(
                List.of(leg(l.homeToHall()), leg(l.hallToWork()), leg(l.workToHall()), leg(l.workToStockpile())), m, t.inWork(),
                t.outside(), shift, List.of(overrun, t.walking().mean(), t.walking().sd())));
    }

    private static double leg(double blocks) {
        return Double.isNaN(blocks) ? -1 : blocks;
    }

    /** Called every pass for a loaded settlement: today's walking outside work hours counts as work, a pass at a time. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        for (VillagerRecord v : data.villagersOf(s)) {
            Trace.TravelDay t = today(level, data, s, v);
            if (t == null) continue;
            double owed = OWED.getOrDefault(v.id(), 0.0) + t.outside() * 100 / 24000.0;
            long whole = (long) owed;
            OWED.put(v.id(), owed - whole);
            data.addWalked(v, whole); // hunger counts it; fatigue doesn't (the owner's call: the walk to work isn't overwork)
        }
    }

    /** Learns from a real walk of a villager in the world: its time against the time planned for its length. */
    public static void walked(ServerLevel level, VillagerRecord v, double blocks, long ticks) {
        if (blocks < LEARN_FROM || ticks <= 0) return;
        EconomyData eco = EconomyData.get(level.getServer());
        EconomyData.SettlementEcon se = eco.settlement(v.settlementId());
        se.walking = TravelModule.learn(se.walking, ticks / plannedTicks(blocks), LEARN_WEIGHT);
        eco.setDirty();
    }

    /** Forgets cached lengths (a structure changed shape, say). */
    public static void forget() {
        LENGTHS.clear();
        WALKS.clear();
        HALLS.clear();
    }
}
