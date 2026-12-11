package dev.concord.liquid;

import dev.concord.block.PipeBlock;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.PipeFlood;
import dev.concord.sim.flows.Rebuilds;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Liquids in the world (slice 4 of heat, gas and liquids). Every tank, intake, pump and well head
 * anchors a network: the pipes, pipe ports, tanks, intakes, pumps, well heads and channels joined to
 * it, of one fluid (the first a tank in it holds; water where only intakes or empty tanks say), built
 * with PipeGraph (LiquidGraphs) and stepped every tick (LiquidSteps). Tanks keep what they hold in
 * their block entities (LiquidStores); a tank of another fluid doesn't join, and nothing joins
 * through it: it's a network of its own. Ends in the air spill; a pipe past its rating bursts.
 *
 * <p>A change marks its place; next tick the networks at it and beside it are taken apart, with every
 * network sharing a stretch of joined cells with them (PipeFlood.reach), and flooded again from the
 * anchors there, as Power does with shafts: what a level-wide rebuild would make of that stretch, and
 * nothing else touched. An unchanged one carries on as it was and a changed one keeps its pipes'
 * pressures and flows. Every 30 s the whole level is built again, in case a change went unseen.
 */
public final class Liquids {
    private Liquids() {
    }

    private static final long REBUILD = 600;
    /** A stretch of joined cells bigger than this is left to a level-wide rebuild. */
    private static final int MAX_REACH = 16384;

    /** A level's networks, and what's to be found again. */
    private static final class Grid {
        final Set<BlockPos> anchors = new HashSet<>();
        /** Null until the first build. */
        List<LiquidNet> nets;
        final Map<Long, LiquidNet> byCell = new HashMap<>();
        /** Places that changed since the last build, and networks that asked to be built again. */
        final Set<Long> dirty = new LinkedHashSet<>();
        final Set<LiquidNet> stale = Collections.newSetFromMap(new IdentityHashMap<>());
        long built;
    }

    private static final Map<ResourceKey<Level>, Grid> GRIDS = new HashMap<>();

    private static Grid grid(Level level) {
        return GRIDS.computeIfAbsent(level.dimension(), k -> new Grid());
    }

    /** The network a cell's in (Cells.pack), or null. */
    static LiquidNet netAt(Level level, long cell) {
        Grid g = GRIDS.get(level.dimension());
        return g == null ? null : g.byCell.get(cell);
    }

    /** A level's networks, in the order they're stepped. */
    static List<LiquidNet> nets(Level level) {
        Grid g = GRIDS.get(level.dimension());
        return g == null || g.nets == null ? List.of() : g.nets;
    }

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            GRIDS.clear();
            LooseChannels.clear();
            Wells.clear();
            WellDraws.clear();
        });
    }

    /** A creative source's or sink's flow now (kg/s, as it should go) and the pressure where pipes join it (Pa over the outside's); null if it's in no network. */
    public static double[] feedReading(Level level, BlockPos pos) {
        long c = pos.asLong();
        for (LiquidNet n : nets(level)) {
            int[] f = n.b == null ? null : n.b.feed.get(c);
            if (f != null) return new double[]{n.b.net.flow(f[1]), n.b.net.gauge(f[0])};
        }
        return null;
    }

    /** An anchor (a tank, intake, pump or well head) loaded or set down. */
    public static void add(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        grid(level).anchors.add(pos.immutable());
        changed(level, pos);
    }

    /** An anchor unloaded or taken away. */
    public static void remove(Level level, BlockPos pos) {
        if (level.isClientSide) return; // the client unloads chunks too, and in singleplayer shares these maps
        grid(level).anchors.remove(pos);
        changed(level, pos);
    }

    /** Something a liquid goes through changed at a place (set down, broken, turned, opened or shut): the networks at it and beside it are found again next tick. */
    public static void changed(Level level, BlockPos pos) {
        if (!level.isClientSide) grid(level).dirty.add(pos.asLong());
    }

    /**
     * A block beside a pipe changed. Only a cell an end could spill into matters, and only when it
     * goes from open to shut or back: crops growing, farmland drying and water flowing don't rebuild.
     * (Pipes, tanks, pumps and the rest rebuild from their own placing and breaking.)
     */
    public static void neighbour(Level level, BlockPos at, BlockState now) {
        if (level.isClientSide) return;
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return;
        long c = at.asLong();
        for (int i = 0; i < 6; i++) {
            LiquidNet n = g.byCell.get(Cells.side(c, i));
            Boolean was = n == null ? null : n.opens.get(c);
            if (was != null && was != LiquidGraphs.open(level, at, now)) {
                g.dirty.add(c);
                return;
            }
        }
    }

    // ---- building ----

    private static List<BlockPos> sorted(Set<BlockPos> anchors) {
        List<BlockPos> out = new ArrayList<>(anchors);
        out.sort(null);
        return out;
    }

    private static void index(Grid g, LiquidNet n) {
        for (long c : n.cells) g.byCell.put(c, n);
    }

    /** Every network in the level built again from every anchor. */
    private static void rebuildAll(ServerLevel level, Grid g) {
        g.dirty.clear();
        g.stale.clear();
        List<LiquidNet> old = g.nets == null ? List.of() : g.nets;
        g.nets = new ArrayList<>(LiquidGraphs.build(level, sorted(g.anchors), g.anchors, old));
        g.byCell.clear();
        for (LiquidNet n : g.nets) index(g, n);
        g.built = level.getGameTime();
    }

    /**
     * Only what the changes touched (sim/flows/Rebuilds): the networks at each changed place and beside
     * it, those that asked, and every network sharing a stretch of joined cells with them, flooded again
     * from the anchors in that stretch in the level's order. That's what a level-wide rebuild would make
     * of it: no flood from outside it comes in.
     */
    private static void rebuildChanged(ServerLevel level, Grid g) {
        PipeFlood.World world = c -> LiquidGraphs.standing(level, BlockPos.of(c));
        Rebuilds.Plan<LiquidNet> plan = Rebuilds.plan(g.dirty, g.stale, g.byCell::get, n -> n.cells,
                seeds -> PipeFlood.reach(seeds, world, MAX_REACH), MAX_REACH);
        g.dirty.clear();
        g.stale.clear(); // only ever networks of the current list: every rebuild empties it
        if (plan == null) {
            rebuildAll(level, g);
            return;
        }
        if (plan.taken().isEmpty() && plan.reach().isEmpty()) return;
        List<BlockPos> anchors = new ArrayList<>();
        for (BlockPos a : sorted(g.anchors)) if (plan.reach().contains(a.asLong())) anchors.add(a);
        List<LiquidNet> old = new ArrayList<>();
        for (LiquidNet n : g.nets) if (plan.taken().contains(n)) old.add(n);
        g.nets.removeIf(plan.taken()::contains);
        for (LiquidNet n : old) for (long c : n.cells) g.byCell.remove(c, n);
        for (LiquidNet n : LiquidGraphs.build(level, anchors, g.anchors, old)) {
            g.nets.add(n);
            index(g, n);
        }
    }

    // ---- the tick ----

    /** Every tick (TickSchedule), with a second's and a half-second's work on their own cadences. */
    public static void step(ServerLevel level) {
        Grid g = grid(level);
        long now = level.getGameTime();
        boolean second = dev.concord.TickSchedule.LIQUID_SECOND.due(now), half = dev.concord.TickSchedule.LIQUID_HALF.due(now);
        if (g.nets == null || now - g.built > REBUILD) dev.concord.TickSchedule.timed("liquids: all built again", () -> rebuildAll(level, g));
        else if (!g.dirty.isEmpty() || !g.stale.isEmpty()) dev.concord.TickSchedule.timed("liquids: some built again", () -> rebuildChanged(level, g));
        List<LiquidNet> nets = g.nets;
        Map<BlockPos, Boolean> burst = new java.util.LinkedHashMap<>(); // where a pipe bursts, and whether it held steam
        if (second) WellDraws.second(level);
        boolean timing = dev.concord.TickSchedule.measuring();
        for (LiquidNet n : nets) {
            long t0 = timing ? System.nanoTime() : 0;
            BoilerPorts.before(level, n);
            EnginePorts.before(level, n);
            CondenserPorts.before(level, n);
            BeehivePorts.before(level, n);
            ByProductPorts.before(level, n);
            StillPorts.before(level, n);
            BarrelPorts.before(level, n);
            MachinePorts.before(level, n);
            GasholderPorts.before(level, n);
            SteamWalls.before(level, n);
            LiquidSteps.pump(level, n);
            long t1 = timing ? System.nanoTime() : 0;
            n.b.net.step(LiquidSteps.DT);
            long t2 = timing ? System.nanoTime() : 0;
            LiquidSteps.pushed(level, n);
            BoilerPorts.after(level, n);
            EnginePorts.after(level, n);
            CondenserPorts.after(level, n);
            BeehivePorts.after(level, n);
            ByProductPorts.after(level, n);
            StillPorts.after(level, n);
            BarrelPorts.after(level, n);
            MachinePorts.after(level, n);
            GasholderPorts.after(level, n);
            // What seeps into each well, less what runs back: water rocking in its pipe isn't drawn.
            // (Every well has a seep: the ground always resists, Aquifer.seep is never 0.)
            for (var e : n.b.seep.entrySet()) n.drawn.merge(e.getKey(), n.b.net.flow(e.getValue()) * LiquidSteps.DT, Double::sum);
            long t3 = timing ? System.nanoTime() : 0;
            if (timing) {
                dev.concord.TickSchedule.spent("liquids: ports", t1 - t0 + t3 - t2);
                dev.concord.TickSchedule.spent("liquids: solved", t2 - t1);
            }
            if (second) {
                LiquidStores.rain(level, n);
                LiquidStores.settle(n);
                LiquidStores.writeBack(level, n);
                LiquidSteps.channels(level, n);
                LiquidReadouts.record(level, n);
                SteamWalls.second(level, n);
                if (WellDraws.wells(level, n) | LiquidSteps.intakes(level, n)) g.stale.add(n);
            }
            if (half) {
                LiquidSteps.spills(level, n);
                for (BlockPos p : LiquidSteps.bursts(n)) burst.put(p, n.steam());
            }
            if (timing && (second || half)) dev.concord.TickSchedule.spent("liquids: the second's", System.nanoTime() - t3);
        }
        if (second) {
            LooseChannels.wet(level);
            g.stale.addAll(WellDraws.risen(level, nets));
            dev.concord.heat.Flues.sendView(level);
            WellDraws.record(level, g.anchors);
        }
        for (BlockPos p : burst.keySet()) {
            if (!(level.getBlockState(p).getBlock() instanceof PipeBlock)) continue;
            level.playSound(null, p, net.minecraft.sounds.SoundEvents.ITEM_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1f, 0.5f);
            if (burst.get(p)) { // steam: a cloud and its roar
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 40, 0.4, 0.4, 0.4, 0.15);
                level.playSound(null, p, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH, net.minecraft.sounds.SoundSource.BLOCKS, 1.5f, 0.6f);
            } else {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 30, 0.3, 0.3, 0.3, 0.2);
            }
            level.destroyBlock(p, false);
            for (var pl : level.players()) if (pl.blockPosition().closerThan(p, 32)) pl.displayClientMessage(Component.translatable("concord.pipe.burst"), true);
        }
    }
}
