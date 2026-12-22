package dev.concord.heat;

import dev.concord.block.FireboxBlockEntity;
import dev.concord.block.FlueBlock;
import dev.concord.block.FluePortBlock;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.flows.FlueFlood;
import dev.concord.sim.flows.FlueGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Flue gas in the world (slice 3 of heat, gas and liquids). Each firebox with a flue over it, and
 * the flues joined to it, is one gas network (sim/flows FlueGraph), stepped once a second just before
 * Heat: the fire holds its node at the firebox's temperature and adds its burnt fuel, the grate lets
 * the room's air in, and what comes through the grate is the fire's air for the next second. The
 * firebox pays for all the gas its node heats (FlueGraph counts it), not the grate's air alone. A pipe's
 * wall loses heat to the room it's in (or outside); a vent indoors lets its gas, smoke and heat into
 * the room. A change marks its place; at the next second the networks at it and beside it, and any
 * sharing a stretch of joined cells with them (FlueFlood.reach), are flooded again from the fireboxes
 * there, keeping each node's temperature, and nothing else is touched. Every 30 s the whole level
 * is built again, in case a change went unseen. Numbers are placeholders until balancing.
 */
public final class Flues {
    private Flues() {
    }

    /** W/m²K through a pipe's wall (lagged iron in still air; bare would be about 8 and kill the draught in a few metres). */
    private static final double WALL_U = 2;
    /**
     * W/m²K from flue gas through boiler plate to its water: the gas side's film is what limits it
     * (about 25 for hot gas in a flue; the water side boils and takes whatever comes).
     */
    private static final double BOILER_U = 25;

    /** The boiler whose shell a flue cell is against, or null. */
    private static dev.concord.steam.BoilerBlockEntity againstBoiler(ServerLevel level, long cell) {
        BlockPos p = pos(cell);
        for (Direction d : Direction.values()) {
            var b = dev.concord.steam.Boilers.owner(level, p.relative(d));
            if (b != null && b.formed()) return b;
        }
        return null;
    }
    private static final int MAX_CELLS = 1024, SUBSTEPS = 4;
    private static final long REBUILD = 600;
    /** A stretch of joined cells bigger than this is left to a level-wide rebuild. */
    private static final int MAX_REACH = 16384;

    private static final class Net {
        FlueGraph.Built b;
        /** What it was built from: the same means the old network carries on untouched. */
        String sig = "";
        Map<Long, BlockPos> fireboxes = new HashMap<>();
        /** Its creative gas sources and sinks, by cell. */
        Map<Long, BlockPos> feeds = new HashMap<>();
        /** Every flue and firebox its flood took: what it's found by. */
        final Set<Long> cells = new HashSet<>();
        /** Every cell a flue's end could vent into, and whether it was open when it was built. */
        final Map<Long, Boolean> opens = new HashMap<>();
        /** Readings by node and pipe: game hours, Pa, g/s, °C, smoke %. */
        final Map<Long, Readings> readings = new HashMap<>();
        /** Which tick of the second it's stepped on, counted from heat's (from where it stands, so it keeps it); −1 until asked. */
        int phase = -1;

        int phase() {
            if (phase < 0) {
                long least = Long.MAX_VALUE;
                for (long c : cells) least = Math.min(least, c);
                phase = (int) Math.floorMod((least * 0x9E3779B97F4A7C15L) >>> 32, 20L);
            }
            return phase;
        }
    }

    /** A level's networks, and what's to be found again. */
    private static final class Grid {
        /** Null until the first build. */
        List<Net> nets;
        final Map<Long, Net> byCell = new HashMap<>();
        /** Places that changed since the last build, and networks that asked to be built again. */
        final Set<Long> dirty = new java.util.LinkedHashSet<>();
        final Set<Net> stale = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        long built;
    }

    private static final Map<ResourceKey<Level>, Grid> GRIDS = new HashMap<>();
    /** Each level's loaded creative gas sources and sinks: they anchor flue networks, as fireboxes do. */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> FEEDS = new HashMap<>();

    /** A creative gas source or sink loaded or set down. */
    public static void addFeed(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        FEEDS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(pos.immutable());
        changed(level, pos);
    }

    public static void removeFeed(Level level, BlockPos pos) {
        if (level.isClientSide) return; // the client unloads chunks too, and in singleplayer shares these maps
        Set<BlockPos> s = FEEDS.get(level.dimension());
        if (s != null) s.remove(pos);
        changed(level, pos);
    }

    /** Whether a level has creative gas feeds loaded: their networks step with no heat body about. */
    static boolean hasFeeds(Level level) {
        Set<BlockPos> s = FEEDS.get(level.dimension());
        return s != null && !s.isEmpty();
    }

    /** A creative gas source's or sink's flow now (kg/s, as it should go) and the pressure where flues join it (Pa over the outside's); null if it's in no network. */
    public static double[] feedReading(Level level, BlockPos pos) {
        long c = cell(pos);
        for (Net n : nets(level)) {
            int[] f = n.b == null ? null : n.b.feed.get(c);
            if (f != null) return new double[]{n.b.net.flow(f[1]), n.b.net.gauge(f[0])};
        }
        return null;
    }

    private static boolean gasFeed(ServerLevel level, BlockPos p) {
        return level.getBlockEntity(p) instanceof dev.concord.block.FeedBlockEntity f && !f.kind().liquid;
    }

    private static Grid grid(Level level) {
        return GRIDS.computeIfAbsent(level.dimension(), k -> new Grid());
    }

    private static List<Net> nets(Level level) {
        Grid g = GRIDS.get(level.dimension());
        return g == null || g.nets == null ? List.of() : g.nets;
    }

    /** Something gas goes through changed at a place (a flue or firebox set down, broken, turned, opened or shut, or loaded): the networks at it and beside it are found again. */
    public static void changed(Level level, BlockPos pos) {
        if (!level.isClientSide) grid(level).dirty.add(cell(pos));
    }

    /** A block beside a flue changed: only a cell a flue's end opens into, going from open to shut or back, rebuilds. */
    public static void neighbour(Level level, BlockPos at, BlockState now) {
        if (level.isClientSide) return;
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return;
        long c = cell(at);
        for (int i = 0; i < 6; i++) {
            Net n = g.byCell.get(dev.concord.sim.flows.Cells.side(c, i));
            Boolean was = n == null ? null : n.opens.get(c);
            if (was != null && was == now.isCollisionShapeFullBlock(level, at)) {
                g.dirty.add(c);
                return;
            }
        }
    }

    static void clear() {
        FEEDS.clear();
        PINNED.clear();
        PLUMES.clear();
        GRIDS.clear();
    }

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p && p.tickCount % 10 == 0) readout(p);
        });
        bus.addListener(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent.class,
                e -> PLUMES.remove(e.getEntity().getUUID()));
    }

    /** A cell is BlockPos.asLong (sim/flows/Cells). */
    private static long cell(BlockPos p) {
        return p.asLong();
    }

    private static BlockPos pos(long c) {
        return BlockPos.of(c);
    }

    private static boolean flue(BlockState s) {
        return s.getBlock() instanceof FlueBlock || s.getBlock() instanceof FluePortBlock;
    }

    private static FlueGraph.Cell cellAt(ServerLevel level, BlockPos p, BlockState s) {
        if (s.getBlock() instanceof FlueBlock f) return new FlueGraph.Cell(f.bore(), s.getValue(FlueBlock.DAMPER) / 4.0, FlueBlock.sides(s));
        return new FlueGraph.Cell(FluePortBlock.bore(level, p), 1);
    }

    /** The cell in front of a firebox's mouth. */
    private static BlockPos front(ServerLevel level, BlockPos firebox) {
        BlockState s = level.getBlockState(firebox);
        return s.hasProperty(dev.concord.block.FireboxBlock.FACING) ? firebox.relative(s.getValue(dev.concord.block.FireboxBlock.FACING)) : firebox;
    }

    /** Whether a firebox takes a flue at a cell beside it: anywhere but in front of its mouth. */
    private static boolean joins(ServerLevel level, BlockPos firebox, BlockPos at) {
        return !front(level, firebox).equals(at);
    }

    /** What stands at each place, as FlueFlood asks it. */
    private static FlueFlood.World world(ServerLevel level) {
        return c -> {
            BlockPos p = pos(c);
            if (!level.isLoaded(p)) return null;
            if (level.getBlockEntity(p) instanceof FireboxBlockEntity) return FlueFlood.At.firebox(cell(front(level, p)));
            if (level.getBlockEntity(p) instanceof FlueFire) return FlueFlood.At.firebox(Long.MIN_VALUE); // a kiln's crown: no mouth
            if (gasFeed(level, p)) return FlueFlood.At.firebox(Long.MIN_VALUE); // a feed: no mouth, it joins on every face
            BlockState s = level.getBlockState(p);
            return s.getBlock() instanceof FlueBlock ? FlueFlood.At.flue(FlueBlock.sides(s)) : flue(s) ? FlueFlood.At.FLUE : null;
        };
    }

    /**
     * The networks flooded from these fireboxes (every one in the level, or those in one stretch of
     * joined cells that no other network reaches into); temperatures, flows and charts carried over by
     * place from the old ones being replaced, and one built from the same as an old one is that one.
     */
    private static List<Net> build(ServerLevel level, List<BlockPos> fireboxes, List<Net> old) {
        Map<Long, Double> warm = new HashMap<>();
        Map<String, Double> flows = new HashMap<>();
        Map<String, Net> bySig = new HashMap<>();
        Map<String, Readings> charts = new HashMap<>();
        for (Net n : old) {
            bySig.put(n.sig, n);
            n.b.cellOf.forEach((node, c) -> warm.put(c, n.b.net.temperature(node)));
            dev.concord.sim.flows.Carry.flows(n.b.path, n.b.net::flow, flows);
            n.readings.forEach((k, r) -> charts.put(dev.concord.sim.flows.Carry.probe(n.b.cellOf, n.b.path, (int) (k >> 32), (int) (long) k), r));
        }
        List<Net> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        FlueFlood.World world = world(level);
        for (BlockPos f : fireboxes) {
            if (!level.isLoaded(f) || !(level.getBlockEntity(f) instanceof FlueFire) && !gasFeed(level, f)) continue;
            // What it takes in is FlueFlood's to say (one firebox, one network); the blocks are read here.
            FlueFlood.Found found = FlueFlood.from(cell(f), world, seen, MAX_CELLS);
            if (found.flues().isEmpty()) continue;
            Map<Long, FlueGraph.Cell> cells = new HashMap<>();
            for (long c : found.flues()) cells.put(c, cellAt(level, pos(c), level.getBlockState(pos(c))));
            Map<Long, BlockPos> fires = new HashMap<>(), feedAt = new HashMap<>();
            Map<Long, Long> fronts = new HashMap<>();
            Map<Long, dev.concord.sim.flows.Feed> feeds = new java.util.TreeMap<>();
            for (var e : found.fires().entrySet()) {
                long c = e.getKey();
                if (level.getBlockEntity(pos(c)) instanceof dev.concord.block.FeedBlockEntity fe && !fe.kind().liquid) {
                    feeds.put(c, fe.feed());
                    feedAt.put(c, pos(c));
                } else {
                    fires.put(c, pos(c));
                    fronts.put(c, e.getValue());
                }
            }
            double ambient = Heat.ambient(level, f);
            Net n = new Net();
            n.fireboxes = fires;
            n.feeds = feedAt;
            n.cells.addAll(found.flues());
            n.cells.addAll(found.fires().keySet());
            // Whether each cell a flue's end could vent into is open: read once, for the signature and the build.
            Map<Long, Boolean> opens = new java.util.TreeMap<>();
            cells.forEach((c, cell) -> {
                for (int i = 0; i < 6; i++) {
                    if (!dev.concord.sim.flows.Cells.open(cell.sides(), i)) continue;
                    long q = dev.concord.sim.flows.Cells.side(c, i);
                    if (cells.containsKey(q) || fronts.containsKey(q) || feeds.containsKey(q) || opens.containsKey(q)) continue;
                    BlockPos qp = pos(q);
                    if (!level.isLoaded(qp)) continue;
                    opens.put(q, !level.getBlockState(qp).isCollisionShapeFullBlock(level, qp));
                }
            });
            n.opens.putAll(opens);
            // Flue cells against a boiler's shell: nodes of their own, whose walls warm its water.
            java.util.Set<Long> kept = new java.util.TreeSet<>();
            for (long c : cells.keySet()) if (againstBoiler(level, c) != null) kept.add(c);
            // The same as before (cells, fireboxes, what's open round its ends): it carries on untouched, unbuilt.
            StringBuilder feedSig = new StringBuilder();
            feeds.forEach((c, fe) -> feedSig.append('Q').append(c).append(fe.signature()).append(';'));
            n.sig = signature(cells, fronts, opens) + feedSig + "B" + kept;
            Net same = bySig.get(n.sig);
            if (same != null) {
                same.fireboxes = n.fireboxes;
                same.feeds = n.feeds;
                same.cells.clear();
                same.cells.addAll(n.cells);
                same.opens.clear();
                same.opens.putAll(n.opens);
                out.add(same);
                continue;
            }
            n.b = FlueGraph.build(cells, fronts, feeds, c -> opens.getOrDefault(c, false), ambient, kept);
            // Something changed: carry over each node's temperature, each pipe's flow (so it doesn't start
            // from still), and each gauge's chart, all by place.
            n.b.cellOf.forEach((node, c) -> {
                Double t = warm.get(c);
                if (t != null) n.b.net.warm(node, t);
            });
            dev.concord.sim.flows.Carry.flows(n.b.path, flows, n.b.net::flow);
            for (int[] a : probes(n)) {
                Readings r = charts.get(dev.concord.sim.flows.Carry.probe(n.b.cellOf, n.b.path, a[0], a[1]));
                if (r != null) n.readings.put((long) a[0] << 32 | (a[1] & 0xFFFFFFFFL), r);
            }
            out.add(n);
        }
        return out;
    }

    private static boolean loaded(ServerLevel level, Net n) {
        for (BlockPos f : n.fireboxes.values()) if (!level.isLoaded(f)) return false;
        for (long c : n.b.cellOf.values()) if (!level.isLoaded(pos(c))) return false;
        return true;
    }

    private static String signature(Map<Long, FlueGraph.Cell> cells, Map<Long, Long> fronts, Map<Long, Boolean> opens) {
        StringBuilder b = new StringBuilder();
        new java.util.TreeMap<>(cells).forEach((c, v) -> b.append(c).append(':').append(v.bore()).append('/').append(v.open()).append('/').append(v.sides()).append(';'));
        new java.util.TreeMap<>(fronts).forEach((f, m) -> b.append('F').append(f).append('>').append(m).append(';'));
        opens.forEach((c, open) -> {
            if (open) b.append('V').append(c).append(';');
        });
        return b.toString();
    }

    /**
     * Once a second, called by Heat before its own step: the networks looked over (built again where
     * something changed), then shown to whoever holds the gauge. Their second's flow is worked out by
     * {@link #spread}, each on its own tick of the second since heat's last step.
     */
    static void step(ServerLevel level) {
        stepNets(level);
        sendPlumes(level);
    }

    /**
     * Every tick (TickSchedule, before heat): the networks whose tick of the second this is are stepped
     * their second. A network reads its fires as heat's last step left them and what it gives is taken
     * up by heat's next, so which tick of the second it's stepped on makes no odds to either: all of
     * them on heat's own tick was 6 to 9 ms of it with twenty fires burning, and 19 at its worst.
     */
    public static void spread(ServerLevel level) {
        Grid g = GRIDS.get(level.dimension());
        if (g == null || g.nets == null || g.nets.isEmpty()) return;
        if (Heat.bodies(level).isEmpty() && !hasFeeds(level)) return;
        int tick = (int) Math.floorMod(level.getGameTime() - dev.concord.TickSchedule.HEAT.offset(), 20L);
        double hours = level.getGameTime() / 1000.0;
        for (Net n : List.copyOf(g.nets)) if (n.phase() == tick) stepNet(level, g, n, hours);
    }

    /** Players whose client has the visuals addon: they're sent the vents near them each second. */
    private static final Set<java.util.UUID> PLUMES = new HashSet<>();
    private static final int PLUME_RANGE = 128;
    /** °C a body's outside must pass for the air over it to shimmer. */
    private static final double HAZE_FROM = 60;

    public static void wantPlumes(ServerPlayer p) {
        PLUMES.add(p.getUUID());
    }

    /** This player's client has the visuals addon. */
    public static boolean wantsVisuals(ServerPlayer p) {
        return PLUMES.contains(p.getUUID());
    }

    /** Every vent breathing out near each player who wants them (see dev.concord.network.PlumesPayload). */
    private static void sendPlumes(ServerLevel level) {
        if (PLUMES.isEmpty()) return;
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer p : level.players()) if (PLUMES.contains(p.getUUID())) players.add(p);
        if (players.isEmpty()) return;
        List<dev.concord.network.PlumesPayload.Plume> all = new ArrayList<>();
        for (Net n : nets(level)) {
            var net = n.b.net;
            for (var e : n.b.vents.entrySet()) {
                double out = net.flow(e.getValue());
                if (out <= 1e-5) continue;
                List<Long> path = n.b.path.get(e.getValue());
                long from = path.get(0);
                int[] a = n.b.at.get(from);
                if (a == null) continue;
                BlockPos cell = pos(from), face = pos(e.getKey());
                Direction side = Direction.fromDelta(face.getX() - cell.getX(), face.getY() - cell.getY(), face.getZ() - cell.getZ());
                if (side == null || !level.isLoaded(cell)) continue;
                double bore = level.getBlockState(cell).getBlock() instanceof FlueBlock f ? f.bore() : 0.2;
                // The wind where it comes out: none breathing into a room.
                boolean in = Heat.indoors(level, face);
                double wind = in ? 0 : dev.concord.power.Winds.at(level, face.getX() + 0.5, face.getY() + 0.5, face.getZ() + 0.5);
                double bearing = in ? 0 : dev.concord.power.Winds.from(level, face.getX() + 0.5, face.getZ() + 0.5);
                all.add(new dev.concord.network.PlumesPayload.Plume(face, side.ordinal(), (float) (out * 1000),
                        (float) (net.temperature(a[0]) - 273.15), (float) net.smoke(a[0]), (float) bore, (float) wind, (float) bearing));
            }
        }
        // Hot bodies, by the heat of their outside (a firebox's shell, not its fire): warm enough to shimmer.
        List<dev.concord.network.PlumesPayload.Haze> hot = new ArrayList<>();
        for (BlockPos b : Heat.bodies(level)) {
            if (!level.isLoaded(b) || !(level.getBlockEntity(b) instanceof HeatBody body)) continue;
            double c = (body.shell() != null ? body.shell().temperature() : body.temperature()) - 273.15;
            if (c > HAZE_FROM) hot.add(new dev.concord.network.PlumesPayload.Haze(b, (float) c));
        }
        for (ServerPlayer p : players) {
            List<dev.concord.network.PlumesPayload.Plume> near = new ArrayList<>();
            for (var pl : all) if (pl.at().closerToCenterThan(p.position(), PLUME_RANGE)) near.add(pl);
            List<dev.concord.network.PlumesPayload.Haze> hazes = new ArrayList<>();
            for (var h : hot) if (h.at().closerToCenterThan(p.position(), PLUME_RANGE)) hazes.add(h);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new dev.concord.network.PlumesPayload(near, hazes));
        }
    }

    private static void index(Grid g, Net n) {
        for (long c : n.cells) g.byCell.put(c, n);
    }

    /** Every flue network's anchors: the loaded fireboxes among the heat bodies, in their order, then the creative gas feeds. */
    private static List<BlockPos> fireboxes(ServerLevel level, Set<Long> within) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos f : Heat.bodies(level)) if (within == null || within.contains(cell(f))) out.add(f);
        Set<BlockPos> feeds = FEEDS.get(level.dimension());
        if (feeds != null) {
            List<BlockPos> sorted = new ArrayList<>(feeds);
            sorted.sort(java.util.Comparator.comparingLong(BlockPos::asLong)); // a fixed order, so the same network comes of the same blocks
            for (BlockPos f : sorted) if (within == null || within.contains(cell(f))) out.add(f);
        }
        return out;
    }

    /** Every network in the level built again from every firebox. */
    private static void rebuildAll(ServerLevel level, Grid g) {
        g.dirty.clear();
        g.stale.clear();
        g.nets = new ArrayList<>(build(level, fireboxes(level, null), g.nets == null ? List.of() : g.nets));
        g.byCell.clear();
        for (Net n : g.nets) index(g, n);
        g.built = level.getGameTime();
    }

    /**
     * Only what the changes touched (sim/flows/Rebuilds): the networks at each changed place and beside
     * it, those that asked, and every network sharing a stretch of joined cells with them, flooded again
     * from the fireboxes in that stretch. That's what a level-wide rebuild would make of it: no flood
     * from outside it comes in.
     */
    private static void rebuildChanged(ServerLevel level, Grid g) {
        FlueFlood.World world = world(level);
        dev.concord.sim.flows.Rebuilds.Plan<Net> plan = dev.concord.sim.flows.Rebuilds.plan(g.dirty, g.stale, g.byCell::get, n -> n.cells,
                seeds -> FlueFlood.reach(seeds, world, MAX_REACH), MAX_REACH);
        g.dirty.clear();
        g.stale.clear(); // only ever networks of the current list: every rebuild empties it
        if (plan == null) {
            rebuildAll(level, g);
            return;
        }
        if (plan.taken().isEmpty() && plan.reach().isEmpty()) return;
        List<Net> old = new ArrayList<>();
        for (Net n : g.nets) if (plan.taken().contains(n)) old.add(n);
        g.nets.removeIf(plan.taken()::contains);
        for (Net n : old) for (long c : n.cells) g.byCell.remove(c, n);
        for (Net n : build(level, fireboxes(level, plan.reach()), old)) {
            g.nets.add(n);
            index(g, n);
        }
    }

    private static void stepNets(ServerLevel level) {
        Grid g = grid(level);
        if (g.nets == null || level.getGameTime() - g.built > REBUILD) dev.concord.TickSchedule.timed("flues: all built again", () -> rebuildAll(level, g));
        else if (!g.dirty.isEmpty() || !g.stale.isEmpty()) dev.concord.TickSchedule.timed("flues: some built again", () -> rebuildChanged(level, g));
        List<Net> nets = g.nets;
        Set<BlockPos> flued = new HashSet<>();
        for (Net n : nets) flued.addAll(n.fireboxes.values());
        for (BlockPos f : Heat.bodies(level)) {
            if (!flued.contains(f) && level.isLoaded(f) && level.getBlockEntity(f) instanceof FlueFire fb) fb.noFlue();
        }
    }

    /** A network's second: its fires set, its gas stepped, what it carried told to its fires, the rooms and the outside. */
    private static void stepNet(ServerLevel level, Grid g, Net n, double hours) {
        {
            var net = n.b.net;
            double cp = net.fluid().specificHeat();
            // Any of it unloaded: it waits as it is (asking an unloaded chunk for a block loads it).
            if (!loaded(level, n)) return;
            boolean gone = false;
            for (var e : n.fireboxes.entrySet()) {
                if (!(level.getBlockEntity(e.getValue()) instanceof FlueFire fb)) {
                    gone = true;
                    continue;
                }
                n.b.fire(e.getKey(), fb.temperature(), fb.flueFuel());
                net.minorLoss(n.b.grate.get(e.getKey()), fb.inletLoss());
                net.boost(n.b.grate.get(e.getKey()), fb.inletBlown());
                net.minorLoss(n.b.mouth.get(e.getKey()), fb.mouthLoss());
            }
            for (BlockPos f : n.feeds.values()) if (!gasFeed(level, f)) gone = true;
            if (gone) g.stale.add(n);
            // Pipe walls lose heat to the room they're in, or the outside; against a boiler, to its water.
            boolean timing = dev.concord.TickSchedule.measuring();
            long t0 = timing ? System.nanoTime() : 0;
            Map<Integer, dev.concord.steam.BoilerBlockEntity> boilers = new HashMap<>();
            for (var e : n.b.cellOf.entrySet()) {
                var b = againstBoiler(level, e.getValue());
                if (b != null) boilers.put(e.getKey(), b);
            }
            // Scale on a boiler's plates keeps a flue's heat out of its water as it does a fire's.
            Map<Integer, Double> lost = n.b.walls(node -> boilers.containsKey(node) ? BOILER_U * boilers.get(node).contact() / Heat.CONTACT : WALL_U,
                    node -> boilers.containsKey(node) ? boilers.get(node).drum().kelvin() : Heat.roomTemperature(level, pos(n.b.cellOf.get(node))));
            long t1 = timing ? System.nanoTime() : 0;
            for (int i = 0; i < SUBSTEPS; i++) n.b.step(1.0 / SUBSTEPS);
            if (timing) {
                dev.concord.TickSchedule.spent("flues: walls", t1 - t0);
                dev.concord.TickSchedule.spent("flues: solved", System.nanoTime() - t1);
            }
            lost.forEach((node, w) -> {
                var b = boilers.get(node);
                if (b != null) b.flue(w);
                else Heat.vent(level, pos(n.b.cellOf.get(node)), 0, w);
            });
            for (var e : n.fireboxes.entrySet()) {
                if (!(level.getBlockEntity(e.getValue()) instanceof FlueFire fb)) continue;
                int node = n.b.firebox.get(e.getKey());
                double in = net.flow(n.b.grate.get(e.getKey()));
                int[] over = null;
                for (Direction d : Direction.values()) {
                    if (over == null && joins(level, e.getValue(), e.getValue().relative(d))) over = n.b.at.get(cell(e.getValue().relative(d)));
                }
                // What its node's gas took from it over the second, as W/K above the outside air (what Heat links it by).
                double above = fb.temperature() - Heat.ambient(level, e.getValue());
                double exhaust = above > 1 ? Math.max(0, n.b.given(e.getKey())) / above : Math.max(0, in) * cp;
                fb.flue(in, -net.gauge(node), over == null ? fb.temperature() : net.temperature(over[0]), exhaust);
                fb.outlet(!n.b.vents.isEmpty() || !n.feeds.isEmpty());
                // Drawing down: the fire's gas comes out of the grate into the room; pushed past the
                // outside's pressure (blown harder than the flue carries), out round its door.
                // All of the second's, however the step was split (a puffing fire's last instant isn't its second).
                int grate = n.b.grate.get(e.getKey()), mouth = n.b.mouth.get(e.getKey());
                double[] down = n.b.passed(grate, false), round = n.b.passed(mouth, true);
                n.b.passed(grate, true);
                n.b.passed(mouth, false);
                let(level, e.getValue(), down[0] + round[0], down[1] + round[1], n.b.carried(grate) + n.b.carried(mouth), cp, net.ambient());
            }
            for (var e : n.b.vents.entrySet()) {
                double[] out = n.b.passed(e.getValue(), true);
                n.b.passed(e.getValue(), false);
                let(level, pos(e.getKey()), out[0], out[1], n.b.carried(e.getValue()), cp, net.ambient());
            }
            for (int[] a : new HashSet<>(probes(n))) {
                long key = (long) a[0] << 32 | (a[1] & 0xFFFFFFFFL);
                n.readings.computeIfAbsent(key, k -> new Readings(4)).add(hours, net.gauge(a[0]),
                        a[1] < 0 ? 0 : Math.abs(net.flow(a[1])) * 1000, net.temperature(a[0]) - 273.15, net.smoke(a[0]) * 100);
            }
        }
    }

    /**
     * A second's gas let out at a place: kg of it, the smoke in it, and the heat it carried above the
     * outside's air (J). A room gets it as heat above its own air, which is what the gas gives up there.
     */
    private static void let(ServerLevel level, BlockPos p, double kg, double smoke, double joules, double cp, double outside) {
        if (kg <= 0) return;
        Heat.vent(level, p, smoke, joules - kg * cp * (Heat.roomTemperature(level, p) - outside));
    }

    /** How far the flue view reaches (blocks), and at most how many steps it sends. */
    private static final int VIEW_RANGE = 48, VIEW_MAX = 2048;
    private static final Set<java.util.UUID> PINNED = new HashSet<>();

    /** Sneak-use with the gauge: the flue view stays up with the gauge put away, until done again. Whether it's on now. */
    public static boolean togglePin(ServerPlayer p) {
        if (PINNED.remove(p.getUUID())) return false;
        PINNED.add(p.getUUID());
        return true;
    }

    private static boolean holding(ServerPlayer p) {
        return p.getMainHandItem().is(dev.concord.ConcordRegistry.PRESSURE_GAUGE.get()) || p.getOffhandItem().is(dev.concord.ConcordRegistry.PRESSURE_GAUGE.get());
    }

    /** Players holding the gauge (or pinned): every flue step around them, with its pipe's readings. */
    /** Sends the flue view (flues and liquid pipes) to whoever holds the gauge or has it pinned; once a second, from Liquids. */
    public static void sendView(ServerLevel level) {
        List<Net> nets = nets(level);
        for (ServerPlayer p : level.players()) {
            boolean pinned = PINNED.contains(p.getUUID());
            if (!holding(p) && !pinned) continue;
            List<dev.concord.network.FlueViewPayload.Step> out = new ArrayList<>();
            List<dev.concord.network.FlueViewPayload.Joint> joints = new ArrayList<>();
            for (Net n : nets) {
                boolean near = false;
                for (long c : n.b.cellOf.values()) if (pos(c).closerThan(p.blockPosition(), VIEW_RANGE)) {
                    near = true;
                    break;
                }
                if (!near) continue;
                var net = n.b.net;
                for (var e : n.b.path.entrySet()) {
                    int pipe = e.getKey();
                    List<Long> path = e.getValue();
                    int a = net.from(pipe), b = net.to(pipe);
                    double flow = net.flow(pipe);
                    int up = flow >= 0 ? a : b;
                    boolean opening = n.b.vents.containsValue(pipe) || n.b.mouth.containsValue(pipe);
                    // A vent's or a mouth's far end is the open air (0 by definition): show the pipe's own end, as the gauge does.
                    double pa = opening ? net.gauge(a) : (net.gauge(a) + net.gauge(b)) / 2;
                    var v = new dev.concord.network.FlueViewPayload.Values((float) pa, (float) (flow * 1000),
                            (float) (net.temperature(up) - 273.15), (float) (net.smoke(up) * 100), 0f);
                    boolean vent = opening;
                    for (int i = 0; i + 1 < path.size() && out.size() < VIEW_MAX; i++) {
                        out.add(new dev.concord.network.FlueViewPayload.Step(pos(path.get(i)), pos(path.get(i + 1)), v,
                                i == (path.size() - 2) / 2, vent));
                    }
                }
            }
            dev.concord.liquid.LiquidReadouts.view(level, p.blockPosition(), VIEW_RANGE, VIEW_MAX, out, joints);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new dev.concord.network.FlueViewPayload(out, joints, pinned));
        }
    }

    private static List<int[]> probes(Net n) {
        Map<Long, int[]> out = new HashMap<>();
        n.b.firebox.forEach((c, node) -> out.put((long) node << 32 | (n.b.grate.get(c) & 0xFFFFFFFFL), new int[]{node, n.b.grate.get(c)}));
        for (int[] a : n.b.at.values()) out.put((long) a[0] << 32 | (a[1] & 0xFFFFFFFFL), a);
        return new ArrayList<>(out.values());
    }

    /** The network and probe (node, pipe) a flue block reads as, or null. */
    private static Object[] find(ServerLevel level, BlockPos pos) {
        for (Net n : nets(level)) {
            int[] a = n.b.at.get(cell(pos));
            if (a != null) return new Object[]{n, a};
        }
        return null;
    }

    /** What the pressure gauge shows above the hotbar: a flue's pressure and flow, a firebox's draught, else the air's smoke. */
    private static void readout(ServerPlayer player) {
        if (!player.getMainHandItem().is(dev.concord.ConcordRegistry.PRESSURE_GAUGE.get())
                && !player.getOffhandItem().is(dev.concord.ConcordRegistry.PRESSURE_GAUGE.get())) return;
        if (!(player.level() instanceof ServerLevel level)) return;
        HitResult hit = player.pick(player.blockInteractionRange(), 1, false);
        Component line;
        if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos p = bh.getBlockPos();
            Component name = level.getBlockState(p).getBlock().getName();
            Object[] f = find(level, p);
            Component liquid = dev.concord.liquid.LiquidReadouts.reading(level, p, name);
            if (liquid != null) {
                line = liquid;
            } else if (level.getBlockEntity(p) instanceof dev.concord.block.BlowerBlockEntity blower) {
                line = Component.translatable(blower.firebox() != null ? "concord.gauge.blower" : "concord.gauge.blower_idle", name, fmt(blower.pascals()));
            } else if (level.getBlockEntity(p) instanceof FireboxBlockEntity fb) {
                line = fb.flued() ? Component.translatable("concord.gauge.draught", name, fmt(fb.draught()))
                        : Component.translatable("concord.gauge.no_flue", name);
            } else if (f != null) {
                var net = ((Net) f[0]).b.net;
                int[] a = (int[]) f[1];
                line = Component.translatable("concord.gauge.flue", name, fmt(net.gauge(a[0])),
                        String.format(Locale.ROOT, "%.1f", a[1] < 0 ? 0 : Math.abs(net.flow(a[1])) * 1000));
            } else if (flue(level.getBlockState(p))) {
                line = Component.translatable("concord.gauge.still", name);
            } else {
                line = air(level, player.blockPosition().above());
            }
        } else {
            line = air(level, player.blockPosition().above());
        }
        player.displayClientMessage(line, true);
    }

    private static Component air(ServerLevel level, BlockPos at) {
        if (!Heat.indoors(level, at)) return Component.translatable("concord.gauge.outside");
        return Component.translatable("concord.gauge.smoke", String.format(Locale.ROOT, "%.1f", Heat.smoke(level, at) * 100));
    }

    private static String fmt(double pa) {
        return String.format(Locale.ROOT, "%.0f", pa);
    }

    /** Whether the pressure gauge has something to show for a block (a firebox with a flue, or a flue in a network). */
    public static boolean reads(ServerLevel level, BlockPos pos) {
        if (dev.concord.liquid.LiquidReadouts.reads(level, pos)) return true;
        return find(level, pos) != null || (level.getBlockEntity(pos) instanceof FireboxBlockEntity fb && fb.flued());
    }

    /** A flue's or firebox's gas readings for the gauge's popup (null if it has none). */
    public static HeatReadingPayload reading(ServerLevel level, BlockPos pos, boolean open) {
        Object[] f = find(level, pos);
        if (f == null && level.getBlockEntity(pos) instanceof FireboxBlockEntity) {
            for (Net n : nets(level)) {
                Integer node = n.b.firebox.get(cell(pos));
                if (node != null) f = new Object[]{n, new int[]{node, n.b.grate.get(cell(pos))}};
            }
        }
        if (f == null) return null;
        Net n = (Net) f[0];
        int[] a = (int[]) f[1];
        var net = n.b.net;
        List<Float> nums = List.of((float) net.gauge(a[0]), (float) (a[1] < 0 ? 0 : Math.abs(net.flow(a[1])) * 1000),
                (float) (net.temperature(a[0]) - 273.15), (float) (net.smoke(a[0]) * 100));
        Readings r = n.readings.get((long) a[0] << 32 | (a[1] & 0xFFFFFFFFL));
        List<HeatReadingPayload.Series> series = new ArrayList<>();
        if (r != null) {
            float[][] h = r.snapshot();
            series.add(Heat.line("pressure", 0xFF7FB4FF, "Pa", h[0], h[1]));
            series.add(Heat.line("flow", 0xFFB0E0B0, "g/s", h[0], h[2]));
        }
        return new HeatReadingPayload(pos, level.getBlockState(pos).getBlock().getDescriptionId(), HeatReadingPayload.GAS, nums, series, open);
    }

    public static void sendReading(ServerPlayer player, ServerLevel level, BlockPos pos, boolean open) {
        var r = reading(level, pos, open);
        if (r == null) r = dev.concord.liquid.LiquidReadouts.gauge(level, pos, open);
        if (r != null) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, r);
    }
}
