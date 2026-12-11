package dev.concord.liquid;

import dev.concord.block.StillReceiverBlockEntity;
import dev.concord.block.StillWormBlockEntity;
import dev.concord.block.TarStillBlockEntity;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A tar still's worm in a liquid network's tick (settlement/TarStills): its coil is a way through,
 * as a condenser's water box, so not a {@link FluidPort} (its pot and receivers are). Before the
 * step it lets in the cooling water its still asks for, and the heat the vapour gave up goes into
 * the water leaving; after it, it's told what came.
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
    }

    static void after(ServerLevel level, LiquidNet n) {
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof StillWormBlockEntity w) || !"water".equals(n.fluid)) continue;
            double flow = Math.max(0, n.b.net.flow(e.getValue()));
            if (flow > 0) w.fed(LiquidStores.of(n, n.b.net.from(e.getValue()), flow * LiquidSteps.DT));
        }
    }
}
