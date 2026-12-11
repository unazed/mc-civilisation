package dev.concord.liquid;

import dev.concord.block.BeehiveDoorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Beehive oven doors in a liquid network's tick: before the step a door's valve is open while its
 * spray has room (on water only); after it, what went through is in its spray.
 */
final class BeehivePorts {
    private BeehivePorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        boolean water = "water".equals(n.fluid);
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof BeehiveDoorBlockEntity door)) continue;
            net.valve(e.getValue()[1], water && door.wants() ? 1 : 0);
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof BeehiveDoorBlockEntity door)) continue;
            double flow = Math.max(0, net.flow(e.getValue()[1]));
            if (flow > 0) door.filled(LiquidStores.of(n, e.getValue()[0], flow * LiquidSteps.DT));
        }
    }
}
