package dev.concord.liquid;

import dev.concord.block.IntakeBlockEntity;
import dev.concord.block.PipeBlock;
import dev.concord.block.PipePortBlock;
import dev.concord.block.TankBlockEntity;
import dev.concord.sim.flows.FlueGraph;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.PipeFlood;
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
 * Liquids in the world (slice 4 of heat, gas and liquids). Every tank, intake, pump and well head
 * anchors a network: the pipes, pipe ports, tanks, intakes, pumps, well heads and channels joined to
 * it, of one fluid (the first a tank in it holds; water where only intakes or empty tanks say), built
 * with PipeGraph and stepped every tick. Tanks keep what they hold in their block entities (written
 * back every second, bottom up); a tank of another fluid doesn't join, and nothing joins through it:
 * it's a network of its own. Ends in the air spill; a pipe past its rating bursts. Networks are
 * rebuilt when something in them changes (and every 30 s), an unchanged one carrying on as it was
 * and a changed one keeping its pipes' pressures and flows.
 */
public final class Liquids {
    private Liquids() {
    }

    private static final double DT = 0.05;
    private static final int MAX_CELLS = 2048;
    private static final long REBUILD = 600;
    /** A pipe in a well's shaft joins its water once that stands so far over the pipe's floor (m), and leaves it at its floor. */
    private static final double JOIN = 0.25;
    /** How fast a well's own water comes back up to the water around it once it's drawn less (m a second). */
    private static final double RISE = 0.1;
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
        /** Each well's pipes standing over its water (they join when it rises past them), its head whether any pipe's wet or none, and how its ground resisted this second (Pa a kg/s). */
        final Map<Long, Set<Long>> dry = new HashMap<>();
        final Map<Long, BlockPos> heads = new HashMap<>();
        final Map<Long, Double> seeped = new HashMap<>();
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
    /** How far each well's own water stands under the water around it, drawn as hard as it is (m): coming back up at RISE when it's drawn less. */
    private static final Map<String, Double> PULLED = new HashMap<>();
    /** The wells that gave water last second, by dimension and chunk: they share what its ground gives. */
    private static final Map<String, Set<String>> BUSY = new HashMap<>();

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
            BUSY.clear();
        });
    }

    public static void add(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        ANCHORS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(pos.immutable());
        touched(level);
    }

    public static void remove(Level level, BlockPos pos) {
        if (level.isClientSide) return; // the client unloads chunks too, and in singleplayer shares these maps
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

    /** A cell is BlockPos.asLong (sim/flows/Cells). */
    private static long cell(BlockPos p) {
        return p.asLong();
    }

    private static BlockPos pos(long c) {
        return BlockPos.of(c);
    }

    private static boolean pipe(BlockState s) {
        return s.getBlock() instanceof PipeBlock || s.getBlock() instanceof PipePortBlock;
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

    /** Where a well's own water stands (y, m): the water around it, less what it's drawn down by. */
    private static double stands(ServerLevel level, BlockPos head) {
        return Wells.level(level, new net.minecraft.world.level.ChunkPos(head)) - PULLED.getOrDefault(wellKey(level, head), 0.0);
    }

    /** How the ground resists giving a well its water now (Pa a kg/s): its chunk's, shared with the other wells drawing on it. */
    private static double seep(ServerLevel level, BlockPos head, double density) {
        var chunk = new net.minecraft.world.level.ChunkPos(head);
        Set<String> busy = BUSY.get(dev.concord.settlement.SettlementService.dimensionId(level) + "@" + chunk.toLong());
        int wells = busy == null ? 1 : busy.size() + (busy.contains(wellKey(level, head)) ? 0 : 1);
        return Wells.seep(level, chunk, density, wells);
    }

    /**
     * Each pipe's flow by where it runs (its path's first and last cell; a pump's and a well's seep by
     * their own cell), for a rebuild to carry over: the same run is the same pipe however the rest changed.
     */
    private static void flows(Net n, Map<String, Double> into) {
        var net = n.b.net;
        dev.concord.sim.flows.Carry.flows(n.b.path, net::flow, into);
        n.b.pump.forEach((c, pipe) -> into.put("P" + c, net.flow(pipe)));
        n.b.seep.forEach((c, pipe) -> into.put("W" + c, net.flow(pipe)));
    }

    private static void carry(Net n, Map<String, Double> flows) {
        var net = n.b.net;
        dev.concord.sim.flows.Carry.flows(n.b.path, flows, net::flow); // by where each runs, either way round
        n.b.pump.forEach((c, pipe) -> {
            Double q = flows.get("P" + c);
            if (q != null) net.flow(pipe, q);
        });
        n.b.seep.forEach((c, pipe) -> {
            Double q = flows.get("W" + c);
            if (q != null) net.flow(pipe, q);
        });
    }

    /** What stands at a place, as PipeFlood asks it (null: nothing a liquid goes through, or not loaded). */
    private static PipeFlood.At standing(ServerLevel level, BlockPos p) {
        if (!level.isLoaded(p)) return null;
        BlockState s = level.getBlockState(p);
        var be = level.getBlockEntity(p);
        if (be instanceof TankBlockEntity t) return PipeFlood.At.tank(t.fluid());
        if (be instanceof IntakeBlockEntity) return PipeFlood.At.INTAKE;
        if (s.getBlock() instanceof PipeBlock) return PipeFlood.At.pipe(PipeBlock.sides(s));
        if (pipe(s)) return PipeFlood.At.PIPE;
        if (s.getBlock() instanceof dev.concord.block.ChannelBlock) return PipeFlood.At.channel(dev.concord.block.ChannelBlock.sides(s));
        if (s.getBlock() instanceof dev.concord.block.PumpBlock) {
            return PipeFlood.At.pump(vec(dev.concord.block.PumpBlock.inlet(s)), vec(dev.concord.block.PumpBlock.outlet(s)));
        }
        if (be instanceof dev.concord.block.WellBlockEntity) return PipeFlood.At.WELL;
        return null;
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
        Map<Long, Double> pipeFilled = new HashMap<>(), channelMass = new HashMap<>();
        Map<String, Net> bySig = new HashMap<>();
        Map<String, Double> flows = new HashMap<>();
        Set<Long> wasWet = new HashSet<>();
        Map<String, dev.concord.heat.Readings> charts = new HashMap<>(), tankCharts = new HashMap<>();
        if (old != null) for (Net n : old) {
            writeBack(level, n);
            bySig.put(n.sig, n);
            flows(n, flows);
            n.probes.forEach((k, r) -> charts.put(dev.concord.sim.flows.Carry.probe(n.b.cellOf, n.b.path, (int) (k >> 32), (int) (long) k), r));
            n.tanks.forEach((k, r) -> tankCharts.put(String.valueOf(k), r));
            for (Set<Long> w : n.wet.values()) wasWet.addAll(w);
            // A channel run's water is kept by its cells, each its share: runs can join or part.
            for (var e : n.channels.entrySet()) {
                Integer node = n.b.tank.get(e.getKey());
                if (node == null) continue;
                for (long c : e.getValue()) channelMass.put(c, n.b.net.mass(node) / e.getValue().size());
            }
            // A key cell reads as its own junction: keep how full it is, not its mass (its volume can change
            // with the layout, and its pressure goes with the one over the other).
            for (var e : n.b.at.entrySet()) {
                Long c = n.b.cellOf.get(e.getValue()[0]);
                if (e.getKey().equals(c)) pipeFilled.put(c, n.b.net.filled(e.getValue()[0]));
            }
        }
        List<Net> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Map<Long, Boolean> watch = new HashMap<>();
        WATCH.put(level.dimension(), watch);
        // In a fixed order: where two networks could each take a cell, the same one always does.
        List<BlockPos> anchors = new ArrayList<>(ANCHORS.getOrDefault(level.dimension(), Set.of()));
        anchors.sort(null);
        PipeFlood.World world = c -> standing(level, pos(c));
        for (BlockPos anchor : anchors) {
            if (seen.contains(cell(anchor)) || !level.isLoaded(anchor)) continue;
            // What it takes in is PipeFlood's to say (what joins what, one fluid a network); the blocks are read here.
            PipeFlood.Found found = PipeFlood.from(cell(anchor), world, seen, MAX_CELLS);
            Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
            Map<Long, TankBlockEntity> tankBlocks = new HashMap<>();
            Map<Long, BlockPos> intakeBlocks = new HashMap<>(), pumpBlocks = new HashMap<>();
            Set<Long> channelCells = found.channels();
            for (long c : found.pipes()) {
                BlockPos p = pos(c);
                BlockState s = level.getBlockState(p);
                pipes.put(c, s.getBlock() instanceof PipeBlock pb ? new PipeGraph.Cell(pb.bore(), s.getValue(PipeBlock.VALVE) / 4.0, PipeBlock.sides(s))
                        : new PipeGraph.Cell(PipePortBlock.bore(level, p), 1));
            }
            // A well head's riser: the pipe up its shaft passes through it, to whatever's on top.
            for (long c : found.wells()) pipes.put(c, new PipeGraph.Cell(0.05, 1, true));
            for (long c : found.tanks()) if (level.getBlockEntity(pos(c)) instanceof TankBlockEntity t) tankBlocks.put(c, t);
            for (long c : found.intakes()) intakeBlocks.put(c, pos(c));
            for (long c : found.pumps()) pumpBlocks.put(c, pos(c));
            String held = found.fluid();
            final String fid = held == null ? "water" : held;
            Fluid fluid = Fluids.get(fid);
            if (fluid == null || fluid.gas()) continue;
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
                tanks.put(fc, new PipeGraph.Tank(floor.getY(), col.size(), mass, mass > 0 ? heat / mass : 288.15, sh)
                        .overflowing(tankBlocks.get(fc).overflows()));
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
            // Wells: a pipe in a well's shaft standing in its water draws from it (fresh water only). Its own
            // water, drawn down as it is: a wet pipe stays wet until that's at its floor, a dry one joins at JOIN over it.
            Map<Long, PipeGraph.Well> wells = new HashMap<>();
            Map<Long, Long> wetPipes = new HashMap<>();
            if (fid.equals("water")) {
                Map<Long, BlockPos> columns = wellColumns(level);
                Map<BlockPos, Double> levels = new HashMap<>();
                Map<BlockPos, Integer> bottoms = new HashMap<>();
                for (long c : pipes.keySet()) {
                    BlockPos p = pos(c), head = columns.get(column(p));
                    if (head == null || p.getY() >= head.getY()) continue;
                    double own = levels.computeIfAbsent(head, h -> stands(level, h));
                    int bottom = bottoms.computeIfAbsent(head, h -> Wells.bottom(level, h));
                    if (p.getY() < bottom) continue;
                    long hc = cell(head);
                    n.heads.put(hc, head);
                    if (wasWet.contains(c) ? p.getY() >= own : p.getY() + JOIN > own) { // not standing in the water: its floor isn't under the surface
                        n.dry.computeIfAbsent(hc, k -> new HashSet<>()).add(c);
                        continue;
                    }
                    wetPipes.put(c, hc);
                    n.wet.computeIfAbsent(hc, k -> new HashSet<>()).add(c);
                    if (!wells.containsKey(hc)) {
                        // The well's node is the water around it; its own stands under that by what the ground resists.
                        double lv = Wells.level(level, new net.minecraft.world.level.ChunkPos(head)), resists = seep(level, head, fluid.density());
                        wells.put(hc, new PipeGraph.Well(lv, null, resists));
                        n.wells.put(hc, head);
                        n.wellZ.put(hc, lv);
                        n.seeped.put(hc, resists);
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
                    BlockState mine = level.getBlockState(pos(c));
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        long q = cell(pos(c).relative(d));
                        // One run only where both are open to each other (the wrench's to set).
                        if (!channelCells.contains(q) || !channelOpen(mine, d) || !channelOpen(level.getBlockState(pos(q)), d.getOpposite())) continue;
                        if (n.channelAt.putIfAbsent(q, start) == null) next.add(q);
                    }
                }
                n.channels.put(start, run);
                for (long c : run) tankCells.put(c, start);
                double area = run.size() * dev.concord.block.ChannelBlock.CAPACITY / (fluid.density() * dev.concord.block.ChannelBlock.DEPTH);
                vessels.put(start, new PipeGraph.Tank(FlueGraph.y(start) + 0.4, dev.concord.block.ChannelBlock.DEPTH,
                        Math.min(mass, run.size() * dev.concord.block.ChannelBlock.CAPACITY), 288.15, new double[fluid.shares()], area));
                channelSig.append('C').append(new java.util.TreeSet<>(run)).append(';');
            }
            // Whether each cell an end could spill into is open (a pipe's open sides, a pump's outlet): read
            // once, for the signature and the build. One shut in by a block, or opened again, is another network.
            Map<Long, Boolean> opens = new java.util.TreeMap<>();
            java.util.function.LongConsumer ask = q -> {
                if (pipes.containsKey(q) || tankCells.containsKey(q) || intakes.containsKey(q) || pumps.containsKey(q) || opens.containsKey(q)) return;
                BlockPos qp = pos(q);
                if (!level.isLoaded(qp)) return;
                boolean open = open(level, qp, level.getBlockState(qp));
                opens.put(q, open);
                watch.put(q, open);
            };
            pipes.forEach((c, cell) -> {
                for (int i = 0; i < 6; i++) if (dev.concord.sim.flows.Cells.open(cell.sides(), i)) ask.accept(dev.concord.sim.flows.Cells.side(c, i));
            });
            pumps.forEach((c, pm) -> ask.accept(dev.concord.sim.flows.Cells.step(c, pm.out())));
            StringBuilder over = new StringBuilder();
            new java.util.TreeMap<>(tanks).forEach((c, t) -> over.append(t.overflows() ? 'O' : 'F'));
            StringBuilder turned = new StringBuilder();
            new java.util.TreeMap<>(pumps).forEach((c, pm) -> turned.append('P').append(c).append(java.util.Arrays.toString(pm.in()))
                    .append(java.util.Arrays.toString(pm.out())).append(';'));
            StringBuilder open = new StringBuilder();
            opens.forEach((c, o) -> {
                if (o) open.append('E').append(c).append(';');
            });
            // The same as before: it carries on untouched, unbuilt.
            n.sig = signature(fid, pipes, tanks.keySet(), n.columns, intakes) + over + turned + new java.util.TreeMap<>(n.wet) + open + channelSig;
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
                same.dry.clear();
                same.dry.putAll(n.dry);
                same.heads.putAll(n.heads);
                out.add(same);
                continue;
            }
            n.b = PipeGraph.build(fluid, pipes, vessels, tankCells, intakes, pumps, wells, wetPipes, c -> opens.getOrDefault(c, false),
                    dev.concord.heat.Heat.ambient(level, anchor));
            // The gauges' charts, by place.
            for (int[] a : n.b.at.values()) {
                var r = charts.get(dev.concord.sim.flows.Carry.probe(n.b.cellOf, n.b.path, a[0], a[1]));
                if (r != null) n.probes.put(key(a[0], a[1]), r);
            }
            for (long t : n.b.tank.keySet()) {
                var r = tankCharts.get(String.valueOf(t));
                if (r != null) n.tanks.put(t, r);
            }
            for (var e : n.b.at.entrySet()) {
                Double share = pipeFilled.get(e.getKey());
                if (share != null && e.getKey().equals(n.b.cellOf.get(e.getValue()[0]))) n.b.net.filled(e.getValue()[0], share);
            }
            // And each pipe's flow, so a changed network doesn't start from still.
            carry(n, flows);
            out.add(n);
        }
        return out;
    }

    private static boolean channelOpen(BlockState s, Direction side) {
        return s.getBlock() instanceof dev.concord.block.ChannelBlock && dev.concord.block.ChannelBlock.opens(s, side);
    }

    private static String signature(String fluid, Map<Long, PipeGraph.Cell> pipes, Set<Long> tanks, Map<Long, List<BlockPos>> columns,
                                    Map<Long, PipeGraph.Intake> intakes) {
        StringBuilder b = new StringBuilder(fluid).append('|');
        new java.util.TreeMap<>(pipes).forEach((c, v) -> b.append(c).append(':').append(v.bore()).append('/').append(v.open()).append('/').append(v.sides()).append(';'));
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
            // Those that gave last second share what their chunk's ground gives this one.
            BUSY.keySet().removeIf(k -> k.startsWith(dim));
            for (var e : DRAWING.entrySet()) {
                if (!e.getKey().startsWith(dim) || e.getValue() < 1e-3) continue;
                BlockPos head = BlockPos.of(Long.parseLong(e.getKey().substring(dim.length())));
                BUSY.computeIfAbsent(dim + new net.minecraft.world.level.ChunkPos(head).toLong(), k -> new HashSet<>()).add(e.getKey());
            }
            DRAWING.keySet().removeIf(k -> k.startsWith(dim));
            // A well's own water comes back up at RISE; one still drawn says below how far down it's held.
            PULLED.entrySet().removeIf(e -> e.getKey().startsWith(dim) && e.getValue() <= RISE);
            PULLED.replaceAll((k, v) -> k.startsWith(dim) ? v - RISE : v);
        }
        for (Net n : nets) {
            pump(level, n);
            n.b.net.step(DT);
            pushed(level, n);
            // What seeps into each well, less what runs back: water rocking in its pipe isn't drawn.
            // (Every well has a seep: the ground always resists, Aquifer.seep is never 0.)
            for (var e : n.b.seep.entrySet()) n.drawn.merge(e.getKey(), n.b.net.flow(e.getValue()) * DT, Double::sum);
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
            if (risen(level, nets)) touched(level);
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
            net.displacement(pipe, set, dev.concord.sim.flows.Pumping.STIFFNESS, dev.concord.sim.flows.Pumping.RELIEF);
        }
    }

    /**
     * Once a second: what each well gave comes out of its chunk's aquifer, and its water stands where
     * the aquifer now is. True when a well's own water has fallen past a pipe (the network's to be built again).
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
            // The well's own water stands under the ground's by what it's drawn: what it gave over the second
            // against how the ground resisted (the second's flow, not the moment's: water rocks in the pipes).
            double pulled = Math.max(0, kg * n.seeped.getOrDefault(e.getKey(), 0.0) / (rho * Fluid.G));
            double own = lv - PULLED.merge(wellKey(level, e.getValue()), pulled, Math::max);
            // The ground gives less freely as its store empties, and to each well as more draw on it.
            Integer seep = n.b.seep.get(e.getKey());
            double resists = seep(level, e.getValue(), rho);
            if (seep != null) n.b.net.resistance(seep, resists);
            n.seeped.put(e.getKey(), resists);
            for (long c : n.wet.getOrDefault(e.getKey(), Set.of())) if (FlueGraph.y(c) >= own) moved = true;
        }
        return moved;
    }

    /**
     * Once a second, after every well has said how far it's drawn: whether a well's own water has risen
     * past a pipe standing dry in its shaft (the network's to be built again, with the pipe in the water).
     */
    private static boolean risen(ServerLevel level, List<Net> nets) {
        for (Net n : nets) {
            for (var e : n.dry.entrySet()) {
                BlockPos head = n.heads.get(e.getKey());
                if (head == null || !level.isLoaded(head)) continue;
                double own = stands(level, head);
                for (long c : e.getValue()) if (FlueGraph.y(c) + JOIN <= own) return true;
            }
        }
        return false;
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

    /**
     * Fresh water in the tank columns these blocks are part of (kg): water with no more salt than
     * `fresh` (a mass share). A column is counted once however many of its blocks are named.
     */
    public static double freshIn(ServerLevel level, java.util.Collection<BlockPos> tanks, double fresh) {
        double kg = 0;
        for (int[] at : freshNodes(level, tanks, fresh)) kg += NETS.get(level.dimension()).get(at[0]).b.net.mass(at[1]);
        return kg;
    }

    /** Takes so much fresh water from those columns, from each by what it holds; what came (kg). */
    public static double drawFresh(ServerLevel level, java.util.Collection<BlockPos> tanks, double fresh, double kg) {
        List<int[]> nodes = freshNodes(level, tanks, fresh);
        double held = 0;
        for (int[] at : nodes) held += NETS.get(level.dimension()).get(at[0]).b.net.mass(at[1]);
        double share = held <= 0 ? 0 : Math.min(1, Math.max(0, kg) / held);
        if (share <= 0) return 0;
        for (int[] at : nodes) {
            var net = NETS.get(level.dimension()).get(at[0]).b.net;
            net.mass(at[1], net.mass(at[1]) * (1 - share));
        }
        return held * share;
    }

    /** The fresh-water tank columns among some blocks, each once: its network's place in the list and its node. */
    private static List<int[]> freshNodes(ServerLevel level, java.util.Collection<BlockPos> tanks, double fresh) {
        List<int[]> out = new ArrayList<>();
        List<Net> nets = NETS.getOrDefault(level.dimension(), List.of());
        Set<Long> seen = new HashSet<>();
        for (BlockPos p : tanks) {
            for (int i = 0; i < nets.size(); i++) {
                Net n = nets.get(i);
                Integer node = tankNode(n, p);
                if (node == null) continue;
                if (seen.add((long) i << 32 | node) && n.fluid.equals("water")) {
                    Fluid f = Fluids.get(n.fluid);
                    int salt = f == null ? -1 : f.share("salt");
                    if (salt < 0 || n.b.net.share(node, salt) <= fresh) out.add(new int[]{i, node});
                }
                break;
            }
        }
        return out;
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
