package dev.concord.liquid;

import dev.concord.block.ChannelBlock;
import dev.concord.sim.flows.ChannelRuns;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Channel runs no liquid network reaches (their pipe cut off, or shut): a ditch keeps its water when
 * its supply stops. They hold what they had when they were cut off, plots go on drinking from them
 * as from any run, and a network that reaches them again takes their water in rather than starting
 * them dry. Grouped into runs again after every build. Per level and not saved, as a network's
 * channel water isn't.
 */
final class LooseChannels {
    private LooseChannels() {
    }

    private static final class Loose {
        /** Each loose run by its key (its least cell): its cells, and its water (kg). */
        final Map<Long, List<Long>> runs = new HashMap<>();
        final Map<Long, Double> mass = new HashMap<>();
        /** The run each loose cell is in. */
        final Map<Long, Long> runAt = new HashMap<>();
        /** How many open ends each run has with nothing beside them: its water runs out there. */
        final Map<Long, Integer> ends = new HashMap<>();
        /** Each loose cell's open sides as last seen loaded: an unloaded one isn't read (that would load its chunk). */
        final Map<Long, Integer> sides = new HashMap<>();
    }

    private static final Map<ResourceKey<Level>, Loose> LEVELS = new HashMap<>();

    private static Loose of(Level level) {
        return LEVELS.computeIfAbsent(level.dimension(), k -> new Loose());
    }

    static void clear() {
        LEVELS.clear();
    }

    /** Each loose cell's share of its run's water (kg), into a map of cell to water. */
    static void shares(Level level, Map<Long, Double> into) {
        Loose l = LEVELS.get(level.dimension());
        if (l == null) return;
        for (var e : l.runs.entrySet()) {
            double each = l.mass.getOrDefault(e.getKey(), 0.0) / e.getValue().size();
            for (long c : e.getValue()) into.put(c, each);
        }
    }

    /**
     * After a build: the loose cells a network now reaches leave (it took their water in), the
     * channel cells the replaced networks had that no network reaches now come loose with their water,
     * and what's loose is grouped into runs again (a cell no longer a channel, where it's loaded, is
     * dropped with its share).
     */
    static void settle(ServerLevel level, Set<Long> taken, Map<Long, Double> released) {
        Loose l = of(level);
        Map<Long, Double> cells = new HashMap<>();
        shares(level, cells);
        cells.keySet().removeAll(taken);
        released.forEach((c, kg) -> {
            if (!taken.contains(c)) cells.put(c, kg);
        });
        cells.keySet().removeIf(c -> {
            BlockPos p = BlockPos.of(c);
            return level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof ChannelBlock);
        });
        l.runs.clear();
        l.mass.clear();
        l.runAt.clear();
        l.ends.clear();
        if (cells.isEmpty()) return;
        l.sides.keySet().retainAll(cells.keySet());
        Map<Long, List<Long>> runs = ChannelRuns.runs(cells.keySet(), c -> {
            BlockPos p = BlockPos.of(c);
            if (!level.isLoaded(p)) return l.sides.getOrDefault(c, 0);
            BlockState s = level.getBlockState(p);
            int open = s.getBlock() instanceof ChannelBlock ? ChannelBlock.sides(s) : 0;
            l.sides.put(c, open);
            return open;
        });
        for (var e : runs.entrySet()) {
            double kg = 0;
            int ends = 0;
            for (long c : e.getValue()) {
                kg += cells.getOrDefault(c, 0.0);
                l.runAt.put(c, e.getKey());
                if (level.isLoaded(BlockPos.of(c))) ends += LiquidGraphs.channelEnds(level, c).size();
            }
            if (ends > 0) l.ends.put(e.getKey(), ends);
            l.runs.put(e.getKey(), new ArrayList<>(e.getValue()));
            l.mass.put(e.getKey(), kg);
        }
    }

    /** Takes a share of the water in the loose run a channel is in (as LiquidStores.takeFromChannel); what came (kg). */
    static double take(Level level, BlockPos channel, double share) {
        Loose l = LEVELS.get(level.dimension());
        Long run = l == null ? null : l.runAt.get(channel.asLong());
        if (run == null) return 0;
        double held = l.mass.getOrDefault(run, 0.0), take = held * Math.max(0, Math.min(1, share));
        l.mass.put(run, held - take);
        return take;
    }

    /** The loose run a channel is in: {its water (kg), its cells}; null if it's in none. */
    static double[] reading(Level level, BlockPos channel) {
        Loose l = LEVELS.get(level.dimension());
        Long run = l == null ? null : l.runAt.get(channel.asLong());
        return run == null ? null : new double[]{l.mass.getOrDefault(run, 0.0), l.runs.get(run).size()};
    }

    /** What an open end lets out of a loose run a second (kg): it's empty in moments, as one in a network is. */
    private static final double END_RUNS = 5;

    /** Once a second: open ends let their runs' water out, and each loose run's blocks show whether there's water in it (as a network's do). */
    static void wet(ServerLevel level) {
        Loose l = LEVELS.get(level.dimension());
        if (l == null) return;
        l.ends.forEach((run, n) -> l.mass.computeIfPresent(run, (k, kg) -> Math.max(0, kg - END_RUNS * n)));
        for (var e : l.runs.entrySet()) {
            boolean wet = l.mass.getOrDefault(e.getKey(), 0.0) >= 0.5;
            for (long c : e.getValue()) {
                BlockPos p = BlockPos.of(c);
                if (!level.isLoaded(p)) continue;
                BlockState s = level.getBlockState(p);
                if (s.getBlock() instanceof ChannelBlock && s.getValue(ChannelBlock.WET) != wet) level.setBlock(p, s.setValue(ChannelBlock.WET, wet), 2);
            }
        }
    }
}
