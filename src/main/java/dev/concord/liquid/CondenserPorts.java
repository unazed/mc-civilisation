package dev.concord.liquid;

import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Condenser;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.Pumping;
import dev.concord.steam.CondenserBlockEntity;
import dev.concord.steam.Condensers;
import dev.concord.steam.HotwellBlockEntity;
import dev.concord.steam.SteamTrapBlock;
import dev.concord.steam.SteamTrapBlockEntity;
import dev.concord.steam.WaterBoxBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A condenser's water boxes in a liquid network's tick (steam/Condensers): a way through, not a
 * feed, so not a {@link FluidPort}. Before the step a box's outlet gets the heat the steam gave
 * up; after it, the box reads what went through. A shell, a hotwell and a trap are ports of their
 * own; what a trap's share of its main's condensate is, is worked out here.
 */
public final class CondenserPorts {
    private CondenserPorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        var net = n.b.net;
        boolean water = "water".equals(n.fluid);
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof WaterBoxBlockEntity box)) continue;
            // The steam's heat into the water leaving: its tubes are one way, in to out.
            net.heat(net.to(e.getValue()), water ? box.watts() : 0);
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        var net = n.b.net;
        long now = level.getGameTime();
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof WaterBoxBlockEntity box)) continue;
            int link = e.getValue();
            box.read("water".equals(n.fluid) ? net.flow(link) : 0, net.temperature(net.from(link)), now);
        }
    }

    /** A trap's share of what its main's walls condense (kg/s): shared with every trap on that main. */
    public static double trapShare(ServerLevel level, BlockPos trap) {
        LiquidNet main = main(level, trap);
        if (main == null || main.condensing <= 0) return 0;
        return main.condensing / Math.max(1, traps(level).getOrDefault(main, 1));
    }

    /** The share of ammonia in what a trap's main condenses: what the walls condensed carries what that steam did. */
    public static double trapAmmonia(ServerLevel level, BlockPos trap) {
        LiquidNet main = main(level, trap);
        return main == null || main.condensing <= 0 ? 0 : Math.max(0, Math.min(1, main.condensingAmmonia / main.condensing));
    }

    /** The level's traps counted by the main each drains, once a tick (a trap asking each time made it T² a tick). */
    private static java.util.Map<LiquidNet, Integer> traps(ServerLevel level) {
        Counted c = COUNTED.get(level);
        long now = level.getGameTime();
        if (c != null && c.at == now) return c.by;
        java.util.Map<LiquidNet, Integer> by = new java.util.IdentityHashMap<>();
        for (BlockPos t : Condensers.traps(level)) {
            if (!level.isLoaded(t)) continue;
            LiquidNet m = main(level, t);
            if (m != null) by.merge(m, 1, Integer::sum);
        }
        COUNTED.put(level, new Counted(now, by));
        return by;
    }

    private record Counted(long at, java.util.Map<LiquidNet, Integer> by) {
    }

    private static final java.util.Map<ServerLevel, Counted> COUNTED = new java.util.WeakHashMap<>();

    /** The steam network a trap drains (the one beside it on its steam side), or null. */
    private static LiquidNet main(ServerLevel level, BlockPos trap) {
        var s = level.getBlockState(trap);
        if (!(s.getBlock() instanceof SteamTrapBlock)) return null;
        BlockPos q = trap.relative(SteamTrapBlock.steam(s));
        LiquidNet n = Liquids.netAt(level, Cells.pack(q.getX(), q.getY(), q.getZ()));
        return n != null && n.steam() ? n : null;
    }
}
