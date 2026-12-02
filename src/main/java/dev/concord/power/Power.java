package dev.concord.power;

import dev.concord.ConcordRegistry;
import dev.concord.network.StressPayload;
import dev.concord.sim.kinetics.Kinetics;
import dev.concord.sim.kinetics.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The rotational networks of each level, built from kinetic blocks. A change (a part placed,
 * broken, loaded or unloaded) marks its place; next tick the networks round it are taken apart
 * and flooded again from there (only what changed is rebuilt), keeping each part's speed. Every
 * tick each network takes one step; a few times a second parts' speeds go to their block entities,
 * the most strained part of each network is checked against its rating (it breaks past it), and a
 * player holding the tachometer gets the loads of the networks around them.
 *
 * <p>Links: an axle out of a face meets an axle out of the face opposite (same speed about the
 * axis; a gearbox turns each face's axle at its own speed, minus on the faces facing negatively).
 * Cogwheels on the same axis mesh: small with small side by side (-1), large with small corner
 * to corner (-2, the small turning twice as fast), large with large two apart (-1).
 */
public final class Power {
    public static final double DT = 0.05;
    private static final int SYNC = 2, CHECK = 10, STRESS = 10, STRESS_RANGE = 32, STRESS_MAX = 4096;

    private static final class Grid {
        final Map<Long, Network> byPos = new HashMap<>();
        final Set<Network> nets = new LinkedHashSet<>();
        final Set<Long> dirty = new HashSet<>();
    }

    private static final Map<ResourceKey<Level>, Grid> GRIDS = new HashMap<>();
    /** Players who've pinned the stress view: they get it with the tachometer put away. */
    private static final Set<java.util.UUID> PINNED = new HashSet<>();

    /** Pins the stress view for a player, or unpins it; answers whether it's pinned now. */
    public static boolean togglePin(ServerPlayer p) {
        if (PINNED.remove(p.getUUID())) return false;
        PINNED.add(p.getUUID());
        return true;
    }

    private Power() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) tick(sl);
        });
        bus.addListener(ServerStoppedEvent.class, e -> {
            GRIDS.clear();
            PINNED.clear();
        });
    }

    private static Grid grid(Level level) {
        return GRIDS.computeIfAbsent(level.dimension(), k -> new Grid());
    }

    /** Something kinetic at pos changed: rebuild round it next tick. */
    public static void changed(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        grid(level).dirty.add(pos.asLong());
    }

    /** A part's numbers changed (a load set, water on a wheel): the network takes them as they are, no rebuild. */
    public static void update(ServerLevel level, BlockPos pos, Kinetics.Part part) {
        Network n = networkAt(level, pos);
        if (n != null) n.update(part);
    }

    /** The network a part is in, if any. */
    public static Network networkAt(Level level, BlockPos pos) {
        Grid g = GRIDS.get(level.dimension());
        return g == null ? null : g.byPos.get(pos.asLong());
    }

    // ---- links ----

    /** The speed of the axle out of this face as a multiple of the part's own. */
    private static double axleFactor(KineticBlock b, BlockState s, Direction face) {
        if (b.axis(s) != null) return 1;
        return face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
    }

    private static KineticBlock kinetic(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return null;
        return level.getBlockState(pos).getBlock() instanceof KineticBlock k ? k : null;
    }

    /** The links from a part to its neighbours (each as speed(neighbour) = ratio × speed(this)). */
    static List<Kinetics.Link> links(ServerLevel level, BlockPos pos) {
        List<Kinetics.Link> out = new ArrayList<>();
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof KineticBlock b)) return out;
        long id = pos.asLong();
        for (Direction f : Direction.values()) {
            if (!b.axle(s, f)) continue;
            BlockPos np = pos.relative(f);
            KineticBlock nb = kinetic(level, np);
            if (nb == null) continue;
            BlockState ns = level.getBlockState(np);
            if (!nb.axle(ns, f.getOpposite())) continue;
            out.add(new Kinetics.Link(id, np.asLong(), axleFactor(b, s, f) / axleFactor(nb, ns, f.getOpposite())));
        }
        Direction.Axis axis = b.axis(s);
        if (b.gear() == KineticBlock.Gear.NONE || axis == null) return out;
        for (int[] d : PLANE) {
            int a = d[0], c = d[1];
            boolean orth = Math.abs(a) + Math.abs(c) == 1, diag = Math.abs(a) == 1 && Math.abs(c) == 1,
                    far = Math.abs(a) + Math.abs(c) == 2 && (a == 0 || c == 0);
            BlockPos np = Cogs.offset(pos, axis, a, c);
            KineticBlock nb = kinetic(level, np);
            if (nb == null) continue;
            BlockState ns = level.getBlockState(np);
            if (nb.axis(ns) != axis) continue;
            KineticBlock.Gear g = b.gear(), ng = nb.gear();
            double ratio = 0;
            if (g == KineticBlock.Gear.SMALL && ng == KineticBlock.Gear.SMALL && orth) ratio = -1;
            else if (g == KineticBlock.Gear.LARGE && ng == KineticBlock.Gear.SMALL && diag) ratio = -2;
            else if (g == KineticBlock.Gear.SMALL && ng == KineticBlock.Gear.LARGE && diag) ratio = -0.5;
            else if (g == KineticBlock.Gear.LARGE && ng == KineticBlock.Gear.LARGE && far) ratio = -1;
            if (ratio != 0) out.add(new Kinetics.Link(id, np.asLong(), ratio));
        }
        return out;
    }

    private static final int[][] PLANE = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}};

    // ---- the tick ----

    private static void tick(ServerLevel level) {
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return;
        rebuild(level, g);
        long now = level.getGameTime();
        for (Network n : g.nets) n.step(DT);
        if (now % SYNC == 0) sync(level, g);
        if (now % CHECK == 0) check(level, g);
        if (now % STRESS == 0) stress(level, g);
    }

    private static void rebuild(ServerLevel level, Grid g) {
        if (g.dirty.isEmpty()) return;
        Set<Long> seeds = new HashSet<>(g.dirty);
        g.dirty.clear();
        Set<Network> touched = new HashSet<>();
        for (long s : seeds) {
            BlockPos p = BlockPos.of(s);
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, -2, -2), p.offset(2, 2, 2))) {
                Network n = g.byPos.get(q.asLong());
                if (n != null) touched.add(n);
            }
        }
        Map<Long, Double> was = new HashMap<>();
        for (Network n : touched) {
            for (long id : n.ids()) {
                was.put(id, n.speed(id));
                seeds.add(id);
                g.byPos.remove(id);
            }
            g.nets.remove(n);
        }
        Map<Long, Kinetics.Part> parts = new LinkedHashMap<>();
        Map<String, Kinetics.Link> links = new LinkedHashMap<>();
        for (long s : seeds) {
            if (parts.containsKey(s)) continue;
            ArrayDeque<Long> queue = new ArrayDeque<>();
            queue.add(s);
            while (!queue.isEmpty()) {
                long id = queue.poll();
                if (parts.containsKey(id)) continue;
                BlockPos p = BlockPos.of(id);
                KineticBlock b = kinetic(level, p);
                if (b == null) continue;
                parts.put(id, b.part(level, p, level.getBlockState(p)));
                for (Kinetics.Link l : links(level, p)) {
                    String key = Math.min(l.a(), l.b()) + ":" + Math.max(l.a(), l.b());
                    links.putIfAbsent(key, l);
                    if (!parts.containsKey(l.b())) queue.add(l.b());
                }
            }
        }
        for (Network n : Kinetics.build(parts.values(), links.values())) {
            boolean seeded = false;
            for (long id : n.ids()) {
                if (was.containsKey(id)) {
                    n.seed(id, was.get(id));
                    seeded = true;
                    break;
                }
            }
            if (!seeded) {
                for (long id : n.ids()) {
                    if (level.getBlockEntity(BlockPos.of(id)) instanceof KineticBlockEntity be && be.speed() != 0) {
                        n.seed(id, be.speed());
                        break;
                    }
                }
            }
            g.nets.add(n);
            for (long id : n.ids()) g.byPos.put(id, n);
        }
    }

    private static void sync(ServerLevel level, Grid g) {
        for (Network n : g.nets) {
            for (long id : n.ids()) {
                if (level.getBlockEntity(BlockPos.of(id)) instanceof KineticBlockEntity be) be.sync((float) n.speed(id));
            }
        }
    }

    /** The most strained part of each network past its rating breaks (one a network a check; the rest rebuild). */
    private static void check(ServerLevel level, Grid g) {
        List<Network.Strain> broken = new ArrayList<>();
        for (Network n : g.nets) {
            Network.Strain s = n.worst();
            if (s != null && s.breaks()) broken.add(s);
        }
        for (Network.Strain s : broken) {
            BlockPos pos = BlockPos.of(s.part());
            BlockState state = level.getBlockState(pos);
            Component msg = Component.translatable("concord.power.sheared", state.getBlock().getName(),
                    Math.round(s.torque()), Math.round(s.rating()));
            level.playSound(null, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 1f, 0.6f);
            level.destroyBlock(pos, false);
            for (ServerPlayer p : level.players()) {
                if (p.blockPosition().closerThan(pos, 48)) p.sendSystemMessage(msg);
            }
        }
    }

    private static boolean holding(ServerPlayer p) {
        return p.getMainHandItem().is(ConcordRegistry.TACHOMETER.get()) || p.getOffhandItem().is(ConcordRegistry.TACHOMETER.get());
    }

    /** Players holding the tachometer: every part of the networks within reach, with its load. */
    private static void stress(ServerLevel level, Grid g) {
        for (ServerPlayer p : level.players()) {
            boolean pinned = PINNED.contains(p.getUUID());
            if (!holding(p) && !pinned) continue;
            List<StressPayload.Entry> out = new ArrayList<>();
            List<StressPayload.Link> joined = new ArrayList<>();
            List<BlockPos> jams = new ArrayList<>();
            for (Network n : g.nets) {
                boolean near = false;
                for (long id : n.ids()) {
                    if (BlockPos.of(id).closerThan(p.blockPosition(), STRESS_RANGE)) {
                        near = true;
                        break;
                    }
                }
                if (!near) continue;
                Map<Long, Double> loads = n.loads();
                for (long id : n.ids()) {
                    if (out.size() >= STRESS_MAX) break;
                    out.add(new StressPayload.Entry(BlockPos.of(id), loads.getOrDefault(id, 0.0).floatValue(),
                            (float) (n.speed(id) * 60 / (2 * Math.PI)), (float) carried(n, id, loads)));
                }
                for (Kinetics.Link l : n.links()) {
                    if (joined.size() >= STRESS_MAX) break;
                    joined.add(new StressPayload.Link(BlockPos.of(l.a()), BlockPos.of(l.b())));
                }
                if (n.jammed()) {
                    jams.add(BlockPos.of(n.jam().a()));
                    jams.add(BlockPos.of(n.jam().b()));
                }
            }
            PacketDistributor.sendToPlayer(p, new StressPayload(out, joined, jams, pinned));
        }
    }

    /** The torque a part carries (N·m): its load × its rating, or its own link's for an unrated part. */
    public static double carried(Network n, long id, Map<Long, Double> loads) {
        double load = loads.getOrDefault(id, 0.0);
        double r = n.rating(id);
        return r > 0 && !Double.isInfinite(r) ? load * r : n.torque(id);
    }
}
