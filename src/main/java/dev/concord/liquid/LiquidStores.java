package dev.concord.liquid;

import dev.concord.block.TankBlockEntity;
import dev.concord.sim.flows.Fluid;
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
            double held = net.mass(node);
            double add = dev.concord.sim.flows.Rain.caught(open, dev.concord.settlement.Soils.climate(level, key).rainfall(), 1, full * e.getValue().size() - held);
            if (add <= 0) continue;
            double[] sh = new double[fluid == null ? 1 : fluid.shares()];
            for (int i = 0; i < sh.length; i++) sh[i] = net.share(node, i);
            net.shares(node, dev.concord.sim.flows.Rain.thinned(sh, held, add));
            net.temperature(node, dev.concord.sim.flows.Rain.mixed(held, net.temperature(node), add, dev.concord.heat.Heat.ambient(level, key)));
            net.mass(node, held + add);
        }
    }

    /**
     * Takes a share of the water in the channel run a block is part of, for a plot it waters (kg; 0 if
     * it's dry or fed by nothing). Each plot taking a small share as its turn comes, a run settles
     * holding what it's fed over about a minute, and its plots get what it's fed between them.
     */
    public static double takeFromChannel(ServerLevel level, BlockPos channel, double share) {
        long c = channel.asLong();
        for (LiquidNet n : Liquids.nets(level)) {
            Long run = n.channelAt.get(c);
            Integer node = run == null ? null : n.b.tank.get(run);
            if (node == null) continue;
            double held = n.b.net.mass(node), take = held * Math.max(0, Math.min(1, share));
            n.b.net.mass(node, held - take);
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

    /** Takes so much fresh water from those columns, from each by what it holds; what came (kg). */
    public static double drawFresh(ServerLevel level, Collection<BlockPos> tanks, double fresh, double kg) {
        return draw(level, tanks, "water", fresh, kg);
    }

    /** How warm a fluid in those columns is (K, by what each holds; the outside's with none): what a draw of it comes at. */
    public static double temperature(ServerLevel level, Collection<BlockPos> tanks, String fluid, double fresh) {
        double held = 0, heat = 0;
        for (int[] at : nodes(level, tanks, fluid, fresh)) {
            var net = Liquids.nets(level).get(at[0]).b.net;
            held += net.mass(at[1]);
            heat += net.mass(at[1]) * net.temperature(at[1]);
        }
        return held <= 0 ? Fluid.AMBIENT : heat / held;
    }

    /** Takes so much of a fluid from those columns (water: with no more salt than `fresh`), from each by what it holds; what came (kg). */
    public static double draw(ServerLevel level, Collection<BlockPos> tanks, String fluid, double fresh, double kg) {
        List<int[]> nodes = nodes(level, tanks, fluid, fresh);
        double held = 0;
        for (int[] at : nodes) held += Liquids.nets(level).get(at[0]).b.net.mass(at[1]);
        double share = held <= 0 ? 0 : Math.min(1, Math.max(0, kg) / held);
        if (share <= 0) return 0;
        for (int[] at : nodes) {
            var net = Liquids.nets(level).get(at[0]).b.net;
            net.mass(at[1], net.mass(at[1]) * (1 - share));
        }
        return held * share;
    }

    /**
     * Takes so much water from those columns whatever salt it carries, from each by what it holds:
     * what came (kg) and the salt in it (kg).
     */
    public static double[] drawBrine(ServerLevel level, Collection<BlockPos> tanks, double kg) {
        List<int[]> nodes = nodes(level, tanks, "water", 1);
        double held = 0;
        for (int[] at : nodes) held += Liquids.nets(level).get(at[0]).b.net.mass(at[1]);
        double share = held <= 0 ? 0 : Math.min(1, Math.max(0, kg) / held);
        if (share <= 0) return new double[]{0, 0};
        Fluid f = Fluids.get("water");
        int salt = f == null ? -1 : f.share("salt");
        double salty = 0;
        for (int[] at : nodes) {
            var net = Liquids.nets(level).get(at[0]).b.net;
            double took = net.mass(at[1]) * share;
            if (salt >= 0) salty += took * net.share(at[1], salt);
            net.mass(at[1], net.mass(at[1]) - took);
        }
        return new double[]{held * share, salty};
    }

    /**
     * Pours fresh water into the tank column a block is part of, as far as it has room: what went in
     * (kg). What the tank carries thins by it. A tank of another liquid, or none, takes nothing.
     */
    public static double pourFresh(ServerLevel level, BlockPos tank, double kg, double kelvin) {
        return pour(level, tank, "water", kg, kelvin, new double[0]);
    }

    /** As above, of any fluid and carrying what it does (shares of its mass, in the fluid's order): the tank's shares mix with it. */
    public static double pour(ServerLevel level, BlockPos tank, String fluid, double kg, double kelvin, double[] carried) {
        Fluid f = Fluids.get(fluid);
        double full = (f == null ? 1000 : f.density()) * TankBlockEntity.VOLUME;
        for (LiquidNet n : Liquids.nets(level)) {
            Integer node = n.tankNode(tank);
            if (node == null) continue;
            if (!n.fluid.equals(fluid)) return 0;
            List<BlockPos> cells = n.columns.get(n.b.cellOf.get(node));
            var net = n.b.net;
            double held = net.mass(node), add = Math.max(0, Math.min(kg, full * cells.size() - held));
            if (add <= 0) return 0;
            double[] sh = new double[f == null ? 1 : f.shares()];
            for (int i = 0; i < sh.length; i++) sh[i] = net.share(node, i);
            net.shares(node, dev.concord.sim.flows.Silt.mixed(sh, held, carried, add));
            net.temperature(node, dev.concord.sim.flows.Rain.mixed(held, net.temperature(node), add, kelvin));
            net.mass(node, held + add);
            return add;
        }
        return 0;
    }

    /** Whether what a node holds is fit to use: not water, or water with no more salt than `fresh` and no more than a trace of silt. */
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
