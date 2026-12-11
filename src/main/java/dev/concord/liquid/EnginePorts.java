package dev.concord.liquid;

import dev.concord.sim.flows.Pumping;
import dev.concord.steam.CylinderBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A steam engine's cylinders in a liquid network's tick (steam slice 5). Each is built as a pump is
 * (LiquidGraphs.ports): its valve chest's inlet and its exhaust, the link between them one way.
 * Before the step it lets through what its engine's strokes want, and only in a steam network; after
 * it, the cylinder notes the pressure and temperature at its inlet, the pressure at its exhaust (an
 * open one pours out into the air, a piped one meets what's on the pipe) and what went through,
 * which its engine turns into a push next (Engines, after the liquids).
 */
final class EnginePorts {
    private EnginePorts() {
    }

    /**
     * How little a cylinder's admission gives way (Pa a kg/s past what it lets in): its valve shuts
     * tight at the cutoff, so 600 kPa slips a tenth of a gram a second (a pump's stiffness slipped a
     * tenth of a kilogram, four times what the engine wanted). Solved implicitly, so as stable as a pump's.
     */
    static final double STIFFNESS = Pumping.STIFFNESS * 1000;

    static void before(ServerLevel level, LiquidNet n) {
        var net = n.b.net;
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof CylinderBlockEntity cy)) continue;
            // A relief of a millipascal: it pushes nothing of its own, only lets through what comes.
            net.displacement(e.getValue(), n.steam() ? cy.demand() : 0, STIFFNESS, 1e-3);
            if (!n.steam()) continue;
            // The work its strokes took comes out of the steam (the parcel's sums): it leaves colder by
            // that, and what that's cooled below where steam condenses comes out as water, the rest at
            // the boil for its exhaust's pressure. The walls' step puts both on its exhaust's node.
            int in = net.from(e.getValue()), out = net.to(e.getValue());
            int am = Math.max(0, dev.concord.sim.flows.Fluid.STEAM.share("ammonia"));
            dev.concord.sim.flows.Parcel steam = cy.admitted(LiquidSteps.DT, net.share(in, am));
            double watts = 0, wet = 0;
            if (steam != null) {
                var left = steam.worked(cy.exhaust(), cy.work() * LiquidSteps.DT).left().cooled(0);
                double leaves = left.vapour().kg() > 1e-12 ? left.vapour().kelvin() : left.liquid().kelvin();
                watts = steam.kg() / LiquidSteps.DT * dev.concord.sim.flows.Fluid.STEAM.specificHeat() * (steam.kelvin() - leaves);
                wet = left.liquid().kg() / LiquidSteps.DT;
                cy.exhausted(leaves, left.liquid().kg() / steam.kg());
            }
            n.exhausts.put(out, new double[]{watts, wet});
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (!n.steam()) return;
        var net = n.b.net;
        long now = level.getGameTime();
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null || !(level.getBlockEntity(at) instanceof CylinderBlockEntity cy)) continue;
            int link = e.getValue();
            cy.read(net.gauge(net.from(link)), net.temperature(net.from(link)), net.gauge(net.to(link)), net.flow(link), now);
        }
    }
}
