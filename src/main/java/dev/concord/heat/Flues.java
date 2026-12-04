package dev.concord.heat;

import dev.concord.block.FireboxBlockEntity;
import dev.concord.block.FlueBlock;
import dev.concord.block.FluePortBlock;
import dev.concord.network.HeatReadingPayload;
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
 * the room's air in, and what comes through the grate is the fire's air for the next second. A pipe's
 * wall loses heat to the room it's in (or outside); a vent indoors lets its gas, smoke and heat into
 * the room. Networks are rebuilt when a flue changes (and every 30 s), keeping each node's
 * temperature. Numbers are placeholders until balancing.
 */
public final class Flues {
    private Flues() {
    }

    /** W/m²K through a pipe's wall (lagged iron in still air; bare would be about 8 and kill the draught in a few metres). */
    private static final double WALL_U = 2;
    private static final int MAX_CELLS = 1024, SUBSTEPS = 4;
    private static final long REBUILD = 600;

    private static final class Net {
        FlueGraph.Built b;
        /** What it was built from: the same means the old network carries on untouched. */
        String sig = "";
        Map<Long, BlockPos> fireboxes = new HashMap<>();
        /** Readings by node and pipe: game hours, Pa, g/s, °C, smoke %. */
        final Map<Long, Readings> readings = new HashMap<>();
    }

    private static final Map<ResourceKey<Level>, List<Net>> NETS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Long> BUILT = new HashMap<>();
    /** Every cell a flue's end was asked about at the last build, and whether it was open then. */
    private static final Map<ResourceKey<Level>, Map<Long, Boolean>> WATCH = new HashMap<>();

    public static void touched(Level level) {
        if (!level.isClientSide) BUILT.remove(level.dimension());
    }

    /** A block beside a flue changed: only a cell a flue's end opens into, going from open to shut or back, rebuilds. */
    public static void neighbour(Level level, BlockPos at, BlockState now) {
        if (level.isClientSide) return;
        Map<Long, Boolean> m = WATCH.get(level.dimension());
        Boolean was = m == null ? null : m.get(cell(at));
        if (was != null && was == now.isCollisionShapeFullBlock(level, at)) touched(level);
    }

    static void clear() {
        NETS.clear();
        BUILT.clear();
        WATCH.clear();
    }

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p && p.tickCount % 10 == 0) readout(p);
        });
    }

    private static long cell(BlockPos p) {
        return FlueGraph.pack(p.getX(), p.getY(), p.getZ());
    }

    private static BlockPos pos(long c) {
        return new BlockPos(FlueGraph.x(c), FlueGraph.y(c), FlueGraph.z(c));
    }

    private static boolean flue(BlockState s) {
        return s.getBlock() instanceof FlueBlock || s.getBlock() instanceof FluePortBlock;
    }

    private static FlueGraph.Cell cellAt(ServerLevel level, BlockPos p, BlockState s) {
        if (s.getBlock() instanceof FlueBlock f) return new FlueGraph.Cell(f.bore(), s.getValue(FlueBlock.DAMPER) / 4.0);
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

    /** Every firebox with a flue beside it and what's joined to it, as networks; temperatures carried over from the old ones. */
    private static List<Net> build(ServerLevel level, List<Net> old) {
        Map<Long, Double> warm = new HashMap<>();
        Map<String, Double> flows = new HashMap<>();
        Map<String, Net> bySig = new HashMap<>();
        if (old != null) {
            for (Net n : old) {
                bySig.put(n.sig, n);
                n.b.cellOf.forEach((node, c) -> warm.put(c, n.b.net.temperature(node)));
                n.b.path.forEach((pipe, path) -> flows.put(path.get(0) + ">" + path.get(path.size() - 1), n.b.net.flow(pipe)));
            }
        }
        List<Net> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Map<Long, Boolean> watch = new HashMap<>();
        WATCH.put(level.dimension(), watch);
        for (BlockPos f : Heat.bodies(level)) {
            if (!level.isLoaded(f) || !(level.getBlockEntity(f) instanceof FireboxBlockEntity)) continue;
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            for (Direction d : Direction.values()) {
                BlockPos q = f.relative(d);
                if (level.isLoaded(q) && joins(level, f, q) && flue(level.getBlockState(q)) && seen.add(cell(q))) queue.add(q);
            }
            if (queue.isEmpty()) continue;
            Map<Long, FlueGraph.Cell> cells = new HashMap<>();
            Map<Long, BlockPos> fires = new HashMap<>();
            Map<Long, Long> fronts = new HashMap<>();
            while (!queue.isEmpty() && cells.size() < MAX_CELLS) {
                BlockPos p = queue.poll();
                BlockState s = level.getBlockState(p);
                cells.put(cell(p), cellAt(level, p, s));
                for (Direction d : Direction.values()) {
                    BlockPos q = p.relative(d);
                    if (!level.isLoaded(q)) continue;
                    BlockState o = level.getBlockState(q);
                    if (level.getBlockEntity(q) instanceof FireboxBlockEntity) {
                        if (joins(level, q, p)) {
                            fires.put(cell(q), q.immutable());
                            fronts.put(cell(q), cell(front(level, q)));
                        }
                    } else if (flue(o) && seen.add(cell(q))) {
                        queue.add(q.immutable());
                    }
                }
            }
            double ambient = Heat.ambient(level, f);
            Net n = new Net();
            n.fireboxes = fires;
            n.b = FlueGraph.build(cells, fronts, c -> {
                BlockPos q = pos(c);
                if (!level.isLoaded(q)) return false;
                boolean open = !level.getBlockState(q).isCollisionShapeFullBlock(level, q);
                watch.put(c, open);
                return open;
            }, ambient);
            n.sig = signature(cells, fronts, n.b.vents.keySet());
            Net same = bySig.get(n.sig);
            if (same != null) {
                out.add(same); // nothing changed: keep it running as it was
                continue;
            }
            // Something changed: carry over each node's temperature and each pipe's flow, so it doesn't start from still.
            n.b.cellOf.forEach((node, c) -> {
                Double t = warm.get(c);
                if (t != null) n.b.net.warm(node, t);
            });
            n.b.path.forEach((pipe, path) -> {
                Double q = flows.get(path.get(0) + ">" + path.get(path.size() - 1));
                if (q != null) n.b.net.flow(pipe, q);
            });
            out.add(n);
        }
        return out;
    }

    private static boolean loaded(ServerLevel level, Net n) {
        for (BlockPos f : n.fireboxes.values()) if (!level.isLoaded(f)) return false;
        for (long c : n.b.cellOf.values()) if (!level.isLoaded(pos(c))) return false;
        return true;
    }

    private static String signature(Map<Long, FlueGraph.Cell> cells, Map<Long, Long> fronts, Set<Long> vents) {
        StringBuilder b = new StringBuilder();
        new java.util.TreeMap<>(cells).forEach((c, v) -> b.append(c).append(':').append(v.bore()).append('/').append(v.open()).append(';'));
        new java.util.TreeMap<>(fronts).forEach((f, m) -> b.append('F').append(f).append('>').append(m).append(';'));
        new java.util.TreeSet<>(vents).forEach(v -> b.append('V').append(v).append(';'));
        return b.toString();
    }

    /** Steps every network a second, then shows them to whoever holds the gauge; called by Heat before its own step. */
    static void step(ServerLevel level) {
        stepNets(level);
    }

    private static void stepNets(ServerLevel level) {
        Long at = BUILT.get(level.dimension());
        List<Net> nets = NETS.get(level.dimension());
        if (at == null || level.getGameTime() - at > REBUILD || nets == null) {
            nets = build(level, nets);
            NETS.put(level.dimension(), nets);
            BUILT.put(level.dimension(), level.getGameTime());
        }
        double hours = level.getGameTime() / 1000.0;
        Set<BlockPos> flued = new HashSet<>();
        for (Net n : nets) flued.addAll(n.fireboxes.values());
        for (BlockPos f : Heat.bodies(level)) {
            if (!flued.contains(f) && level.isLoaded(f) && level.getBlockEntity(f) instanceof FireboxBlockEntity fb) fb.noFlue();
        }
        for (Net n : nets) {
            var net = n.b.net;
            // Any of it unloaded: it waits as it is (asking an unloaded chunk for a block loads it).
            if (!loaded(level, n)) continue;
            boolean gone = false;
            for (var e : n.fireboxes.entrySet()) {
                if (!(level.getBlockEntity(e.getValue()) instanceof FireboxBlockEntity fb)) {
                    gone = true;
                    continue;
                }
                int node = n.b.firebox.get(e.getKey());
                net.holdTemperature(node, fb.temperature());
                net.source(node, fb.burning() * (1 - fb.spill()), fb.temperature(), 1);
                double open = Math.max(0.1, 1 - fb.choke());
                net.minorLoss(n.b.grate.get(e.getKey()), FlueGraph.GRATE_LOSS / (open * open));
                net.boost(n.b.grate.get(e.getKey()), fb.blown());
            }
            if (gone) touched(level);
            // Pipe walls lose heat to the room they're in, or the outside.
            // Gas flowing through a stretch of wall cools exponentially towards what's outside it
            // (worked out exactly, so it's stable however short the stretch); still gas only by what it holds.
            Map<Integer, Double> through = new HashMap<>();
            for (int i = 0; i < net.pipes(); i++) {
                double f = Math.abs(net.flow(i)) / 2;
                through.merge(net.from(i), f, Double::sum);
                through.merge(net.to(i), f, Double::sum);
            }
            Map<Integer, Double> lost = new HashMap<>();
            n.b.wall.forEach((node, area) -> {
                BlockPos p = pos(n.b.cellOf.get(node));
                double excess = net.temperature(node) - Heat.roomTemperature(level, p), flow = through.getOrDefault(node, 0.0) * 1005;
                double ua = WALL_U * area, held = net.mass(node) * 1005;
                // Gas going through, and what the stretch holds: either way never more than it has above its surroundings.
                double w = excess * Math.max(flow > 0 ? flow * (1 - Math.exp(-ua / flow)) : 0, held > 0 ? held * (1 - Math.exp(-ua / held)) : 0);
                net.heat(node, -w);
                lost.put(node, w);
            });
            for (int i = 0; i < SUBSTEPS; i++) net.step(1.0 / SUBSTEPS);
            lost.forEach((node, w) -> Heat.vent(level, pos(n.b.cellOf.get(node)), 0, w));
            for (var e : n.fireboxes.entrySet()) {
                if (!(level.getBlockEntity(e.getValue()) instanceof FireboxBlockEntity fb)) continue;
                int node = n.b.firebox.get(e.getKey());
                double in = net.flow(n.b.grate.get(e.getKey()));
                int[] over = null;
                for (Direction d : Direction.values()) {
                    if (over == null && joins(level, e.getValue(), e.getValue().relative(d))) over = n.b.at.get(cell(e.getValue().relative(d)));
                }
                fb.flue(in, -net.gauge(node), over == null ? fb.temperature() : net.temperature(over[0]));
                // Drawing down: the fire's gas comes out of the grate into the room; pushed past the
                // outside's pressure (blown harder than the flue carries), out round its door.
                double out = Math.max(0, -in) + Math.max(0, net.flow(n.b.mouth.get(e.getKey())));
                if (out > 0) Heat.vent(level, e.getValue(), out * net.smoke(node), out * 1005 * (net.temperature(node) - Heat.roomTemperature(level, e.getValue())));
            }
            for (var e : n.b.vents.entrySet()) {
                double out = net.flow(e.getValue());
                if (out <= 0) continue;
                int from = -1;
                for (var a : n.b.at.values()) if (a[1] == e.getValue()) {
                    from = a[0];
                    break;
                }
                if (from < 0) continue;
                BlockPos p = pos(e.getKey());
                Heat.vent(level, p, out * net.smoke(from), out * 1005 * (net.temperature(from) - Heat.roomTemperature(level, p)));
            }
            for (int[] a : new HashSet<>(probes(n))) {
                long key = (long) a[0] << 32 | (a[1] & 0xFFFFFFFFL);
                n.readings.computeIfAbsent(key, k -> new Readings(4)).add(hours, net.gauge(a[0]),
                        a[1] < 0 ? 0 : Math.abs(net.flow(a[1])) * 1000, net.temperature(a[0]) - 273.15, net.smoke(a[0]) * 100);
            }
        }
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
        List<Net> nets = NETS.getOrDefault(level.dimension(), List.of());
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
            dev.concord.liquid.Liquids.view(level, p.blockPosition(), VIEW_RANGE, VIEW_MAX, out, joints);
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
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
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
            Component liquid = dev.concord.liquid.Liquids.reading(level, p, name);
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
        if (dev.concord.liquid.Liquids.reads(level, pos)) return true;
        return find(level, pos) != null || (level.getBlockEntity(pos) instanceof FireboxBlockEntity fb && fb.flued());
    }

    /** A flue's or firebox's gas readings for the gauge's popup (null if it has none). */
    public static HeatReadingPayload reading(ServerLevel level, BlockPos pos, boolean open) {
        Object[] f = find(level, pos);
        if (f == null && level.getBlockEntity(pos) instanceof FireboxBlockEntity) {
            for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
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
        if (r == null) r = dev.concord.liquid.Liquids.gauge(level, pos, open);
        if (r != null) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, r);
    }
}
