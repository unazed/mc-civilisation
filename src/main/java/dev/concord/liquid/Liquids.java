package dev.concord.liquid;

import dev.concord.block.IntakeBlockEntity;
import dev.concord.block.PipeBlock;
import dev.concord.block.PipePortBlock;
import dev.concord.block.TankBlockEntity;
import dev.concord.sim.flows.FlueGraph;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.PipeGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Liquids in the world (slice 4 of heat, gas and liquids). Every tank and intake anchors a network:
 * the pipes, pipe ports, tanks and intakes joined to it, of one fluid (the first a tank in it holds;
 * water where only intakes or empty tanks say), built with PipeGraph and stepped every tick. Tanks
 * keep what they hold in their block entities (written back every second, bottom up); a tank of
 * another fluid doesn't join. Ends in the air spill; a pipe past its rating bursts. Networks are
 * rebuilt when something in them changes (and every 30 s), an unchanged one carrying on as it was.
 */
public final class Liquids {
    private Liquids() {
    }

    private static final double DT = 0.05;
    private static final int MAX_CELLS = 2048;
    private static final long REBUILD = 600;
    /** A pipe's rating (Pa above outside) by bore: thin iron walls, the wider the weaker. */
    public static double rating(double bore) {
        return bore >= 0.1 ? 6e5 : bore >= 0.05 ? 1e6 : 1.6e6;
    }

    private static final class Net {
        PipeGraph.Built b;
        String fluid = "water";
        /** Each tank column by its floor cell: its blocks bottom up. */
        final Map<Long, List<BlockPos>> columns = new HashMap<>();
        String sig = "";
    }

    private static final Map<ResourceKey<Level>, Set<BlockPos>> ANCHORS = new HashMap<>();
    private static final Map<ResourceKey<Level>, List<Net>> NETS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Long> BUILT = new HashMap<>();

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) step(sl);
        });
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            ANCHORS.clear();
            NETS.clear();
            BUILT.clear();
        });
    }

    public static void add(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        ANCHORS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(pos.immutable());
        touched(level);
    }

    public static void remove(Level level, BlockPos pos) {
        Set<BlockPos> s = ANCHORS.get(level.dimension());
        if (s != null) s.remove(pos);
        touched(level);
    }

    public static void touched(Level level) {
        if (!level.isClientSide) BUILT.remove(level.dimension());
    }

    private static long cell(BlockPos p) {
        return FlueGraph.pack(p.getX(), p.getY(), p.getZ());
    }

    private static BlockPos pos(long c) {
        return new BlockPos(FlueGraph.x(c), FlueGraph.y(c), FlueGraph.z(c));
    }

    private static boolean pipe(BlockState s) {
        return s.getBlock() instanceof PipeBlock || s.getBlock() instanceof PipePortBlock;
    }

    /**
     * The head of water over the middle of an intake (Pa), up to the water's surface: the half of its
     * own block (it stands in water) plus every water block above it. 0 if it isn't in water.
     */
    private static double head(ServerLevel level, BlockPos intake) {
        boolean wet = level.getFluidState(intake).is(net.minecraft.tags.FluidTags.WATER);
        int n = 0;
        BlockPos.MutableBlockPos p = intake.above().mutable();
        while (n < 64 && level.isLoaded(p) && level.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER)) {
            n++;
            p.move(Direction.UP);
        }
        return wet || n > 0 ? (n + 0.5) * Fluid.G * 1000 : 0;
    }

    private static double[] seaShares(ServerLevel level, BlockPos at, Fluid fluid) {
        double[] sh = new double[fluid.shares()];
        int salt = fluid.share("salt");
        var biome = level.getBiome(at);
        if (salt >= 0 && (biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN) || biome.is(net.minecraft.tags.BiomeTags.IS_BEACH))) sh[salt] = 0.035;
        return sh;
    }

    private static List<Net> build(ServerLevel level, List<Net> old) {
        // What the old networks held goes back to their tanks first, and their pipes' contents are kept by cell.
        Map<Long, Double> pipeMass = new HashMap<>();
        Map<String, Net> bySig = new HashMap<>();
        if (old != null) for (Net n : old) {
            writeBack(level, n);
            bySig.put(n.sig, n);
            // A key cell reads as its own junction: keep what it holds.
            for (var e : n.b.at.entrySet()) {
                Long c = n.b.cellOf.get(e.getValue()[0]);
                if (e.getKey().equals(c)) pipeMass.put(c, n.b.net.mass(e.getValue()[0]));
            }
        }
        List<Net> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (BlockPos anchor : new ArrayList<>(ANCHORS.getOrDefault(level.dimension(), Set.of()))) {
            if (seen.contains(cell(anchor)) || !level.isLoaded(anchor)) continue;
            Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
            Map<Long, TankBlockEntity> tankBlocks = new HashMap<>();
            Map<Long, BlockPos> intakeBlocks = new HashMap<>();
            List<TankBlockEntity> order = new ArrayList<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>(List.of(anchor));
            seen.add(cell(anchor));
            while (!queue.isEmpty() && pipes.size() + tankBlocks.size() < MAX_CELLS) {
                BlockPos p = queue.poll();
                BlockState s = level.getBlockState(p);
                boolean isTank = level.getBlockEntity(p) instanceof TankBlockEntity;
                if (isTank) {
                    TankBlockEntity t = (TankBlockEntity) level.getBlockEntity(p);
                    tankBlocks.put(cell(p), t);
                    order.add(t);
                } else if (level.getBlockEntity(p) instanceof IntakeBlockEntity) {
                    intakeBlocks.put(cell(p), p);
                } else if (s.getBlock() instanceof PipeBlock pb) {
                    pipes.put(cell(p), new PipeGraph.Cell(pb.bore(), s.getValue(PipeBlock.VALVE) / 4.0));
                } else if (s.getBlock() instanceof PipePortBlock) {
                    pipes.put(cell(p), new PipeGraph.Cell(PipePortBlock.bore(level, p), 1));
                } else continue;
                for (Direction d : Direction.values()) {
                    BlockPos q = p.relative(d);
                    if (!level.isLoaded(q) || seen.contains(cell(q))) continue;
                    BlockState o = level.getBlockState(q);
                    boolean qTank = level.getBlockEntity(q) instanceof TankBlockEntity, qIntake = level.getBlockEntity(q) instanceof IntakeBlockEntity;
                    // Tanks join the tank above and below them (one column), and pipes on any face; intakes only pipes.
                    boolean fromPipe = pipes.containsKey(cell(p));
                    boolean join = pipe(o) || qTank && (fromPipe || isTank && d.getAxis() == Direction.Axis.Y) || qIntake && fromPipe;
                    if (join && seen.add(cell(q))) queue.add(q.immutable());
                }
            }
            // One fluid: the first a tank holds, else water.
            String fluidId = "water";
            for (TankBlockEntity t : order) if (!t.fluid().isEmpty()) {
                fluidId = t.fluid();
                break;
            }
            Fluid fluid = Fluids.get(fluidId);
            if (fluid == null || fluid.gas()) continue;
            final String fid = fluidId;
            tankBlocks.values().removeIf(t -> !t.fluid().isEmpty() && !t.fluid().equals(fid));
            if (!fid.equals("water")) intakeBlocks.clear(); // intakes give water
            // Tank columns: stacked tank cells, by their floor.
            Net n = new Net();
            n.fluid = fid;
            Map<Long, Long> tankCells = new HashMap<>();
            Map<Long, PipeGraph.Tank> tanks = new HashMap<>();
            for (long c : tankBlocks.keySet()) {
                BlockPos p = pos(c);
                BlockPos floor = p;
                while (tankBlocks.containsKey(cell(floor.below()))) floor = floor.below();
                long fc = cell(floor);
                tankCells.put(c, fc);
                if (n.columns.containsKey(fc)) continue;
                List<BlockPos> col = new ArrayList<>();
                double mass = 0, heat = 0;
                double[] sh = new double[fluid.shares()];
                for (BlockPos q = floor; tankBlocks.containsKey(cell(q)); q = q.above()) {
                    TankBlockEntity t = tankBlocks.get(cell(q));
                    col.add(q.immutable());
                    mass += t.mass();
                    heat += t.mass() * t.kelvin();
                    double[] ts = t.shares();
                    for (int i = 0; i < sh.length && i < ts.length; i++) sh[i] += t.mass() * ts[i];
                }
                if (mass > 0) for (int i = 0; i < sh.length; i++) sh[i] /= mass;
                n.columns.put(fc, col);
                tanks.put(fc, new PipeGraph.Tank(floor.getY(), col.size(), mass, mass > 0 ? heat / mass : 288.15, sh));
            }
            Map<Long, PipeGraph.Intake> intakes = new HashMap<>();
            for (var e : intakeBlocks.entrySet()) {
                double h = head(level, e.getValue());
                if (h > 0) intakes.put(e.getKey(), new PipeGraph.Intake(h, seaShares(level, e.getValue(), fluid), dev.concord.heat.Heat.ambient(level, e.getValue())));
            }
            n.b = PipeGraph.build(fluid, pipes, tanks, tankCells, intakes, c -> {
                BlockPos q = pos(c);
                if (!level.isLoaded(q)) return false;
                BlockState o = level.getBlockState(q);
                return !o.isCollisionShapeFullBlock(level, q) && !pipe(o);
            }, dev.concord.heat.Heat.ambient(level, anchor));
            n.sig = signature(fid, pipes, tanks.keySet(), n.columns, intakes);
            Net same = bySig.get(n.sig);
            if (same != null) {
                // Nothing changed but what the tanks hold, which was just written back: read it in again.
                for (var e : same.columns.entrySet()) {
                    PipeGraph.Tank t = tanks.get(e.getKey());
                    int node = same.b.tank.get(e.getKey());
                    same.b.net.mass(node, t.mass());
                    same.b.net.temperature(node, t.kelvin());
                    same.b.net.shares(node, t.shares());
                }
                out.add(same);
                continue;
            }
            for (var e : n.b.at.entrySet()) {
                Double m = pipeMass.get(e.getKey());
                if (m != null && n.b.cellOf.get(e.getValue()[0]) != null && n.b.cellOf.get(e.getValue()[0]).equals(e.getKey())) n.b.net.mass(e.getValue()[0], m);
            }
            out.add(n);
        }
        return out;
    }

    private static String signature(String fluid, Map<Long, PipeGraph.Cell> pipes, Set<Long> tanks, Map<Long, List<BlockPos>> columns,
                                    Map<Long, PipeGraph.Intake> intakes) {
        StringBuilder b = new StringBuilder(fluid).append('|');
        new java.util.TreeMap<>(pipes).forEach((c, v) -> b.append(c).append(':').append(v.bore()).append('/').append(v.open()).append(';'));
        new java.util.TreeSet<>(tanks).forEach(t -> b.append('T').append(t).append('x').append(columns.get(t).size()).append(';'));
        new java.util.TreeMap<>(intakes).forEach((c, v) -> b.append('I').append(c).append(':').append(v.pascals()).append(';'));
        return b.toString();
    }

    /** What a network's tanks hold goes into their blocks, bottom up. */
    private static void writeBack(ServerLevel level, Net n) {
        var net = n.b.net;
        Fluid fluid = Fluids.get(n.fluid);
        double full = fluid == null ? 1000 : fluid.density() * TankBlockEntity.VOLUME;
        for (var e : n.columns.entrySet()) {
            Integer node = n.b.tank.get(e.getKey());
            if (node == null) continue;
            double left = net.mass(node), k = net.temperature(node);
            double[] sh = new double[fluid == null ? 1 : fluid.shares()];
            for (int i = 0; i < sh.length; i++) sh[i] = net.share(node, i);
            for (BlockPos p : e.getValue()) {
                if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof TankBlockEntity t)) continue;
                double here = Math.min(full, left);
                left -= here;
                t.hold(n.fluid, here, k, sh);
            }
        }
    }

    private static void step(ServerLevel level) {
        Long at = BUILT.get(level.dimension());
        List<Net> nets = NETS.get(level.dimension());
        long now = level.getGameTime();
        if (at == null || now - at > REBUILD || nets == null) {
            nets = build(level, nets);
            NETS.put(level.dimension(), nets);
            BUILT.put(level.dimension(), now);
        }
        List<BlockPos> burst = new ArrayList<>();
        for (Net n : nets) {
            n.b.net.step(DT);
            if (now % 20 == 0) writeBack(level, n);
            if (now % 10 == 0) {
                spills(level, n);
                burst.addAll(bursts(n));
            }
        }
        for (BlockPos p : burst) {
            if (!(level.getBlockState(p).getBlock() instanceof PipeBlock)) continue;
            level.playSound(null, p, net.minecraft.sounds.SoundEvents.ITEM_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1f, 0.5f);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 30, 0.3, 0.3, 0.3, 0.2);
            level.destroyBlock(p, false);
            for (var pl : level.players()) if (pl.blockPosition().closerThan(p, 32)) pl.displayClientMessage(Component.translatable("concord.pipe.burst"), true);
        }
    }

    /** Spilling ends and overfull tanks show it. */
    private static void spills(ServerLevel level, Net n) {
        var flows = n.b.net;
        for (var e : n.b.spills.entrySet()) {
            double f = flows.flow(e.getValue());
            if (f < 0.01) continue;
            BlockPos p = pos(e.getKey());
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.FALLING_WATER, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    (int) Math.min(12, 2 + f * 4), 0.15, 0.15, 0.15, 0);
        }
    }

    /** Pipes past their rating: a cell of each to break. */
    private static List<BlockPos> bursts(Net n) {
        var net = n.b.net;
        List<BlockPos> out = new ArrayList<>();
        for (var e : n.b.bore.entrySet()) {
            int p = e.getKey();
            double worst = Math.max(net.gauge(net.from(p)), net.gauge(net.to(p)));
            if (worst <= rating(e.getValue())) continue;
            List<Long> path = n.b.path.get(p);
            for (int i = path.size() / 2; i < path.size(); i++) {
                BlockPos c = pos(path.get(i));
                out.add(c);
                break;
            }
        }
        return out;
    }

    /** A tank's line for the action bar: what it holds, of how much, and the pressure at its foot. */
    public static Component describeTank(ServerLevel level, BlockPos pos) {
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
            Integer node = n.b.tankAt.get(cell(pos));
            if (node == null) continue;
            var net = n.b.net;
            Fluid fluid = Fluids.get(n.fluid);
            long floor = n.b.cellOf.get(node);
            double volume = n.columns.get(floor).size() * TankBlockEntity.VOLUME, held = net.mass(node) / (fluid == null ? 1000 : fluid.density());
            return Component.translatable("concord.tank.holds", what(n.fluid, fluid, net, node), String.format(Locale.ROOT, "%.2f", held),
                    String.format(Locale.ROOT, "%.2f", volume), String.format(Locale.ROOT, "%.1f", net.level(node) * Fluid.G * (fluid == null ? 1000 : fluid.density()) / 1000));
        }
        return Component.translatable("concord.tank.empty");
    }

    /** "Water", or "Water, 3.5% salt". */
    public static Component what(String id, Fluid fluid, dev.concord.sim.flows.FluidNetwork net, int node) {
        Component name = Component.translatable("concord.fluid." + id);
        if (fluid == null) return name;
        for (int i = 0; i < fluid.carries().size(); i++) {
            double s = net.share(node, i);
            if (s >= 0.0005) return Component.translatable("concord.fluid.carrying", name, String.format(Locale.ROOT, "%.1f", s * 100),
                    Component.translatable("concord.carried." + fluid.carries().get(i)));
        }
        return name;
    }

    /** What the pressure gauge says aimed at a pipe or tank of a network (null if it's in none): Pa against the outside, L/s. */
    public static Component reading(ServerLevel level, BlockPos pos, Component name) {
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
            var net = n.b.net;
            Fluid fluid = Fluids.get(n.fluid);
            double rho = fluid == null ? 1000 : fluid.density();
            int[] a = n.b.at.get(cell(pos));
            if (a != null) {
                double litres = a[1] < 0 ? 0 : Math.abs(net.flow(a[1])) / rho * 1000;
                double bore = a[1] < 0 ? 0.05 : n.b.bore.getOrDefault(a[1], 0.05);
                return Component.translatable("concord.gauge.pipe", name, String.format(Locale.ROOT, "%.1f", net.gauge(a[0]) / 1000),
                        String.format(Locale.ROOT, "%.2f", litres), Math.round(100 * Math.max(0, net.gauge(a[0])) / rating(bore)));
            }
            Integer t = n.b.tankAt.get(cell(pos));
            if (t != null) return describeTank(level, pos);
        }
        return null;
    }
}
