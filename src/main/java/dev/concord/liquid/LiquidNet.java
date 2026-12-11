package dev.concord.liquid;

import dev.concord.heat.Readings;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.PipeGraph;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One liquid network as the game keeps it: what it was built from, its solver, and what's read off it. */
final class LiquidNet {
    PipeGraph.Built b;
    String fluid = "water";
    /** Every cell its flood took (pipes, tanks, intakes, channels, pumps, well heads): what Liquids finds it by. */
    final Set<Long> cells = new HashSet<>();
    /** Every cell an end of it could spill into, and whether it was open when it was built. */
    final Map<Long, Boolean> opens = new HashMap<>();
    /** Each tank column by its floor cell: its blocks bottom up. */
    final Map<Long, List<BlockPos>> columns = new HashMap<>();
    String sig = "";
    /** Readings, one a second: a pipe probe's (by node and pipe: kPa, L/s) and a tank's (by floor cell: m³, in L/s, out L/s). */
    final Map<Long, Readings> probes = new HashMap<>(), tanks = new HashMap<>();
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
    /** What its pipes reach that holds another fluid (each cell and its fluid): not joined, two fluids don't mix; the gauge says so. */
    final Map<Long, String> refused = new HashMap<>();
    final Map<Long, Long> channelAt = new HashMap<>();
    /** Every intake it reached, standing in water or not, by its cell. */
    final Map<Long, BlockPos> intakes = new HashMap<>();

    double density() {
        Fluid f = Fluids.get(fluid);
        return f == null ? 1000 : f.density();
    }

    /** A steam network (its pipes' walls condense it; flows read in kg/h). */
    boolean steam() {
        return Fluid.STEAM.name().equals(fluid);
    }

    /** A gas network (steam, coal gas): flows read in kg/h. */
    boolean gas() {
        Fluid f = Fluids.get(fluid);
        return f != null && f.gas();
    }

    /** A flow as its readings show it: L/s of a liquid, kg/h of a gas. */
    double shown(double kgPerSecond) {
        return gas() ? kgPerSecond * 3600 : kgPerSecond / density() * 1000;
    }

    /** Its steam pipes' walls (SteamWalls), worked out once a build; and what they condensed this tick (kg/s), for its traps. */
    SteamWalls.Walls walls;
    /**
     * What each engine's exhaust takes out of the steam at its node (EnginePorts, each tick): heat (W)
     * and what came out of it as water (kg/s). The walls' step applies it with their own.
     */
    final java.util.Map<Integer, double[]> exhausts = new java.util.HashMap<>();
    double condensing;
    /** The ammonia in that (kg/s): its traps' water carries it. */
    double condensingAmmonia;

    /** A real tank's node at a block (not a channel run's, which the network keeps as one too), or null. */
    Integer tankNode(BlockPos pos) {
        Integer node = b.tankAt.get(pos.asLong());
        return node != null && columns.containsKey(b.cellOf.get(node)) ? node : null;
    }

    /** A probe's key: its node and pipe. */
    static long key(int node, int pipe) {
        return (long) node << 32 | (pipe & 0xFFFFFFFFL);
    }
}
