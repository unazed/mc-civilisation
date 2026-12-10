package dev.concord.liquid;

import dev.concord.block.BarrelStandBlockEntity;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Barrel stands in a liquid network's tick. Before the step: filling, one takes what the pipes carry
 * while its barrel has room; emptying, one gives its barrel's liquid at the foot of what's in it, no
 * more than there is. After it, each says what went through.
 */
final class BarrelPorts {
    private BarrelPorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof BarrelStandBlockEntity b)) continue;
            int link = e.getValue()[1];
            b.network(n.fluid);
            if (b.filling()) {
                double most = b.takes(n.fluid);
                net.valve(link, most > 0 ? 1 : 0);
                if (most > 0) net.displacement(link, most, Feed.STIFFNESS, 1e-3);
            } else {
                boolean has = b.gives(n.fluid);
                net.valve(link, has ? 1 : 0);
                if (!has) continue;
                int reservoir = net.from(link);
                net.gauge(reservoir, b.head());
                net.holdTemperature(reservoir, Fluid.AMBIENT);
                net.displacement(link, Math.min(BarrelStandBlockEntity.EMPTIES, b.kg() / LiquidSteps.DT), EnginePorts.STIFFNESS, 1e-3);
            }
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            if (level.getBlockEntity(BlockPos.of(e.getKey())) instanceof BarrelStandBlockEntity b) {
                b.flowed(n.fluid, Math.max(0, net.flow(e.getValue()[1])));
            }
        }
    }
}
