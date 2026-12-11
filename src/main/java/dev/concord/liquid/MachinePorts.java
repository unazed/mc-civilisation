package dev.concord.liquid;

import dev.concord.block.FluidSlot;
import dev.concord.block.MachineBlockEntity;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Machines' fluid slots in a liquid network's tick (a kneading trough, a washing table): a pipe run
 * to one fills its slot. Before the step it takes what the pipes carry while its slot has room, if
 * that's its fluid (water: fresh only); after it, what came goes in the slot.
 */
final class MachinePorts {
    private MachinePorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof MachineBlockEntity m) || m.fluidSlot() == null) continue;
            FluidSlot slot = m.fluidSlot();
            int link = e.getValue()[1];
            double most = 0;
            if (slot.fluid().equals(n.fluid)) {
                Fluid f = Fluids.get(n.fluid);
                int salt = f == null || !n.fluid.equals("water") ? -1 : f.share("salt");
                boolean fresh = salt < 0 || net.share(e.getValue()[0], salt) <= dev.concord.sim.Thirst.FRESH;
                double density = f == null ? 1000 : f.density();
                if (fresh) most = Math.min(FluidSlot.PIPED, Math.max(0, slot.holds() - slot.held()) * density / 1000 / LiquidSteps.DT);
            }
            net.valve(link, most > 0 ? 1 : 0);
            if (most > 0) net.displacement(link, most, Feed.STIFFNESS, 1e-3);
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        Fluid f = Fluids.get(n.fluid);
        double density = f == null ? 1000 : f.density();
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof MachineBlockEntity m) || m.fluidSlot() == null) continue;
            double kg = Math.max(0, net.flow(e.getValue()[1])) * LiquidSteps.DT;
            if (kg > 0 && m.fluidSlot().fluid().equals(n.fluid)) {
                m.fluidSlot().add(kg * 1000 / density);
                m.setChanged();
            }
        }
    }
}
