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
 * A condenser's parts and steam traps in a liquid network's tick (steam slice 6, steam/Condensers).
 * Before the step: a shell's reservoir is held at the shell's pressure (a vacuum the exhaust runs
 * into), a hotwell's at the pressure at its foot and its water's temperature, and given no more than
 * the water it holds; a water box's outlet gets the heat the steam gave up; a trap gives its share of
 * its main's condensate. After it, each notes what went through.
 */
final class CondenserPorts {
    private CondenserPorts() {
    }

    /** Condensate leaves a trap just off the boil, whatever the main's pressure (K). */
    private static final double TRAP_KELVIN = 372;

    static void before(ServerLevel level, LiquidNet n) {
        var net = n.b.net;
        boolean water = "water".equals(n.fluid), coalGas = Fluid.COAL_GAS.name().equals(n.fluid);
        for (var e : n.b.feed.entrySet()) {
            BlockPos at = BlockPos.of(e.getKey());
            var be = level.getBlockEntity(at);
            int link = e.getValue()[1];
            if (be instanceof CondenserBlockEntity) {
                Condensers.Unit u = Condensers.at(level, at);
                net.valve(link, u != null && (n.steam() || coalGas) ? 1 : 0);
                if (u != null) net.gauge(net.to(link), u.state.pascals - Fluid.ATMOSPHERE);
            } else if (be instanceof HotwellBlockEntity) {
                Condensers.Unit u = Condensers.at(level, at);
                boolean has = u != null && water && u.state.water > 0.01;
                net.valve(link, has ? 1 : 0);
                if (!has) continue;
                int reservoir = net.from(link);
                net.gauge(reservoir, Condenser.hotwellGauge(u.hotwells(), u.state));
                net.holdTemperature(reservoir, u.state.kelvin);
                // A gas cooler's liquor: its water carries the ammonia it caught.
                Fluid wf = Fluids.get(n.fluid);
                int am = wf == null ? -1 : wf.share("ammonia");
                if (am >= 0) {
                    double[] sh = new double[wf.shares()];
                    sh[am] = u.state.water > 1e-9 ? Math.min(1, u.state.ammonia / u.state.water) : 0;
                    net.shares(reservoir, sh);
                }
                // Never more a tick than it holds, shared over its hotwells.
                double most = u.state.water / Math.max(1, u.hotwells()) / LiquidSteps.DT;
                net.displacement(link, Math.min(dev.concord.steam.BoilerPortBlockEntity.MOST, most), EnginePorts.STIFFNESS, 1e-3);
            } else if (be instanceof SteamTrapBlockEntity) {
                double rate = water ? share(level, at) : 0;
                net.valve(link, rate > 0 ? 1 : 0);
                net.holdTemperature(net.from(link), TRAP_KELVIN);
                // What the walls condensed carries what that steam did.
                LiquidNet main = water ? main(level, at) : null;
                Fluid wf = Fluids.get(n.fluid);
                int am = wf == null ? -1 : wf.share("ammonia");
                if (am >= 0) {
                    double[] sh = new double[wf.shares()];
                    if (main != null && main.condensing > 0) sh[am] = Math.max(0, Math.min(1, main.condensingAmmonia / main.condensing));
                    net.shares(net.from(link), sh);
                }
                // Pushed out by the steam behind it.
                net.displacement(link, rate, Pumping.STIFFNESS, Pumping.RELIEF);
            }
        }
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
        for (var e : n.b.feed.entrySet()) {
            var be = level.getBlockEntity(BlockPos.of(e.getKey()));
            double flow = Math.max(0, net.flow(e.getValue()[1]));
            if (be instanceof CondenserBlockEntity c && n.steam()) c.took(flow, net.share(e.getValue()[0], Math.max(0, Fluid.STEAM.share("ammonia"))), now);
            else if (be instanceof CondenserBlockEntity c && Fluid.COAL_GAS.name().equals(n.fluid)) {
                int node = e.getValue()[0];
                c.tookGas(flow, net.temperature(node), net.share(node, 0), net.share(node, 1), net.share(node, 2), now);
            }
            else if (be instanceof HotwellBlockEntity h) h.drew(flow, now);
        }
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof WaterBoxBlockEntity box)) continue;
            int link = e.getValue();
            box.read("water".equals(n.fluid) ? net.flow(link) : 0, net.temperature(net.from(link)), now);
        }
    }

    /** A trap's share of what its main's walls condense (kg/s): shared with every trap on that main. */
    private static double share(ServerLevel level, BlockPos trap) {
        LiquidNet main = main(level, trap);
        if (main == null || main.condensing <= 0) return 0;
        return main.condensing / Math.max(1, traps(level).getOrDefault(main, 1));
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
