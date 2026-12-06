package dev.concord.liquid;

import dev.concord.block.TankBlockEntity;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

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
        for (int[] at : freshNodes(level, tanks, fresh)) kg += Liquids.nets(level).get(at[0]).b.net.mass(at[1]);
        return kg;
    }

    /** Takes so much fresh water from those columns, from each by what it holds; what came (kg). */
    public static double drawFresh(ServerLevel level, Collection<BlockPos> tanks, double fresh, double kg) {
        List<int[]> nodes = freshNodes(level, tanks, fresh);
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

    /** The fresh-water tank columns among some blocks, each once: its network's place in the list and its node. */
    private static List<int[]> freshNodes(ServerLevel level, Collection<BlockPos> tanks, double fresh) {
        List<int[]> out = new ArrayList<>();
        List<LiquidNet> nets = Liquids.nets(level);
        Set<Long> seen = new HashSet<>();
        for (BlockPos p : tanks) {
            for (int i = 0; i < nets.size(); i++) {
                LiquidNet n = nets.get(i);
                Integer node = n.tankNode(p);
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
}
