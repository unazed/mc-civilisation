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
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            var be = level.getBlockEntity(BlockPos.of(e.getKey()));
            int link = e.getValue()[1];
            if (be instanceof TarStillBlockEntity t) {
                double most = Fluid.TAR.name().equals(n.fluid) ? t.takesTar() : 0;
                net.valve(link, most > 0 ? 1 : 0);
                if (most > 0) net.displacement(link, most, Feed.STIFFNESS, 1e-3);
            } else if (be instanceof StillWormBlockEntity w) {
                double most = "water".equals(n.fluid) ? w.want() : 0;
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
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            var be = level.getBlockEntity(BlockPos.of(e.getKey()));
            double flow = Math.max(0, net.flow(e.getValue()[1]));
            if (be instanceof TarStillBlockEntity t) t.fedTar(flow);
            else if (be instanceof StillWormBlockEntity w) w.fed(flow);
            else if (be instanceof StillReceiverBlockEntity r) r.drew(flow);
        }
    }
}
