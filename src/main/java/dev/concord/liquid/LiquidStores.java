package dev.concord.liquid;

import dev.concord.block.TankBlockEntity;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.Parcel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the networks hold and the world keeps: tanks written back into their blocks, and what the
 * settlements take out (a channel's water for its plots, fresh water from tanks).
 */
public final class LiquidStores {
    private LiquidStores() {
    }

    /** What a network's tanks hold goes into their blocks, bottom up a layer at a time. */
    static void writeBack(ServerLevel level, LiquidNet n) {
        var net = n.b.net;
        Fluid fluid = Fluids.get(n.fluid);
        double full = fluid == null ? 1000 : fluid.density() * TankBlockEntity.VOLUME;
        for (var e : n.columns.entrySet()) {
            Integer node = n.b.tank.get(e.getKey());
            if (node == null) continue;
            double left = net.mass(node), k = net.temperature(node);
            double[] sh = new double[fluid == null ? 1 : fluid.shares()];
            for (int i = 0; i < sh.length; i++) sh[i] = net.share(node, i);
            List<BlockPos> cells = e.getValue();
            List<Long> packed = new ArrayList<>(cells.size());
            for (BlockPos p : cells) packed.add(p.asLong());
            double[] each = dev.concord.sim.flows.Vessels.fill(packed, left, full);
            for (int i = 0; i < cells.size(); i++) {
                BlockPos p = cells.get(i);
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof TankBlockEntity t) t.hold(n.fluid, each[i], k, sh);
            }
        }
    }

    /**
     * Rain into its open tanks, a second's worth: a water tank set to run over catches what falls on each
     * of its top blocks the rain reaches (sim/flows/Rain), by the place's rainfall, up to full.
     */
    static void rain(ServerLevel level, LiquidNet n) {
        if (!level.isRaining() || n.columns.isEmpty() || !n.fluid.equals("water")) return;
        Fluid fluid = Fluids.get(n.fluid);
        double full = fluid == null ? 1000 : fluid.density() * TankBlockEntity.VOLUME;
        var net = n.b.net;
        for (var e : n.columns.entrySet()) {
            Integer node = n.b.tank.get(e.getKey());
            BlockPos key = BlockPos.of(e.getKey());
            if (node == null || !(level.getBlockEntity(key) instanceof TankBlockEntity t) || !t.overflows()) continue;
            java.util.Map<Long, BlockPos> tops = new java.util.HashMap<>();
            for (BlockPos p : e.getValue()) tops.merge(ChunkPos.asLong(p.getX(), p.getZ()), p, (a, b) -> a.getY() >= b.getY() ? a : b);
            int open = 0;
            for (BlockPos p : tops.values()) if (level.isRainingAt(p.above())) open++;
            if (open == 0) continue;
            Parcel held = held(n, node);
            double add = dev.concord.sim.flows.Rain.caught(open, dev.concord.settlement.Soils.climate(level, key).rainfall(), 1, full * e.getValue().size() - held.kg());
            if (add <= 0) continue;
            hold(n, node, held.plus(Parcel.of(n.fluid, add, dev.concord.heat.Heat.ambient(level, key))));
        }
    }

    /**
     * Takes a share of the water in the channel run a block is part of, for a plot it waters (a parcel; none if
     * it's dry or fed by nothing). Each plot taking a small share as its turn comes, a run settles
     * holding what it's fed over about a minute, and its plots get what it's fed between them.
     */
    public static Parcel takeFromChannel(ServerLevel level, BlockPos channel, double share) {
        long c = channel.asLong();
        for (LiquidNet n : Liquids.nets(level)) {
            Long run = n.channelAt.get(c);
            Integer node = run == null ? null : n.b.tank.get(run);
            if (node == null) continue;
            Parcel held = held(n, node), take = held.part(held.kg() * Math.max(0, Math.min(1, share)));
            n.b.net.mass(node, held.kg() - take.kg());
            return take;
        }
        return LooseChannels.take(level, channel, share); // a run cut off from its supply still has what it held
    }

    /**
     * Fresh water in the tank columns these blocks are part of (kg): water with no more salt than
     * `fresh` (a mass share). A column is counted once however many of its blocks are named.
     */
    public static double freshIn(ServerLevel level, Collection<BlockPos> tanks, double fresh) {
        double kg = 0;
        for (int[] at : nodes(level, tanks, "water", fresh)) kg += Liquids.nets(level).get(at[0]).b.net.mass(at[1]);
        return kg;
    }

    /** What a network's node holds, as a parcel: its fluid, mass, temperature and everything it carries. */
    static Parcel held(LiquidNet n, int node) {
        Fluid f = Fluids.get(n.fluid);
        double[] sh = new double[f == null ? 1 : f.shares()];
        for (int i = 0; i < sh.length; i++) sh[i] = n.b.net.share(node, i);
        return new Parcel(n.fluid, n.b.net.mass(node), n.b.net.temperature(node), n.b.net.gauge(node) + Fluid.ATMOSPHERE, sh);
    }

    /** What the pipe at a block holds where it reads (its junction: mass, temperature, shares); null if it's in no network. */
    public static Parcel at(ServerLevel level, BlockPos pipe) {
        for (LiquidNet n : Liquids.nets(level)) {
            int[] a = n.b.at.get(pipe.asLong());
            if (a != null) return held(n, a[0]);
        }
        return null;
    }

    /** So much of what a node holds, as it left it (a pipe's flow into a machine): the node itself isn't changed. */
    static Parcel of(LiquidNet n, int node, double kg) {
        return held(n, node).weighing(kg);
    }

    /** Makes a node hold a parcel. */
    private static void hold(LiquidNet n, int node, Parcel p) {
        Fluid f = Fluids.get(n.fluid);
        double[] sh = new double[f == null ? 1 : f.shares()];
        for (int i = 0; i < sh.length; i++) sh[i] = p.share(i);
        n.b.net.shares(node, sh);
        n.b.net.temperature(node, p.kelvin());
        n.b.net.mass(node, p.kg());
    }

    /** Takes so much fresh water from those columns, from each by what it holds: what came. */
    public static Parcel drawFresh(ServerLevel level, Collection<BlockPos> tanks, double fresh, double kg) {
        return draw(level, tanks, "water", fresh, kg);
    }

    /**
     * Takes so much of a fluid from those columns (water: with no more salt than `fresh`; 1 for any),
     * from each by what it holds: what came, as warm as it was and carrying what it did.
     */
    public static Parcel draw(ServerLevel level, Collection<BlockPos> tanks, String fluid, double fresh, double kg) {
        List<int[]> nodes = nodes(level, tanks, fluid, fresh);
        double held = 0;
        for (int[] at : nodes) held += Liquids.nets(level).get(at[0]).b.net.mass(at[1]);
        double share = held <= 0 ? 0 : Math.min(1, Math.max(0, kg) / held);
        Parcel out = Parcel.none(fluid);
        if (share <= 0) return out;
        for (int[] at : nodes) {
            LiquidNet n = Liquids.nets(level).get(at[0]);
            Parcel all = held(n, at[1]), took = all.part(all.kg() * share);
            out = out.plus(took);
            n.b.net.mass(at[1], all.kg() - took.kg());
        }
        return out;
    }

    /**
     * Pours a parcel into the tank column a block is part of, as far as it has room: what went in
     * (kg). The tank's own mixes with it. A tank of another fluid, or none, takes nothing.
     */
    public static double pour(ServerLevel level, BlockPos tank, Parcel p) {
        Fluid f = Fluids.get(p.fluid());
        double full = (f == null ? 1000 : f.density()) * TankBlockEntity.VOLUME;
        for (LiquidNet n : Liquids.nets(level)) {
            Integer node = n.tankNode(tank);
            if (node == null) continue;
            if (!n.fluid.equals(p.fluid())) return 0;
            List<BlockPos> cells = n.columns.get(n.b.cellOf.get(node));
            Parcel held = held(n, node), in = p.part(full * cells.size() - held.kg());
            if (in.empty()) return 0;
            hold(n, node, held.plus(in));
            return in.kg();
        }
        return 0;
    }

    /** Whether what a node holds is fit to use: not water, or water with no more salt than `fresh` and no more than a trace of silt. */
    /** Whether a parcel of water is fresh enough (and clear of silt); anything else always is. */
    public static boolean clean(Parcel p, double fresh) {
        Fluid f = Fluids.get(p.fluid());
        if (f == null || !p.fluid().equals("water") || fresh >= 1) return true;
        int salt = f.share("salt"), silt = f.share("silt");
        return (salt < 0 || p.share(salt) <= fresh) && (silt < 0 || p.share(silt) <= dev.concord.sim.flows.Silt.CLEAR);
    }

    static boolean clean(LiquidNet n, int node, double fresh) {
        Fluid f = Fluids.get(n.fluid);
        if (f == null || !n.fluid.equals("water") || fresh >= 1) return true;
        int salt = f.share("salt"), silt = f.share("silt");
        return (salt < 0 || n.b.net.share(node, salt) <= fresh) && (silt < 0 || n.b.net.share(node, silt) <= dev.concord.sim.flows.Silt.CLEAR);
    }

    /** Silt settles out of its tanks' water, a second's worth (sim/flows/Silt): pipes keep what they carry. */
    static void settle(LiquidNet n) {
        if (n.columns.isEmpty() || !n.fluid.equals("water")) return;
        Fluid f = Fluids.get(n.fluid);
        int silt = f == null ? -1 : f.share("silt");
        if (silt < 0) return;
        var net = n.b.net;
        for (long key : n.columns.keySet()) {
            Integer node = n.b.tank.get(key);
            if (node == null || net.share(node, silt) <= 0) continue;
            double[] sh = new double[f.shares()];
            for (int i = 0; i < sh.length; i++) sh[i] = net.share(node, i);
            sh[silt] = sh[silt] < 1e-6 ? 0 : dev.concord.sim.flows.Silt.settled(sh[silt], 1);
            net.shares(node, sh);
        }
    }

    /** The tank columns of a fluid among some blocks (water: with no more salt than `fresh`), each once: its network's place in the list and its node. */
    private static List<int[]> nodes(ServerLevel level, Collection<BlockPos> tanks, String fluid, double fresh) {
        List<int[]> out = new ArrayList<>();
        List<LiquidNet> nets = Liquids.nets(level);
        Set<Long> seen = new HashSet<>();
        for (BlockPos p : tanks) {
            for (int i = 0; i < nets.size(); i++) {
                LiquidNet n = nets.get(i);
                Integer node = n.tankNode(p);
                if (node == null) continue;
                if (seen.add((long) i << 32 | node) && n.fluid.equals(fluid)) {
                    Fluid f = Fluids.get(n.fluid);
                    if (clean(n, node, fresh)) out.add(new int[]{i, node});
                }
                break;
            }
        }
        return out;
    }
}
