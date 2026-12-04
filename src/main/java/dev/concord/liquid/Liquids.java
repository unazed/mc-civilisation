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
        /** Readings, one a second: a pipe probe's (by node and pipe: kPa, L/s) and a tank's (by floor cell: m³, in L/s, out L/s). */
        final Map<Long, dev.concord.heat.Readings> probes = new HashMap<>(), tanks = new HashMap<>();
        /** Each pump's block, by its cell; each well's head, the height its node was built at, its wet pipes, and what it's given this second (kg). */
        final Map<Long, BlockPos> pumps = new HashMap<>(), wells = new HashMap<>();
        final Map<Long, Double> wellZ = new HashMap<>(), drawn = new HashMap<>();
        final Map<Long, Set<Long>> wet = new HashMap<>();
        /** Each run of irrigation channels by its key (its least cell), and the run each channel cell is in. */
        final Map<Long, List<Long>> channels = new HashMap<>();
        final Map<Long, Long> channelAt = new HashMap<>();
        /** Every intake it reached, standing in water or not, by its cell. */
        final Map<Long, BlockPos> intakes = new HashMap<>();
    }

    /**
     * The water over each intake, read again: a deeper or shallower column only moves its node's
     * pressure; one going dry, or a dry one getting wet, is another network.
     */
    private static boolean intakes(ServerLevel level, Net n) {
        for (var e : n.intakes.entrySet()) {
            if (!level.isLoaded(e.getValue())) continue;
            double h = head(level, e.getValue());
            Integer node = n.b.intake.get(e.getKey());
            if ((node != null) != (h > 0)) return true;
            if (node != null) n.b.net.gauge(node, h);
        }
        return false;
    }

    private static final Map<ResourceKey<Level>, Set<BlockPos>> ANCHORS = new HashMap<>();
    private static final Map<ResourceKey<Level>, List<Net>> NETS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Long> BUILT = new HashMap<>();
    /** Every cell a pipe end was asked about at the last build, and whether it was open then. */
    private static final Map<ResourceKey<Level>, Map<Long, Boolean>> WATCH = new HashMap<>();
    /** Each well head's readings (by dimension and cell: m down to the water, drawing L/s, refilling L/s), and what it drew last second (kg/s). */
    private static final Map<String, dev.concord.heat.Readings> WELL_READINGS = new HashMap<>();
    private static final Map<String, Double> DRAWING = new HashMap<>();
    /** How far each well's own water stands under the water around it, drawn as hard as it is (m). */
    private static final Map<String, Double> PULLED = new HashMap<>();

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) step(sl);
        });
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            ANCHORS.clear();
            NETS.clear();
            BUILT.clear();
            WATCH.clear();
            Wells.clear();
            WELL_READINGS.clear();
            DRAWING.clear();
            PULLED.clear();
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

    /**
     * A block beside a pipe changed. Only a cell an end could spill into matters, and only when it
     * goes from open to shut or back: crops growing, farmland drying and water flowing don't rebuild.
     * (Pipes, tanks, pumps and the rest rebuild from their own placing and breaking.)
     */
    public static void neighbour(Level level, BlockPos at, BlockState now) {
        if (level.isClientSide) return;
        Map<Long, Boolean> m = WATCH.get(level.dimension());
        Boolean was = m == null ? null : m.get(cell(at));
        if (was != null && was != open(level, at, now)) touched(level);
    }

    private static boolean open(net.minecraft.world.level.BlockGetter level, BlockPos at, BlockState s) {
        return !s.isCollisionShapeFullBlock(level, at) && !pipe(s);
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

    /** Whether a pump at q has its inlet or outlet on the face toward p. */
    private static boolean pumpFace(BlockState q, BlockPos qPos, BlockPos p) {
        if (!(q.getBlock() instanceof dev.concord.block.PumpBlock)) return false;
        return qPos.relative(dev.concord.block.PumpBlock.inlet(q)).equals(p) || qPos.relative(dev.concord.block.PumpBlock.outlet(q)).equals(p);
    }

    private static int[] vec(Direction d) {
        return new int[]{d.getStepX(), d.getStepY(), d.getStepZ()};
    }

    /** The well heads loaded in a dimension, by their column (x, z). */
    private static Map<Long, BlockPos> wellColumns(ServerLevel level) {
        Map<Long, BlockPos> out = new HashMap<>();
        for (BlockPos a : ANCHORS.getOrDefault(level.dimension(), Set.of())) {
            if (level.isLoaded(a) && level.getBlockEntity(a) instanceof dev.concord.block.WellBlockEntity) out.put(column(a), a);
        }
        return out;
    }

    private static long column(BlockPos p) {
        return net.minecraft.world.level.ChunkPos.asLong(p.getX(), p.getZ());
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
        Map<Long, Double> pipePressure = new HashMap<>(), channelMass = new HashMap<>();
        Map<String, Net> bySig = new HashMap<>();
        if (old != null) for (Net n : old) {
            writeBack(level, n);
            bySig.put(n.sig, n);
            // A channel run's water is kept by its cells, each its share: runs can join or part.
            for (var e : n.channels.entrySet()) {
                Integer node = n.b.tank.get(e.getKey());
                if (node == null) continue;
                for (long c : e.getValue()) channelMass.put(c, n.b.net.mass(node) / e.getValue().size());
            }
            // A key cell reads as its own junction: keep its pressure (its volume can change with the layout).
            for (var e : n.b.at.entrySet()) {
                Long c = n.b.cellOf.get(e.getValue()[0]);
                if (e.getKey().equals(c)) pipePressure.put(c, n.b.net.pressure(e.getValue()[0]));
            }
        }
        List<Net> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Map<Long, Boolean> watch = new HashMap<>();
        WATCH.put(level.dimension(), watch);
        for (BlockPos anchor : new ArrayList<>(ANCHORS.getOrDefault(level.dimension(), Set.of()))) {
            if (seen.contains(cell(anchor)) || !level.isLoaded(anchor)) continue;
            Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
            Map<Long, TankBlockEntity> tankBlocks = new HashMap<>();
            Map<Long, BlockPos> intakeBlocks = new HashMap<>(), pumpBlocks = new HashMap<>();
            List<TankBlockEntity> order = new ArrayList<>();
            Set<Long> channelCells = new HashSet<>();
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
                } else if (s.getBlock() instanceof dev.concord.block.ChannelBlock) {
                    channelCells.add(cell(p));
                } else if (s.getBlock() instanceof dev.concord.block.PumpBlock) {
                    pumpBlocks.put(cell(p), p.immutable());
                } else if (level.getBlockEntity(p) instanceof dev.concord.block.WellBlockEntity) {
                    // A well head's riser: the pipe up its shaft passes through it, to whatever's on top.
                    pipes.put(cell(p), new PipeGraph.Cell(0.05, 1, true));
                } else continue;
                boolean isPump = pumpBlocks.containsKey(cell(p)), isWell = level.getBlockEntity(p) instanceof dev.concord.block.WellBlockEntity;
                for (Direction d : Direction.values()) {
                    BlockPos q = p.relative(d);
                    if (!level.isLoaded(q) || seen.contains(cell(q))) continue;
                    BlockState o = level.getBlockState(q);
                    boolean vertical = d.getAxis() == Direction.Axis.Y, qWell = o.getBlock() instanceof dev.concord.block.WellBlock;
                    // A pump joins on its inlet and outlet only (a pipe, a well head under or over it, or a tank
                    // or an intake set straight against it); a well head above and below only.
                    if (isPump) {
                        boolean ok = (d == dev.concord.block.PumpBlock.inlet(s) || d == dev.concord.block.PumpBlock.outlet(s))
                                && (pipe(o) || qWell && vertical || level.getBlockEntity(q) instanceof TankBlockEntity || level.getBlockEntity(q) instanceof IntakeBlockEntity
                                || o.getBlock() instanceof dev.concord.block.ChannelBlock);
                        if (ok && seen.add(cell(q))) queue.add(q.immutable());
                        continue;
                    }
                    if (isWell) {
                        if (vertical && (pipe(o) || pumpFace(o, q, p)) && seen.add(cell(q))) queue.add(q.immutable());
                        continue;
                    }
                    if (pumpFace(o, q, p) || pipes.containsKey(cell(p)) && qWell && vertical) {
                        if (seen.add(cell(q))) queue.add(q.immutable());
                        continue;
                    }
                    boolean qTank = level.getBlockEntity(q) instanceof TankBlockEntity, qIntake = level.getBlockEntity(q) instanceof IntakeBlockEntity;
                    // Tanks join the tank above and below them (one column), and pipes on any face; intakes only pipes.
                    boolean fromPipe = pipes.containsKey(cell(p));
                    // Channels join the channels beside them (one run) and pipes on any face.
                    boolean qChannel = o.getBlock() instanceof dev.concord.block.ChannelBlock;
                    boolean join = channelCells.contains(cell(p)) ? pipe(o) || qChannel && !vertical
                            : pipe(o) || qTank && (fromPipe || isTank && d.getAxis() == Direction.Axis.Y) || qIntake && fromPipe || qChannel && fromPipe;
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
            n.intakes.putAll(intakeBlocks);
            for (var e : intakeBlocks.entrySet()) {
                double h = head(level, e.getValue());
                if (h > 0) intakes.put(e.getKey(), new PipeGraph.Intake(h, seaShares(level, e.getValue(), fluid), dev.concord.heat.Heat.ambient(level, e.getValue())));
            }
            Map<Long, PipeGraph.Pump> pumps = new HashMap<>();
            for (var e : pumpBlocks.entrySet()) {
                BlockState ps = level.getBlockState(e.getValue());
                pumps.put(e.getKey(), new PipeGraph.Pump(vec(dev.concord.block.PumpBlock.inlet(ps)), vec(dev.concord.block.PumpBlock.outlet(ps)), 0.05));
                n.pumps.put(e.getKey(), e.getValue());
            }
            // Wells: a pipe in a well's shaft standing in its water draws from it (fresh water only).
            Map<Long, PipeGraph.Well> wells = new HashMap<>();
            Map<Long, Long> wetPipes = new HashMap<>();
            if (fid.equals("water")) {
                Map<Long, BlockPos> columns = wellColumns(level);
                Map<BlockPos, Double> levels = new HashMap<>();
                Map<BlockPos, Integer> bottoms = new HashMap<>();
                for (long c : pipes.keySet()) {
                    BlockPos p = pos(c), head = columns.get(column(p));
                    if (head == null || p.getY() >= head.getY()) continue;
                    double lv = levels.computeIfAbsent(head, h -> Wells.level(level, new net.minecraft.world.level.ChunkPos(h)));
                    int bottom = bottoms.computeIfAbsent(head, h -> Wells.bottom(level, h));
                    if (p.getY() < bottom || p.getY() >= lv) continue; // standing in the water: its floor under the surface
                    long hc = cell(head);
                    wetPipes.put(c, hc);
                    n.wet.computeIfAbsent(hc, k -> new HashSet<>()).add(c);
                    if (!wells.containsKey(hc)) {
                        wells.put(hc, new PipeGraph.Well(lv, null, Wells.seep(level, new net.minecraft.world.level.ChunkPos(head), fluid.density())));
                        n.wells.put(hc, head);
                        n.wellZ.put(hc, lv);
                    }
                }
            }
            // Channel runs (water only): each an open trough, as wide as it's long, a pipe against any of its blocks feeding it.
            Map<Long, PipeGraph.Tank> vessels = new HashMap<>(tanks);
            StringBuilder channelSig = new StringBuilder();
            if (fid.equals("water")) for (long start : new java.util.TreeSet<>(channelCells)) {
                if (n.channelAt.containsKey(start)) continue;
                List<Long> run = new ArrayList<>();
                ArrayDeque<Long> next = new ArrayDeque<>(List.of(start));
                n.channelAt.put(start, start);
                double mass = 0;
                while (!next.isEmpty()) {
                    long c = next.poll();
                    run.add(c);
                    mass += channelMass.getOrDefault(c, 0.0);
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        long q = cell(pos(c).relative(d));
                        if (channelCells.contains(q) && n.channelAt.putIfAbsent(q, start) == null) next.add(q);
                    }
                }
                n.channels.put(start, run);
                for (long c : run) tankCells.put(c, start);
                double area = run.size() * dev.concord.block.ChannelBlock.CAPACITY / (fluid.density() * dev.concord.block.ChannelBlock.DEPTH);
                vessels.put(start, new PipeGraph.Tank(FlueGraph.y(start) + 0.4, dev.concord.block.ChannelBlock.DEPTH,
                        Math.min(mass, run.size() * dev.concord.block.ChannelBlock.CAPACITY), 288.15, new double[fluid.shares()], area));
                channelSig.append('C').append(new java.util.TreeSet<>(run)).append(';');
            }
            n.b = PipeGraph.build(fluid, pipes, vessels, tankCells, intakes, pumps, wells, wetPipes, c -> {
                BlockPos q = pos(c);
                if (!level.isLoaded(q)) return false;
                boolean open = open(level, q, level.getBlockState(q));
                watch.put(c, open);
                return open;
            }, dev.concord.heat.Heat.ambient(level, anchor));
            // Open ends too: one shut in by a block, or opened again, is another network.
            n.sig = signature(fid, pipes, tanks.keySet(), n.columns, intakes) + new java.util.TreeSet<>(pumps.keySet()) + new java.util.TreeMap<>(n.wet)
                    + new java.util.TreeSet<>(n.b.spills.keySet()) + channelSig;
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
                Double p = pipePressure.get(e.getKey());
                if (p != null && e.getKey().equals(n.b.cellOf.get(e.getValue()[0]))) n.b.net.pressure(e.getValue()[0], p);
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
        // Only whether an intake stands in water: how deep is read again each second (intakes(), below).
        new java.util.TreeSet<>(intakes.keySet()).forEach(c -> b.append('I').append(c).append(';'));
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
        if (now % 20 == 0) {
            // Wells say afresh each second what they give: one nothing draws from any more gives nothing.
            String dim = dev.concord.settlement.SettlementService.dimensionId(level) + "@";
            DRAWING.keySet().removeIf(k -> k.startsWith(dim));
            PULLED.keySet().removeIf(k -> k.startsWith(dim));
        }
        for (Net n : nets) {
            pump(level, n);
            n.b.net.step(DT);
            pushed(level, n);
            for (var e : n.b.well.entrySet()) {
                // What leaves it less what runs back down it: water rocking in its pipe isn't drawn.
                Integer seep = n.b.seep.get(e.getKey());
                double[] io = seep == null ? inOut(n, e.getValue()) : null;
                n.drawn.merge(e.getKey(), (seep == null ? io[1] - io[0] : n.b.net.flow(seep)) * DT, Double::sum);
            }
            if (now % 20 == 0) {
                writeBack(level, n);
                channels(level, n);
                record(level, n);
                if (wells(level, n) | intakes(level, n)) touched(level);
            }
            if (now % 10 == 0) {
                spills(level, n);
                burst.addAll(bursts(n));
            }
        }
        if (now % 20 == 0) {
            dev.concord.heat.Flues.sendView(level);
            recordWells(level);
        }
        for (BlockPos p : burst) {
            if (!(level.getBlockState(p).getBlock() instanceof PipeBlock)) continue;
            level.playSound(null, p, net.minecraft.sounds.SoundEvents.ITEM_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1f, 0.5f);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 30, 0.3, 0.3, 0.3, 0.2);
            level.destroyBlock(p, false);
            for (var pl : level.players()) if (pl.blockPosition().closerThan(p, 32)) pl.displayClientMessage(Component.translatable("concord.pipe.burst"), true);
        }
    }

    /**
     * Each pump is told the pressure it made this step: after the step, so it's the pressure that moved
     * the flow just worked out (before it, a network just built again had no flow yet, and a pump read
     * its whole stiffness as pressure).
     */
    private static void pushed(ServerLevel level, Net n) {
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at != null && level.getBlockEntity(at) instanceof dev.concord.block.PumpBlockEntity pe) pe.pushing(n.b.net.head(e.getValue()), DT);
        }
    }

    /** Each pump is set to what its shaft turns it at, less what its suction can't lift. */
    private static void pump(ServerLevel level, Net n) {
        var net = n.b.net;
        double rho = density(n);
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof dev.concord.block.PumpBlockEntity pe)) continue;
            int pipe = e.getValue();
            double set = dev.concord.sim.flows.Pumping.set(pe.turning(), rho) * dev.concord.sim.flows.Pumping.suction(pe.feel(net.gauge(net.from(pipe)), DT), rho);
            net.displacement(pipe, set, dev.concord.sim.flows.Pumping.STIFFNESS);
        }
    }

    /**
     * Once a second: what each well gave comes out of its chunk's aquifer, and its water stands where
     * the aquifer now is. True when a well's water has moved past a pipe (the network's to be built again).
     */
    private static boolean wells(ServerLevel level, Net n) {
        boolean moved = false;
        double rho = density(n);
        for (var e : n.wells.entrySet()) {
            Integer node = n.b.well.get(e.getKey());
            if (node == null) continue;
            var chunk = new net.minecraft.world.level.ChunkPos(e.getValue());
            double kg = n.drawn.getOrDefault(e.getKey(), 0.0);
            n.drawn.put(e.getKey(), 0.0);
            DRAWING.merge(wellKey(level, e.getValue()), Math.max(0, kg), Double::sum);
            Wells.draw(level, chunk, kg);
            double lv = Wells.level(level, chunk);
            n.b.net.gauge(node, rho * Fluid.G * (lv - n.wellZ.get(e.getKey())));
            // The ground gives less freely as its store empties; and the well's own water stands under the ground's by what it's drawn.
            Integer seep = n.b.seep.get(e.getKey()), bore = n.b.wellBore.get(e.getKey());
            if (seep != null) n.b.net.resistance(seep, Wells.seep(level, chunk, rho));
            if (bore != null) PULLED.merge(wellKey(level, e.getValue()), Math.max(0, lv - n.wellZ.get(e.getKey()) - n.b.net.gauge(bore) / (rho * Fluid.G)), Math::max);
            for (long c : n.wet.getOrDefault(e.getKey(), Set.of())) if (FlueGraph.y(c) >= lv) moved = true;
        }
        return moved;
    }

    private static String wellKey(ServerLevel level, BlockPos head) {
        return dev.concord.settlement.SettlementService.dimensionId(level) + "@" + head.asLong();
    }

    /** Once a second, every well head loaded: where its water stands, what it gives and what comes back. */
    private static void recordWells(ServerLevel level) {
        double hours = level.getGameTime() / 1000.0;
        for (BlockPos a : ANCHORS.getOrDefault(level.dimension(), Set.of())) {
            if (!level.isLoaded(a) || !(level.getBlockEntity(a) instanceof dev.concord.block.WellBlockEntity)) continue;
            double[] w = well(level, a);
            WELL_READINGS.computeIfAbsent(wellKey(level, a), k -> new dev.concord.heat.Readings(3)).add(hours, w[0], w[4], w[2]);
        }
    }

    /** A well's numbers now: m down to the water, m drawn down, refilling L/s, refilling L/s at most, drawing L/s, m of shaft open, short (1 or 0). */
    private static double[] well(ServerLevel level, BlockPos head) {
        var chunk = new net.minecraft.world.level.ChunkPos(head);
        Wells.Water w = Wells.water(level, chunk);
        double around = Wells.level(level, chunk), deficit = Wells.deficit(level, chunk);
        // Where the water stands in the well itself: under the water around it while it's drawn.
        double lv = around - PULLED.getOrDefault(wellKey(level, head), 0.0);
        int bottom = Wells.bottom(level, head);
        double refill = w.site().recharge() * Math.min(1, deficit / dev.concord.sim.flows.Aquifer.STORAGE);
        double drawing = DRAWING.getOrDefault(wellKey(level, head), 0.0);
        return new double[]{head.getY() - lv, w.table() - around, refill, w.site().recharge(), drawing, head.getY() - bottom, bottom >= around || bottom >= head.getY() ? 1 : 0};
    }

    /** A well head's screen. */
    public static void sendWell(net.minecraft.server.level.ServerPlayer player, ServerLevel level, BlockPos head, boolean open) {
        double[] w = well(level, head);
        List<Float> nums = new ArrayList<>();
        for (double v : w) nums.add((float) v);
        List<dev.concord.network.HeatReadingPayload.Series> series = new ArrayList<>();
        var r = WELL_READINGS.get(wellKey(level, head));
        if (r != null) {
            float[][] h = r.snapshot();
            series.add(line("water", 0xFF7FB4FF, "m", h[0], h[1]));
            series.add(line("drawing", 0xFFE8A06A, "L/s", h[0], h[2]));
            series.add(line("refilling", 0xFFB0E0B0, "L/s", h[0], h[3]));
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new dev.concord.network.HeatReadingPayload(head, "well",
                dev.concord.network.HeatReadingPayload.WELL, nums, series, open));
    }

    /** Once a second: each channel run's blocks show whether there's water in it. */
    private static void channels(ServerLevel level, Net n) {
        for (var e : n.channels.entrySet()) {
            Integer node = n.b.tank.get(e.getKey());
            if (node == null) continue;
            boolean wet = n.b.net.mass(node) >= 0.5;
            for (long c : e.getValue()) {
                BlockPos p = pos(c);
                if (!level.isLoaded(p)) continue;
                BlockState s = level.getBlockState(p);
                if (s.getBlock() instanceof dev.concord.block.ChannelBlock && s.getValue(dev.concord.block.ChannelBlock.WET) != wet) {
                    level.setBlock(p, s.setValue(dev.concord.block.ChannelBlock.WET, wet), 2);
                }
            }
        }
    }

    /**
     * Takes a share of the water in the channel run a block is part of, for a plot it waters (kg; 0 if
     * it's dry or fed by nothing). Each plot taking a small share as its turn comes, a run settles
     * holding what it's fed over about a minute, and its plots get what it's fed between them.
     */
    public static double takeFromChannel(ServerLevel level, BlockPos channel, double share) {
        long c = cell(channel);
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
            Long run = n.channelAt.get(c);
            Integer node = run == null ? null : n.b.tank.get(run);
            if (node == null) continue;
            double held = n.b.net.mass(node), take = held * Math.max(0, Math.min(1, share));
            n.b.net.mass(node, held - take);
            return take;
        }
        return 0;
    }

    /** A real tank's node at a block (not a channel run's, which the network keeps as one too), or null. */
    private static Integer tankNode(Net n, BlockPos pos) {
        Integer node = n.b.tankAt.get(cell(pos));
        return node != null && n.columns.containsKey(n.b.cellOf.get(node)) ? node : null;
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
            Integer node = tankNode(n, pos);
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
            Integer t = tankNode(n, pos);
            if (t != null) return describeTank(level, pos);
        }
        return null;
    }

    private static double density(Net n) {
        Fluid f = Fluids.get(n.fluid);
        return f == null ? 1000 : f.density();
    }

    private static long key(int node, int pipe) {
        return (long) node << 32 | (pipe & 0xFFFFFFFFL);
    }

    /** A tank's flow in and out (kg/s) through the pipes joined to it. */
    private static double[] inOut(Net n, int tank) {
        var net = n.b.net;
        double in = 0, out = 0;
        for (int p : n.b.bore.keySet()) {
            double f = net.flow(p);
            if (net.from(p) == tank) {
                if (f > 0) out += f; else in -= f;
            } else if (net.to(p) == tank) {
                if (f > 0) in += f; else out -= f;
            }
        }
        return new double[]{in, out};
    }

    private static void record(ServerLevel level, Net n) {
        var net = n.b.net;
        double hours = level.getGameTime() / 1000.0, rho = density(n);
        Set<Long> probes = new HashSet<>();
        for (int[] a : n.b.at.values()) probes.add(key(a[0], a[1]));
        for (long k : probes) {
            int node = (int) (k >> 32), pipe = (int) k;
            n.probes.computeIfAbsent(k, x -> new dev.concord.heat.Readings(2)).add(hours, net.gauge(node) / 1000,
                    pipe < 0 ? 0 : Math.abs(net.flow(pipe)) / rho * 1000);
        }
        for (var e : n.b.tank.entrySet()) {
            double[] io = inOut(n, e.getValue());
            n.tanks.computeIfAbsent(e.getKey(), x -> new dev.concord.heat.Readings(3)).add(hours, net.mass(e.getValue()) / rho,
                    io[0] / rho * 1000, io[1] / rho * 1000);
        }
    }

    private static dev.concord.network.HeatReadingPayload.Series line(String key, int colour, String unit, float[] t, float[] v) {
        List<Float> tt = new ArrayList<>(t.length), vv = new ArrayList<>(v.length);
        for (int i = 0; i < t.length; i++) {
            tt.add(t[i]);
            vv.add(v[i]);
        }
        return new dev.concord.network.HeatReadingPayload.Series(key, colour, unit, tt, vv);
    }

    /** Whether the pressure gauge has something to show for a block: a pipe or a tank in a network. */
    public static boolean reads(ServerLevel level, BlockPos pos) {
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
            if (n.b.at.containsKey(cell(pos)) || tankNode(n, pos) != null) return true;
        }
        return false;
    }

    /** A pipe's readings for the gauge's popup (a tank: its screen's), or null. */
    public static dev.concord.network.HeatReadingPayload gauge(ServerLevel level, BlockPos pos, boolean open) {
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
            int[] a = n.b.at.get(cell(pos));
            if (a == null) {
                if (tankNode(n, pos) != null) return tank(level, pos, open);
                continue;
            }
            var net = n.b.net;
            double bore = a[1] < 0 ? 0.05 : n.b.bore.getOrDefault(a[1], 0.05);
            List<Float> nums = List.of((float) (net.gauge(a[0]) / 1000), (float) (a[1] < 0 ? 0 : Math.abs(net.flow(a[1])) / density(n) * 1000),
                    (float) (100 * Math.max(0, net.gauge(a[0])) / rating(bore)));
            List<dev.concord.network.HeatReadingPayload.Series> series = new ArrayList<>();
            var r = n.probes.get(key(a[0], a[1]));
            if (r != null) {
                float[][] h = r.snapshot();
                series.add(line("pressure", 0xFF7FB4FF, "kPa", h[0], h[1]));
                series.add(line("flow", 0xFFB0E0B0, "L/s", h[0], h[2]));
            }
            return new dev.concord.network.HeatReadingPayload(pos, level.getBlockState(pos).getBlock().getDescriptionId(),
                    dev.concord.network.HeatReadingPayload.LIQUID, nums, series, open);
        }
        return null;
    }

    /** A tank's screen: what it holds, of how much, its depth and the pressure at its foot, its flows, and their history. */
    public static dev.concord.network.HeatReadingPayload tank(ServerLevel level, BlockPos pos, boolean open) {
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
            Integer node = tankNode(n, pos);
            if (node == null) continue;
            var net = n.b.net;
            Fluid fluid = Fluids.get(n.fluid);
            double rho = density(n);
            long floor = n.b.cellOf.get(node);
            double[] io = inOut(n, node);
            String carried = fluid == null || fluid.carries().isEmpty() ? "" : fluid.carries().get(0);
            List<Float> nums = List.of((float) (net.mass(node) / rho), (float) (n.columns.get(floor).size() * TankBlockEntity.VOLUME),
                    (float) net.level(node), (float) (net.level(node) * Fluid.G * rho / 1000), (float) (io[0] / rho * 1000),
                    (float) (io[1] / rho * 1000), (float) (net.share(node, 0) * 100));
            List<dev.concord.network.HeatReadingPayload.Series> series = new ArrayList<>();
            var r = n.tanks.get(floor);
            if (r != null) {
                float[][] h = r.snapshot();
                series.add(line("stored", 0xFF7FB4FF, "m³", h[0], h[1]));
                series.add(line("in", 0xFFB0E0B0, "L/s", h[0], h[2]));
                series.add(line("out", 0xFFE8A06A, "L/s", h[0], h[3]));
            }
            return new dev.concord.network.HeatReadingPayload(pos, n.fluid + "|" + carried, dev.concord.network.HeatReadingPayload.TANK, nums, series, open);
        }
        return null;
    }

    public static void sendTank(net.minecraft.server.level.ServerPlayer player, ServerLevel level, BlockPos pos, boolean open) {
        var r = tank(level, pos, open);
        if (r != null) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, r);
        else if (open) player.displayClientMessage(Component.translatable("concord.tank.empty"), true);
    }

    private static dev.concord.network.FlueViewPayload.Joint joint(BlockPos p, Direction face, double pascals, double rating) {
        double off = face == null ? 0 : 0.45;
        return new dev.concord.network.FlueViewPayload.Joint((float) (p.getX() + 0.5 + (face == null ? 0 : face.getStepX()) * off),
                (float) (p.getY() + 0.5 + (face == null ? 0 : face.getStepY()) * off), (float) (p.getZ() + 0.5 + (face == null ? 0 : face.getStepZ()) * off),
                (float) pascals, (float) rating);
    }

    /**
     * The places a network's pressure is read at, near enough: each joint of its pipes, each face of a
     * pump (its suction, and what it delivers), a tank's foot, an intake.
     */
    private static void joints(ServerLevel level, Net n, BlockPos near, int range, int max, List<dev.concord.network.FlueViewPayload.Joint> out) {
        var net = n.b.net;
        for (var e : n.b.at.entrySet()) {
            long c = e.getKey();
            int node = e.getValue()[0], pipe = e.getValue()[1];
            // A key cell reads as its own junction; a pump's cell is its two faces, below.
            if (out.size() >= max || n.b.pump.containsKey(c) || !Long.valueOf(c).equals(n.b.cellOf.get(node))) continue;
            BlockPos p = pos(c);
            if (p.closerThan(near, range)) out.add(joint(p, null, net.gauge(node), rating(pipe < 0 ? 0.05 : n.b.bore.getOrDefault(pipe, 0.05))));
        }
        for (var e : n.b.pump.entrySet()) {
            BlockPos p = n.pumps.get(e.getKey());
            if (p == null || out.size() >= max || !p.closerThan(near, range)) continue;
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof dev.concord.block.PumpBlock)) continue;
            out.add(joint(p, dev.concord.block.PumpBlock.inlet(s), net.gauge(net.from(e.getValue())), 0));
            out.add(joint(p, dev.concord.block.PumpBlock.outlet(s), net.gauge(net.to(e.getValue())), 0));
        }
        for (var e : n.b.tank.entrySet()) {
            BlockPos p = pos(e.getKey());
            if (out.size() < max && p.closerThan(near, range)) out.add(joint(p, null, net.gauge(e.getValue()), 0));
        }
        for (var e : n.b.intake.entrySet()) {
            BlockPos p = pos(e.getKey());
            if (out.size() < max && p.closerThan(near, range)) out.add(joint(p, null, net.gauge(e.getValue()), 0));
        }
    }

    /**
     * The liquid pipes near a place as flue-view steps: pressure (Pa: its worse end, for its colour against
     * its rating), flow (L/s), °C, first carried share (%), rating; and the places their pressure is read at.
     */
    public static void view(ServerLevel level, BlockPos near, int range, int max, List<dev.concord.network.FlueViewPayload.Step> out,
                            List<dev.concord.network.FlueViewPayload.Joint> joints) {
        for (Net n : NETS.getOrDefault(level.dimension(), List.of())) {
            boolean close = false;
            for (long c : n.b.cellOf.values()) if (pos(c).closerThan(near, range)) {
                close = true;
                break;
            }
            if (!close) continue;
            joints(level, n, near, range, max, joints);
            var net = n.b.net;
            double rho = density(n);
            for (var e : n.b.path.entrySet()) {
                int pipe = e.getKey();
                List<Long> path = e.getValue();
                int a = net.from(pipe), b = net.to(pipe);
                double flow = net.flow(pipe);
                int up = flow >= 0 ? a : b;
                boolean spill = n.b.spills.containsValue(pipe);
                double pa = spill ? net.gauge(a) : Math.max(net.gauge(a), net.gauge(b)); // the worse end, against its rating
                var v = new dev.concord.network.FlueViewPayload.Values((float) pa, (float) (flow / rho * 1000), (float) (net.temperature(up) - 273.15),
                        (float) (net.share(up, 0) * 100), (float) rating(n.b.bore.getOrDefault(pipe, 0.05)));
                for (int i = 0; i + 1 < path.size() && out.size() < max; i++) {
                    out.add(new dev.concord.network.FlueViewPayload.Step(pos(path.get(i)), pos(path.get(i + 1)), v, i == (path.size() - 2) / 2, spill));
                }
            }
        }
    }
}
