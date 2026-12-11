package dev.concord.liquid;

import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Every {@link FluidPort} in a liquid network's tick, in one pass before its step and one after
 * (there was a class a machine, each walking the feeds for its own). Before: a source's reservoir
 * is held at what it offers (its pressure, its temperature, what it carries) and let give no more
 * than that; a sink's valve is open as far as it takes. After: each is handed the parcel that
 * crossed. A block that's a feed and not a port is left as it was built (a creative source; a
 * gasholder, which turns itself: {@link GasholderPorts}).
 */
final class FluidPorts {
    private FluidPorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        Fluid fluid = Fluids.get(n.fluid);
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof FluidPort port)) continue;
            int volume = e.getValue()[0], link = e.getValue()[1];
            if (net.to(link) == volume) { // built as a source: its reservoir's upstream
                FluidPort.Offer o = port.offers(n.fluid);
                boolean on = o != null && o.most().kg() > 0;
                net.valve(link, on ? 1 : 0);
                if (!on) continue;
                int reservoir = net.from(link);
                if (!Double.isNaN(o.gauge())) net.gauge(reservoir, o.gauge());
                net.holdTemperature(reservoir, o.most().kelvin());
                double[] shares = new double[fluid == null ? 1 : fluid.shares()];
                for (int i = 0; i < shares.length; i++) shares[i] = o.most().share(i);
                net.shares(reservoir, shares);
                net.displacement(link, o.most().kg() / LiquidSteps.DT, o.stiffness(), o.relief());
            } else {
                FluidPort.Take t = port.takes(n.fluid, () -> LiquidStores.held(n, volume));
                if (t == null) {
                    net.valve(link, 0);
                    continue;
                }
                if (!Double.isNaN(t.gauge())) net.gauge(net.to(link), t.gauge());
                net.valve(link, t.most() > 0 ? 1 : 0);
                if (t.most() > 0 && !Double.isInfinite(t.most())) net.displacement(link, t.most(), Feed.STIFFNESS, 1e-3);
            }
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof FluidPort port)) continue;
            int volume = e.getValue()[0], link = e.getValue()[1];
            double kg = Math.max(0, net.flow(link)) * LiquidSteps.DT;
            // None crossing is still the line's fluid as it stands there: as warm, carrying as much.
            if (net.to(link) == volume) port.gave(LiquidStores.of(n, net.from(link), kg));
            else port.took(LiquidStores.of(n, volume, kg));
        }
    }
}
