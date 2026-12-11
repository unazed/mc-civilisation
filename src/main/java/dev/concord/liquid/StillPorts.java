package dev.concord.liquid;

import dev.concord.block.StillReceiverBlockEntity;
import dev.concord.block.StillWormBlockEntity;
import dev.concord.block.TarStillBlockEntity;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A tar still's parts in a liquid network's tick (settlement/TarStills). Before the step: its pot
 * takes tar while its charging cock's open, its worm the cooling water it wants while it runs, and a
 * receiver gives its cut at the foot of what it holds, no more than there is. After it, each says what
 * went through.
 */
final class StillPorts {
    private StillPorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        // A worm's coil is a way through, as a condenser's water box: it lets in what its still asks for, and
        // the heat the vapour gave up goes into the water leaving it.
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof StillWormBlockEntity w)) continue;
            boolean water = "water".equals(n.fluid);
            n.b.net.displacement(e.getValue(), water ? w.want() : 0, EnginePorts.STIFFNESS, 1e-3);
            n.b.net.heat(n.b.net.to(e.getValue()), water ? w.watts() : 0);
        }
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            var be = level.getBlockEntity(BlockPos.of(e.getKey()));
            int link = e.getValue()[1];
            if (be instanceof TarStillBlockEntity t) {
                double most = Fluid.TAR.name().equals(n.fluid) ? t.takesTar() : 0;
                net.valve(link, most > 0 ? 1 : 0);
                if (most > 0) net.displacement(link, most, Feed.STIFFNESS, 1e-3);
            } else if (be instanceof StillReceiverBlockEntity r) {
                boolean has = r.fluid().equals(n.fluid) && r.held() > 0.01;
                net.valve(link, has ? 1 : 0);
                if (!has) continue;
                int reservoir = net.from(link);
                // What it holds stands over its outlet: a receiver's a metre square.
                net.gauge(reservoir, r.held() * Fluid.G);
                net.holdTemperature(reservoir, r.kelvin());
                net.displacement(link, Math.min(dev.concord.steam.BoilerPortBlockEntity.MOST, r.held() / LiquidSteps.DT), EnginePorts.STIFFNESS, 1e-3);
            }
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof StillWormBlockEntity w) || !"water".equals(n.fluid)) continue;
            double flow = Math.max(0, n.b.net.flow(e.getValue()));
            if (flow > 0) w.fed(LiquidStores.of(n, n.b.net.from(e.getValue()), flow * LiquidSteps.DT));
        }
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            var be = level.getBlockEntity(BlockPos.of(e.getKey()));
            double flow = Math.max(0, net.flow(e.getValue()[1]));
            if (be instanceof TarStillBlockEntity t) {
                if (flow > 0 && Fluid.TAR.name().equals(n.fluid)) t.fedTar(LiquidStores.of(n, e.getValue()[0], flow * LiquidSteps.DT));
            } else if (be instanceof StillReceiverBlockEntity r) r.drew(flow);
        }
    }
}
