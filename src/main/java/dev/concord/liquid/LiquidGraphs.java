package dev.concord.liquid;

import dev.concord.block.ChannelBlock;
import dev.concord.block.IntakeBlockEntity;
import dev.concord.block.PipeBlock;
import dev.concord.block.PipePortBlock;
import dev.concord.block.TankBlockEntity;
import dev.concord.heat.Readings;
import dev.concord.sim.flows.Carry;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.ChannelRuns;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.PipeFlood;
import dev.concord.sim.flows.Parcel;
import dev.concord.sim.flows.PipeGraph;
import dev.concord.sim.flows.Shaft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Building liquid networks from the blocks: what stands at each cell (PipeFlood says what joins what),
 * each anchor's flood read into a PipeGraph, and what an old network held carried over by place.
 */
final class LiquidGraphs {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** Refusals already in the log (a level, the cell, the two fluids): each is said once. */
    private static final Set<String> REFUSALS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private LiquidGraphs() {
    }

    static final int MAX_CELLS = 2048;

    /** A cell is BlockPos.asLong (sim/flows/Cells). */
    private static long cell(BlockPos p) {
        return p.asLong();
    }

    private static BlockPos pos(long c) {
        return BlockPos.of(c);
    }

    static boolean pipe(BlockState s) {
        return s.getBlock() instanceof PipeBlock || s.getBlock() instanceof PipePortBlock;
    }

    /** Whether an end could spill into a cell: it isn't a whole block, nor a pipe. */
    static boolean open(BlockGetter level, BlockPos at, BlockState s) {
        return !s.isCollisionShapeFullBlock(level, at) && !pipe(s);
    }

    /** A channel's open sides with no channel beside them and room beyond: the cells its water runs out into. */
    static List<Long> channelEnds(BlockGetter level, long cell) {
        BlockPos p = pos(cell);
        BlockState s = level.getBlockState(p);
        List<Long> out = new ArrayList<>();
        if (!(s.getBlock() instanceof ChannelBlock)) return out;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!ChannelBlock.opens(s, d)) continue;
            BlockPos q = p.relative(d);
            if (level instanceof net.minecraft.world.level.LevelReader r && !r.hasChunkAt(q)) continue;
            BlockState o = level.getBlockState(q);
            if (!(o.getBlock() instanceof ChannelBlock) && open(level, q, o)) out.add(q.asLong());
        }
        return out;
    }

    static int[] vec(Direction d) {
        return new int[]{d.getStepX(), d.getStepY(), d.getStepZ()};
    }

    /** What stands at a place, as PipeFlood asks it (null: nothing a liquid goes through, or not loaded). */
    static PipeFlood.At standing(ServerLevel level, BlockPos p) {
        if (!level.isLoaded(p)) return null;
        BlockState s = level.getBlockState(p);
        var be = level.getBlockEntity(p);
        if (be instanceof TankBlockEntity t) return PipeFlood.At.tank(t.fluid());
        if (be instanceof IntakeBlockEntity) return PipeFlood.At.INTAKE;
        if (be instanceof dev.concord.block.FeedBlockEntity f && f.kind().liquid) return PipeFlood.At.source(f.kind().source ? f.fluid() : "");
        if (be instanceof dev.concord.steam.BoilerPortBlockEntity bp) return PipeFlood.At.feed(bp.fluid());
        // A condenser's shell takes steam; its hotwell and a steam trap give water (a trap never on the side it drains).
        if (be instanceof dev.concord.steam.CondenserBlockEntity) return PipeFlood.At.feed("");
        if (be instanceof dev.concord.steam.HotwellBlockEntity) return PipeFlood.At.feed("water");
        if (be instanceof dev.concord.steam.SteamTrapBlockEntity t) return PipeFlood.At.feed("water", t.sides());
        if (be instanceof dev.concord.block.BeehiveDoorBlockEntity d) return PipeFlood.At.feed("water", d.sides());
        if (be instanceof PipeFeed f) return f.at();
        if (s.getBlock() instanceof PipeBlock) return PipeFlood.At.pipe(PipeBlock.sides(level, p, s));
        if (pipe(s)) return PipeFlood.At.PIPE;
        if (s.getBlock() instanceof ChannelBlock) return PipeFlood.At.channel(ChannelBlock.sides(s));
        Direction[] faces = ports(s);
        if (faces != null) return PipeFlood.At.pump(vec(faces[0]), vec(faces[1]));
        if (be instanceof dev.concord.block.WellBlockEntity) return PipeFlood.At.WELL;
        return null;
    }

    /**
     * What joins the networks as a pump does, by its inlet and its outlet: a pump, or a steam
     * engine's cylinder (its valve chest's inlet, its exhaust opposite; the engine meters what goes
     * through, EnginePorts), or a condenser's water box (its tubes between, CondenserPorts), or a still's worm
     * (its coil's tub, StillPorts), or a check
     * valve (nothing drives its link: it's only one-way). Null: none.
     */
    static Direction[] ports(BlockState s) {
        if (s.getBlock() instanceof dev.concord.block.PumpBlock) return new Direction[]{dev.concord.block.PumpBlock.inlet(s), dev.concord.block.PumpBlock.outlet(s)};
        if (s.getBlock() instanceof dev.concord.steam.CylinderBlock) return new Direction[]{dev.concord.steam.CylinderBlock.inlet(s), dev.concord.steam.CylinderBlock.exhaust(s)};
        if (s.getBlock() instanceof dev.concord.steam.WaterBoxBlock) return new Direction[]{dev.concord.steam.WaterBoxBlock.inlet(s), dev.concord.steam.WaterBoxBlock.outlet(s)};
        if (s.getBlock() instanceof dev.concord.block.StillWormBlock) return new Direction[]{dev.concord.block.StillWormBlock.inlet(s), dev.concord.block.StillWormBlock.outlet(s)};
        if (s.getBlock() instanceof dev.concord.block.CheckValveBlock) return new Direction[]{dev.concord.block.CheckValveBlock.inlet(s), dev.concord.block.CheckValveBlock.outlet(s)};
        if (s.getBlock() instanceof dev.concord.block.StopValveBlock) return dev.concord.block.StopValveBlock.ends(s);
        return null;
    }

    static long column(BlockPos p) {
        return ChunkPos.asLong(p.getX(), p.getZ());
    }

    /** The well heads loaded among some anchors, by their column (x, z). */
    private static Map<Long, BlockPos> wellColumns(ServerLevel level, Collection<BlockPos> anchors) {
        Map<Long, BlockPos> out = new HashMap<>();
        for (BlockPos a : anchors) {
            if (level.isLoaded(a) && level.getBlockEntity(a) instanceof dev.concord.block.WellBlockEntity) out.put(column(a), a);
        }
        return out;
    }

    /**
     * The head of water over the middle of an intake (Pa), up to the water's surface: the half of its
     * own block (it stands in water) plus every water block above it. 0 if it isn't in water.
     */
    static double head(ServerLevel level, BlockPos intake) {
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

    /**
     * Each pipe's flow by where it runs (its path's first and last cell; a pump's and a well's seep by
     * their own cell), for a rebuild to carry over: the same run is the same pipe however the rest changed.
     */
    private static void flows(LiquidNet n, Map<String, Double> into) {
        var net = n.b.net;
        Carry.flows(n.b.path, net::flow, into);
        n.b.pump.forEach((c, pipe) -> into.put("P" + c, net.flow(pipe)));
        n.b.seep.forEach((c, pipe) -> into.put("W" + c, net.flow(pipe)));
    }

    private static void carry(LiquidNet n, Map<String, Double> flows) {
        var net = n.b.net;
        Carry.flows(n.b.path, flows, net::flow); // by where each runs, either way round
        n.b.pump.forEach((c, pipe) -> {
            Double q = flows.get("P" + c);
            if (q != null) net.flow(pipe, q);
        });
        n.b.seep.forEach((c, pipe) -> {
            Double q = flows.get("W" + c);
            if (q != null) net.flow(pipe, q);
        });
    }

    /**
     * The networks flooded from these anchors, in this order (where two networks could each take a
     * cell, the same one always does): from every anchor in the level, or from those in one stretch
     * of joined cells that no other network reaches into. The old networks being replaced hand over
     * what they held first: their tanks are written back, and their pipes' contents, flows and charts
     * are kept by place. One built from the same as an old one is that one, carrying on.
     */
    static List<LiquidNet> build(ServerLevel level, List<BlockPos> anchors, Collection<BlockPos> allAnchors, Collection<LiquidNet> old) {
        Map<Long, Double> pipeFilled = new HashMap<>();
        // What each key junction and each channel cell held, as parcels: a rebuild keeps how warm it was and what it carried.
        Map<Long, Parcel> pipeHeld = new HashMap<>(), channelMass = new HashMap<>(), fromOld = new HashMap<>();
        Map<String, LiquidNet> bySig = new HashMap<>();
        Map<String, Double> flows = new HashMap<>();
        Set<Long> wasWet = new HashSet<>();
        Map<String, Readings> charts = new HashMap<>(), tankCharts = new HashMap<>();
        for (LiquidNet n : old) {
            LiquidStores.writeBack(level, n);
            bySig.put(n.sig, n);
            flows(n, flows);
            n.probes.forEach((k, r) -> charts.put(Carry.probe(n.b.cellOf, n.b.path, (int) (k >> 32), (int) (long) k), r));
            n.tanks.forEach((k, r) -> tankCharts.put(String.valueOf(k), r));
            for (Set<Long> w : n.wet.values()) wasWet.addAll(w);
            // A channel run's water is kept by its cells, each its share: runs can join or part.
            for (var e : n.channels.entrySet()) {
                Integer node = n.b.tank.get(e.getKey());
                if (node == null) continue;
                Parcel run = LiquidStores.held(n, node);
                for (long c : e.getValue()) fromOld.put(c, run.weighing(run.kg() / e.getValue().size()));
            }
            // A key cell reads as its own junction: keep how full it is, not its mass (its volume can change
            // with the layout, and its pressure goes with the one over the other).
            for (var e : n.b.at.entrySet()) {
                Long c = n.b.cellOf.get(e.getValue()[0]);
                if (e.getKey().equals(c)) {
                    pipeFilled.put(c, n.b.net.filled(e.getValue()[0]));
                    pipeHeld.put(c, LiquidStores.held(n, e.getValue()[0]));
                }
            }
        }
        // Runs no network reached hold their water too (LooseChannels): one that reaches them now takes it in.
        LooseChannels.shares(level, channelMass);
        channelMass.putAll(fromOld);
        List<LiquidNet> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        PipeFlood.World world = c -> standing(level, pos(c));
        Map<Long, BlockPos> wellColumns = null;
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
                pipes.put(c, s.getBlock() instanceof PipeBlock pb ? new PipeGraph.Cell(pb.bore(level, p, s), s.getValue(PipeBlock.VALVE) / 4.0, PipeBlock.sides(level, p, s), pb.material())
                        : new PipeGraph.Cell(PipePortBlock.bore(level, p), 1));
            }
            // A well head's riser: the pipe up its shaft passes through it, to whatever's on top.
            for (long c : found.wells()) pipes.put(c, new PipeGraph.Cell(0.05, 1, true));
            for (long c : found.tanks()) if (level.getBlockEntity(pos(c)) instanceof TankBlockEntity t) tankBlocks.put(c, t);
            Map<Long, dev.concord.sim.flows.Feed> feeds = new java.util.TreeMap<>();
            for (long c : found.intakes()) {
                if (level.getBlockEntity(pos(c)) instanceof dev.concord.block.FeedBlockEntity f) feeds.put(c, f.feed());
                else if (level.getBlockEntity(pos(c)) instanceof dev.concord.steam.BoilerPortBlockEntity bp) feeds.put(c, bp.feed());
                else if (level.getBlockEntity(pos(c)) instanceof dev.concord.steam.CondenserBlockEntity cb) feeds.put(c, cb.feed());
                else if (level.getBlockEntity(pos(c)) instanceof dev.concord.steam.HotwellBlockEntity hb) feeds.put(c, hb.feed());
                else if (level.getBlockEntity(pos(c)) instanceof dev.concord.steam.SteamTrapBlockEntity tb) feeds.put(c, tb.feed());
                else if (level.getBlockEntity(pos(c)) instanceof dev.concord.block.BeehiveDoorBlockEntity db) feeds.put(c, db.feed());
                else if (level.getBlockEntity(pos(c)) instanceof PipeFeed pf) feeds.put(c, pf.feed());
                else intakeBlocks.put(c, pos(c));
            }
            for (long c : found.pumps()) pumpBlocks.put(c, pos(c));
            String held = found.fluid();
            final String fid = held == null ? "water" : held;
            Fluid fluid = Fluids.get(fid);
            // Liquids, steam (a boiler's steam valve's) and coal gas (an oven's offtake's); other gases go in flues.
            if (fluid == null || !Fluids.piped(fid)) continue; // by name: a data file can replace it
            if (!fid.equals("water")) intakeBlocks.clear(); // intakes give water
            if (fluid.gas()) tankBlocks.clear(); // an empty tank joins anything, but holds no steam
            // Tank vessels: a box of tank cells, or else each stack a column, by their key (Vessels).
            LiquidNet n = new LiquidNet();
            n.fluid = fid;
            // What it reached of another fluid: the fluid a network's first tank or source named holds, the rest are left out.
            found.refused().forEach((c, other) -> {
                if (other.equals(fid)) return;
                n.refused.put(c, other);
                if (REFUSALS.add(level.dimension().location() + " " + c + " " + fid + " " + other)) {
                    LOGGER.info("Concord: a {} line didn't join the {} at {}: a line holds one fluid", fid, other, pos(c).toShortString());
                }
            });
            n.cells.addAll(found.pipes());
            n.cells.addAll(found.tanks());
            n.cells.addAll(found.intakes());
            n.cells.addAll(found.channels());
            n.cells.addAll(found.pumps());
            n.cells.addAll(found.wells());
            Map<Long, Long> tankCells = new HashMap<>();
            Map<Long, PipeGraph.Tank> tanks = new HashMap<>();
            Map<Long, dev.concord.sim.flows.Vessels.Vessel> grouped = dev.concord.sim.flows.Vessels.of(tankBlocks.keySet());
            for (long c : tankBlocks.keySet()) {
                var v = grouped.get(c);
                long fc = v.key();
                tankCells.put(c, fc);
                if (n.columns.containsKey(fc)) continue;
                List<BlockPos> col = new ArrayList<>();
                double mass = 0, heat = 0;
                double[] sh = new double[fluid.shares()];
                for (long q : v.cells()) {
                    TankBlockEntity t = tankBlocks.get(q);
                    col.add(pos(q));
                    mass += t.mass();
                    heat += t.mass() * t.kelvin();
                    double[] ts = t.shares();
                    for (int i = 0; i < sh.length && i < ts.length; i++) sh[i] += t.mass() * ts[i];
                }
                if (mass > 0) for (int i = 0; i < sh.length; i++) sh[i] /= mass;
                n.columns.put(fc, col);
                tanks.put(fc, new PipeGraph.Tank(v.floorY(), v.height(), mass, mass > 0 ? heat / mass : 288.15, sh, v.area(), true)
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
                Direction[] faces = ports(level.getBlockState(e.getValue()));
                if (faces == null) continue;
                var kind = level.getBlockState(e.getValue()).getBlock();
                double bore = kind instanceof dev.concord.steam.WaterBoxBlock ? dev.concord.steam.WaterBoxBlock.BORE
                        : kind instanceof dev.concord.block.CheckValveBlock ? dev.concord.block.CheckValveBlock.BORE
                        : kind instanceof dev.concord.block.StopValveBlock ? dev.concord.block.StopValveBlock.BORE : 0.05;
                pumps.put(e.getKey(), new PipeGraph.Pump(vec(faces[0]), vec(faces[1]), bore, !(kind instanceof dev.concord.block.StopValveBlock)));
                n.pumps.put(e.getKey(), e.getValue());
            }
            // Wells: a pipe in a well's shaft standing in its water draws from it (fresh water only). Its own
            // water, drawn down as it is: a wet pipe stays wet until that's at its floor, a dry one joins over it (Shaft).
            Map<Long, PipeGraph.Well> wells = new HashMap<>();
            Map<Long, Long> wetPipes = new HashMap<>();
            if (fid.equals("water")) {
                if (wellColumns == null) wellColumns = wellColumns(level, allAnchors);
                Map<BlockPos, Double> levels = new HashMap<>();
                Map<BlockPos, Integer> bottoms = new HashMap<>();
                for (long c : pipes.keySet()) {
                    BlockPos p = pos(c), head = wellColumns.get(column(p));
                    if (head == null || p.getY() >= head.getY()) continue;
                    double own = levels.computeIfAbsent(head, h -> WellDraws.stands(level, h));
                    int bottom = bottoms.computeIfAbsent(head, h -> Wells.bottom(level, h));
                    if (!Shaft.in(p.getY(), head.getY(), bottom)) continue;
                    long hc = cell(head);
                    n.heads.put(hc, head);
                    if (Shaft.dry(wasWet.contains(c), p.getY(), own)) { // not standing in the water: its floor isn't under the surface
                        n.dry.computeIfAbsent(hc, k -> new HashSet<>()).add(c);
                        continue;
                    }
                    wetPipes.put(c, hc);
                    n.wet.computeIfAbsent(hc, k -> new HashSet<>()).add(c);
                    if (!wells.containsKey(hc)) {
                        // The well's node is the water around it; its own stands under that by what the ground resists.
                        double lv = Wells.level(level, new ChunkPos(head)), resists = WellDraws.seep(level, head, fluid.density());
                        wells.put(hc, new PipeGraph.Well(lv, null, resists));
                        n.wells.put(hc, head);
                        n.wellZ.put(hc, lv);
                        n.seeped.put(hc, resists);
                    }
                }
            }
            // Channel runs (water only, ChannelRuns): each an open trough, a pipe against any of its blocks feeding it.
            Map<Long, PipeGraph.Tank> vessels = new HashMap<>(tanks);
            StringBuilder channelSig = new StringBuilder();
            List<long[]> channelEnds = new ArrayList<>(); // {run, cell, the cell its water runs out into}
            if (fid.equals("water")) {
                Map<Long, List<Long>> runs = ChannelRuns.runs(channelCells, c -> ChannelBlock.sides(level.getBlockState(pos(c))));
                for (var r : runs.entrySet()) {
                    long start = r.getKey();
                    List<Long> run = r.getValue();
                    Parcel mass = Parcel.none(fid);
                    for (long c : run) {
                        n.channelAt.put(c, start);
                        Parcel had = channelMass.get(c);
                        if (had != null) mass = mass.plus(had);
                    }
                    n.channels.put(start, run);
                    for (long c : run) tankCells.put(c, start);
                    vessels.put(start, ChannelRuns.trough(start, run.size(), mass, fluid.density(), ChannelBlock.CAPACITY, ChannelBlock.DEPTH, fluid.shares()));
                    channelSig.append('C').append(new TreeSet<>(run)).append(';');
                    for (long c : run) for (long face : channelEnds(level, c)) {
                        channelEnds.add(new long[]{start, c, face});
                        channelSig.append('X').append(face).append(';');
                    }
                }
            }
            // Whether each cell an end could spill into is open (a pipe's open sides, a pump's outlet): read
            // once, for the signature and the build. One shut in by a block, or opened again, is another network.
            Map<Long, Boolean> opens = new TreeMap<>();
            java.util.function.LongConsumer ask = q -> {
                if (pipes.containsKey(q) || tankCells.containsKey(q) || intakes.containsKey(q) || pumps.containsKey(q) || opens.containsKey(q)) return;
                BlockPos qp = pos(q);
                if (!level.isLoaded(qp)) return;
                opens.put(q, open(level, qp, level.getBlockState(qp)));
            };
            pipes.forEach((c, cell) -> {
                for (int i = 0; i < 6; i++) if (Cells.open(cell.sides(), i)) ask.accept(Cells.side(c, i));
            });
            pumps.forEach((c, pm) -> ask.accept(Cells.step(c, pm.out())));
            // And what's beside a channel's open sides (its ends spill there while it's open): so a crop
            // growing or farmland drying there is no rebuild, only a block shutting it or taken away.
            for (long c : channelCells) {
                BlockState cs = level.getBlockState(pos(c));
                if (!(cs.getBlock() instanceof ChannelBlock)) continue;
                for (Direction d : Direction.Plane.HORIZONTAL) if (ChannelBlock.opens(cs, d)) ask.accept(pos(c).relative(d).asLong());
            }
            n.opens.putAll(opens);
            StringBuilder over = new StringBuilder();
            new TreeMap<>(tanks).forEach((c, t) -> over.append(t.overflows() ? 'O' : 'F'));
            StringBuilder turned = new StringBuilder();
            new TreeMap<>(pumps).forEach((c, pm) -> turned.append('P').append(c).append(java.util.Arrays.toString(pm.in()))
                    .append(java.util.Arrays.toString(pm.out())).append(';'));
            StringBuilder open = new StringBuilder();
            opens.forEach((c, o) -> {
                if (o) open.append('E').append(c).append(';');
            });
            // The same as before: it carries on untouched, unbuilt.
            StringBuilder feedSig = new StringBuilder();
            feeds.forEach((c, f) -> feedSig.append('Q').append(c).append(f.signature()).append(';'));
            n.sig = signature(fid, pipes, tanks.keySet(), n.columns, intakes) + over + turned + new TreeMap<>(n.wet) + open + channelSig + feedSig;
            LiquidNet same = bySig.get(n.sig);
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
                // What isn't in the signature but is watched: an intake standing dry, and the cells it was found by.
                same.intakes.clear();
                same.intakes.putAll(n.intakes);
                same.cells.clear();
                same.cells.addAll(n.cells);
                same.opens.clear();
                same.opens.putAll(n.opens);
                same.refused.clear();
                same.refused.putAll(n.refused);
                out.add(same);
                continue;
            }
            n.b = PipeGraph.build(fluid, pipes, vessels, tankCells, intakes, pumps, wells, wetPipes, feeds, c -> opens.getOrDefault(c, false),
                    dev.concord.heat.Heat.ambient(level, anchor));
            for (long[] e : channelEnds) PipeGraph.openEnd(n.b, e[0], e[1], e[2]);
            creativeJoins(n, feeds, vessels, tankCells, level);
            // The gauges' charts, by place.
            for (int[] a : n.b.at.values()) {
                var r = charts.get(Carry.probe(n.b.cellOf, n.b.path, a[0], a[1]));
                if (r != null) n.probes.put(LiquidNet.key(a[0], a[1]), r);
            }
            for (long t : n.b.tank.keySet()) {
                var r = tankCharts.get(String.valueOf(t));
                if (r != null) n.tanks.put(t, r);
            }
            for (var e : n.b.at.entrySet()) {
                Double share = pipeFilled.get(e.getKey());
                if (share != null && e.getKey().equals(n.b.cellOf.get(e.getValue()[0]))) {
                    // How full, then how warm: a gas keeps its pressure with both (p goes with mass × temperature), and what it carried.
                    n.b.net.filled(e.getValue()[0], share);
                    Parcel had = pipeHeld.get(e.getKey());
                    if (had != null && had.fluid().equals(n.fluid)) {
                        n.b.net.temperature(e.getValue()[0], had.kelvin());
                        double[] sh = new double[fluid.shares()];
                        for (int i = 0; i < sh.length; i++) sh[i] = had.share(i);
                        n.b.net.shares(e.getValue()[0], sh);
                    }
                }
            }
            // And each pipe's flow, so a changed network doesn't start from still.
            carry(n, flows);
            out.add(n);
        }
        // What the old networks' runs held that no new one reaches is kept loose, not lost.
        Set<Long> taken = new HashSet<>();
        for (LiquidNet n : out) taken.addAll(n.channelAt.keySet());
        LooseChannels.settle(level, taken, fromOld);
        return out;
    }

    /**
     * A creative source or sink straight against a tank, an intake or another feed (a boiler's valve):
     * joined by a short stub of 50 mm, as a pump's face is (PipeFlood takes them in together).
     */
    private static void creativeJoins(LiquidNet n, Map<Long, dev.concord.sim.flows.Feed> feeds, Map<Long, PipeGraph.Tank> vessels,
                                      Map<Long, Long> tankCells, ServerLevel level) {
        var net = n.b.net;
        for (long c : feeds.keySet()) {
            if (!(level.getBlockEntity(pos(c)) instanceof dev.concord.block.FeedBlockEntity)) continue;
            int mine = n.b.feed.get(c)[0];
            for (Direction d : Direction.values()) {
                long q = pos(c).relative(d).asLong();
                Integer other = null;
                boolean tank = false;
                if (n.b.tankAt.containsKey(q) && !n.channelAt.containsKey(q)) {
                    other = n.b.tankAt.get(q);
                    tank = true;
                } else if (n.b.intake.containsKey(q)) {
                    other = n.b.intake.get(q);
                } else if (n.b.feed.containsKey(q)) {
                    // Two creative ones side by side: joined once, from the lesser cell.
                    if (level.getBlockEntity(pos(q)) instanceof dev.concord.block.FeedBlockEntity && q < c) continue;
                    other = n.b.feed.get(q)[0];
                }
                if (other == null) continue;
                int p = net.pipe(mine, other, 0.5, 0.05);
                if (tank) net.port(p, other, PipeGraph.port(vessels, tankCells, c, q));
                n.b.bore.put(p, 0.05);
                n.b.path.put(p, List.of(c, q));
            }
        }
    }

    private static String signature(String fluid, Map<Long, PipeGraph.Cell> pipes, Set<Long> tanks, Map<Long, List<BlockPos>> columns,
                                    Map<Long, PipeGraph.Intake> intakes) {
        StringBuilder b = new StringBuilder(fluid).append('|');
        new TreeMap<>(pipes).forEach((c, v) -> b.append(c).append(':').append(v.bore()).append('/').append(v.open()).append('/').append(v.sides()).append(';'));
        new TreeSet<>(tanks).forEach(t -> b.append('T').append(t).append('x').append(columns.get(t).size())
                .append('^').append(columns.get(t).get(columns.get(t).size() - 1).asLong()).append(';')); // its far corner: its shape
        // Only whether an intake stands in water: how deep is read again each second (LiquidSteps.intakes).
        new TreeSet<>(intakes.keySet()).forEach(c -> b.append('I').append(c).append(';'));
        return b.toString();
    }
}
