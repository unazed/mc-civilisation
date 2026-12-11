package dev.concord.liquid;

import dev.concord.block.GasholderBlockEntity;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Gasholders in a gas network's tick. Before the step: a holder's reservoir is held at its pressure;
 * taking, it's a sink of what the main pushes over that while it has room; giving, a source of what
 * the main draws under it, no more than it holds. After it, what went through is added or taken, and
 * a holder the main's gone past with nothing moving is turned the other way.
 */
final class GasholderPorts {
    private GasholderPorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        boolean gas = Fluid.COAL_GAS.name().equals(n.fluid);
        for (var e : n.b.feed.entrySet()) {
            BlockPos at = BlockPos.of(e.getKey());
            if (!(level.getBlockEntity(at) instanceof GasholderBlockEntity b)) continue;
            int link = e.getValue()[1];
            Gasholders.Holder h = gas ? Gasholders.of(level, at) : null;
            if (h == null) {
                net.valve(link, 0);
                continue;
            }
            // Built as it was turned when the network was made: its reservoir's upstream of a source, downstream of a sink.
            boolean giving = net.to(link) == e.getValue()[0];
            double kg = h.kg(), most = giving ? kg / LiquidSteps.DT : (h.holds() - kg) / LiquidSteps.DT;
            boolean on = giving == b.giving() && most > 1e-6;
            net.valve(link, on ? 1 : 0);
            if (!on) continue;
            int reservoir = giving ? net.from(link) : net.to(link);
            net.gauge(reservoir, Gasholders.PRESSURE);
            if (giving) {
                // What it gives is what it took: as warm, carrying as much.
                dev.concord.sim.flows.Parcel held = h.held();
                net.holdTemperature(reservoir, held.kelvin());
                double[] sh = new double[Fluid.COAL_GAS.shares()];
                for (int i = 0; i < sh.length; i++) sh[i] = held.share(i);
                net.shares(reservoir, sh);
            }
            net.displacement(link, Math.min(Gasholders.MOST, most), Feed.STIFFNESS, 1e-3);
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        if (!Fluid.COAL_GAS.name().equals(n.fluid)) return;
        Set<Gasholders.Holder> seen = new LinkedHashSet<>();
        for (var e : n.b.feed.entrySet()) {
            BlockPos at = BlockPos.of(e.getKey());
            if (!(level.getBlockEntity(at) instanceof GasholderBlockEntity)) continue;
            Gasholders.Holder h = Gasholders.of(level, at);
            if (h == null) continue;
            int link = e.getValue()[1], volume = e.getValue()[0];
            boolean giving = net.to(link) == volume;
            double flow = Math.max(0, net.flow(link));
            if (giving) {
                flow = Math.min(flow, h.kg() / LiquidSteps.DT);
                h.flowOut += flow;
                h.take(flow * LiquidSteps.DT);
            } else {
                flow = Math.min(flow, (h.holds() - h.kg()) / LiquidSteps.DT);
                h.flowIn += flow;
                h.put(LiquidStores.of(n, volume, flow * LiquidSteps.DT));
            }
            double p = net.gauge(volume);
            h.main = Double.isNaN(h.main) ? p : giving ? Math.max(h.main, p) : Math.min(h.main, p);
            seen.add(h);
        }
        long now = level.getGameTime();
        for (Gasholders.Holder h : seen) {
            if (h.ticked == now) continue; // on two networks: once a tick
            h.ticked = now;
            h.ticked();
        }
    }
}
