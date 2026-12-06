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
    private static final int STRESS_RANGE = 32, STRESS_MAX = 4096;

    private static final class Grid {
        final Map<Long, Network> byPos = new HashMap<>();
        final Set<Network> nets = new LinkedHashSet<>();
        final Set<Long> dirty = new HashSet<>();
        /** Clutches and freewheels met in the last rebuilds, and what each is in the middle of. */
        final Set<Long> couplings = new LinkedHashSet<>();
        final Map<Long, Slip> slips = new HashMap<>();
        /** Parts a slipping coupling pushed on last tick: let go of if none pushes on them this tick. */
        Set<Long> pushed = new HashSet<>();
    }

    /** A coupling's state between ticks: ticks left before it may change again, the slip's first sign, and why it slips. */
    private static final class Slip {
        int hold;
        double first;
        boolean overload;
        int still;
    }

    /** rad/s within which a clutch's two sides count as turning together; W of power back into a freewheel's input that lets it go. */
    private static final double TOGETHER = 0.01, BACKDRIVE = 1;
    /** Ticks a coupling holds after locking or letting go (so it doesn't chatter), and an overload slip with no speed difference waits before trying again. */
    private static final int HOLD = 10, RETRY = 20;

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
        bus.addListener(ServerStoppedEvent.class, e -> {
            GRIDS.clear();
            Ropes.clear();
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
        return b.axleSpeed(s, face);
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
        if (b instanceof PulleyBlock p) {
            // Turning one way about one axis, the rope's speed the same at both rims.
            BlockPos q = Ropes.joinedTo(level, pos, s);
            if (q != null) out.add(new Kinetics.Link(id, q.asLong(), p.radius() / PulleyBlock.radius(level.getBlockState(q))));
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

    /** Every tick (TickSchedule): the networks step; syncing, checking and the stress view on their cadences. */
    public static void tick(ServerLevel level) {
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return;
        rebuild(level, g);
        long now = level.getGameTime();
        couple(level, g, dev.concord.TickSchedule.POWER_SYNC.due(now));
        if (dev.concord.TickSchedule.POWER_CHECK.due(now)) {
            for (long id : new ArrayList<>(g.couplings)) {
                BlockPos c = BlockPos.of(id);
                if (level.isLoaded(c) && PulleyBlock.owning(level.getBlockState(c)))
                    Ropes.check(level, c, dev.concord.TickSchedule.POWER_CHECK.every().getAsInt() / 20.0);
            }
        }
        for (Network n : g.nets) n.step(DT);
        if (dev.concord.TickSchedule.POWER_SYNC.due(now)) sync(level, g);
        if (dev.concord.TickSchedule.POWER_CHECK.due(now)) {
            check(level, g);
            stress(level, g);
        }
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
                if (b instanceof Coupling) g.couplings.add(id);
                for (Kinetics.Link l : links(level, p)) {
                    String key = Math.min(l.a(), l.b()) + ":" + Math.max(l.a(), l.b());
                    links.putIfAbsent(key, l);
                    if (!parts.containsKey(l.b())) queue.add(l.b());
                    // A rope reaches past the area looked at: a network it meets is taken apart too.
                    Network other = g.byPos.get(l.b());
                    if (other != null && touched.add(other)) {
                        for (long oid : other.ids()) {
                            was.put(oid, other.speed(oid));
                            g.byPos.remove(oid);
                        }
                        g.nets.remove(other);
                    }
                }
            }
        }
        for (Network n : Kinetics.build(parts.values(), links.values())) {
            Map<Long, Double> speeds = new HashMap<>();
            for (long id : n.ids()) {
                Double v = was.get(id);
                if (v == null && level.getBlockEntity(BlockPos.of(id)) instanceof KineticBlockEntity be) v = (double) be.speed();
                if (v != null && v != 0) speeds.put(id, v);
            }
            n.join(speeds);
            g.nets.add(n);
            for (long id : n.ids()) g.byPos.put(id, n);
        }
    }

    /**
     * Every clutch and freewheel: whether it locks or lets go this tick, and the friction torque a
     * slipping clutch puts across (braking the faster side, driving the slower, as power across a
     * gear would go). Locking or letting go changes the block's state and rebuilds round it; joining
     * keeps the momentum (Network.join), so locking at equal speeds is seamless.
     */
    private static void couple(ServerLevel level, Grid g, boolean sync) {
        // Torques are summed by part over every coupling first: one part can have two clutches on it.
        Map<Long, Double> torques = new HashMap<>();
        for (java.util.Iterator<Long> it = g.couplings.iterator(); it.hasNext(); ) {
            long id = it.next();
            BlockPos c = BlockPos.of(id);
            // Gone, or unloaded: its block entity marks its place when it loads, and the rebuild meets it again.
            BlockState s = level.isLoaded(c) ? level.getBlockState(c) : null;
            if (s == null || !(s.getBlock() instanceof Coupling cp) || !(s.getBlock() instanceof KineticBlock cb)) {
                it.remove();
                g.slips.remove(id);
                continue;
            }
            Slip st = g.slips.computeIfAbsent(id, k -> new Slip());
            if (st.hold > 0) st.hold--;
            Network nc = g.byPos.get(id);
            if (nc == null) continue;
            if (!cp.active(s)) {
                g.slips.remove(id);
                continue;
            }
            BlockPos q;
            double r;
            boolean rope = cb instanceof PulleyBlock;
            if (rope) {
                // A rope: the pulley at its far end, by their sizes.
                q = Ropes.partner(level, c);
                if (q == null || !level.isLoaded(q) || !(kinetic(level, q) instanceof PulleyBlock) || !c.equals(Ropes.partner(level, q))) continue;
                r = PulleyBlock.radius(s) / PulleyBlock.radius(level.getBlockState(q));
            } else {
                Direction far = cp.input(s).getOpposite();
                q = c.relative(far);
                KineticBlock qb = kinetic(level, q);
                BlockState qs = qb == null ? null : level.getBlockState(q);
                if (qb == null || !qb.axle(qs, far.getOpposite())) {
                    // Nothing beyond: a clutch has nothing to slip against.
                    if (!cp.joined(s) && !cp.oneWay() && st.hold == 0) set(level, c, s, cp, st, true);
                    continue;
                }
                r = axleFactor(cb, s, far) / axleFactor(qb, qs, far.getOpposite());
            }
            long qid = q.asLong();
            Network nq = g.byPos.get(qid);
            if (nq == null) continue;
            // A rope grips as tight as it's strung (a take-up bearing's say).
            double strung = rope ? Ropes.strung(level, c) : 0, cap = rope ? dev.concord.sim.kinetics.Rope.capacity(PulleyBlock.radius(s), strung) : cp.capacity();
            if (rope && sync && level.getBlockEntity(c) instanceof PulleyBlockEntity pe) {
                // What the rope puts on the far pulley, for its strands' sag: across it while it grips, the rub while it slips.
                double onFar = cp.joined(s) ? nc.across(qid, id) : -Kinetics.slip(nc, id, nq, qid, r, cap, DT) / r;
                pe.torque(Double.isNaN(onFar) ? 0f : (float) onFar, (float) strung);
            }
            double wc = nc.speed(id), wq = nq.speed(qid);
            if (cp.joined(s)) {
                if (st.hold > 0) continue;
                double t = nc.across(id, qid);
                if (Double.isNaN(t)) continue;
                if (cp.oneWay()) {
                    if (t * wc > BACKDRIVE) set(level, c, s, cp, st, false);
                } else if (Math.abs(held(nc, id, qid, t)) > cap) {
                    set(level, c, s, cp, st, false);
                    st.overload = true;
                }
                continue;
            }
            if (nq == nc) continue; // joined some other way round: nothing can slip
            if (cp.oneWay()) {
                double in = r * wc;
                if (st.hold == 0 && in != 0 && (in - wq) * Math.signum(in) >= 0) set(level, c, s, cp, st, true);
                continue;
            }
            double slip = wc - wq / r;
            if (st.first == 0 && Math.abs(slip) > TOGETHER) st.first = Math.signum(slip);
            // No more than brings the two sides together this tick: the full capacity would throw a
            // light side past the other. Short of capacity, it could hold if locked.
            double tau = Kinetics.slip(nc, id, nq, qid, r, cap, DT);
            boolean holds = Math.abs(tau) < cap;
            boolean lock = !st.overload && Math.abs(slip) < TOGETHER
                    || st.first != 0 && (slip * st.first <= 0 || holds)
                    || st.overload && st.first == 0 && ++st.still > RETRY;
            if (lock && st.hold == 0) {
                set(level, c, s, cp, st, true);
                continue;
            }
            torques.merge(id, tau, Double::sum);
            torques.merge(qid, -tau / r, Double::sum);
        }
        for (long p : g.pushed) {
            Network n = g.byPos.get(p);
            if (n != null && !torques.containsKey(p)) n.external(p, 0);
        }
        torques.forEach((p, tau) -> {
            Network n = g.byPos.get(p);
            if (n != null) n.external(p, tau);
        });
        g.pushed = new HashSet<>(torques.keySet());
    }

    /**
     * What a locked clutch must carry: across it as the network turns; at rest, the least that keeps
     * both sides still (friction's share at rest is only one way of holding, and taking it for the
     * load had a stalled clutch let go and lock again every 30 ticks).
     */
    private static double held(Network n, long id, long other, double across) {
        double least = n.least(id, other);
        return Double.isNaN(least) ? across : least;
    }

    private static void set(ServerLevel level, BlockPos c, BlockState s, Coupling cp, Slip st, boolean on) {
        level.setBlock(c, cp.join(s, on), net.minecraft.world.level.block.Block.UPDATE_ALL);
        changed(level, c);
        st.hold = HOLD;
        st.first = 0;
        st.still = 0;
        st.overload = false;
    }

    /** Whether the coupling at pos is apart (a clutch slipping, a freewheel overrunning), for the tachometer. */
    public static boolean apart(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.getBlock() instanceof Coupling cp && cp.active(s) && !cp.joined(s);
    }

    private static void sync(ServerLevel level, Grid g) {
        for (Network n : g.nets) {
            for (long id : n.ids()) {
                BlockPos at = BlockPos.of(id);
                if (!level.isLoaded(at)) continue; // getBlockEntity would load its chunk
                if (level.getBlockEntity(at) instanceof KineticBlockEntity be) be.sync((float) n.speed(id));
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

    /** The torque a part carries (N·m): its load × its rating, or the worst of its links for an unrated part (the root too). */
    public static double carried(Network n, long id, Map<Long, Double> loads) {
        double load = loads.getOrDefault(id, 0.0);
        double r = n.rating(id);
        return r > 0 && !Double.isInfinite(r) ? load * r : n.carried(id);
    }
}
