package dev.concord.liquid;

import dev.concord.sim.flows.Pumping;
import dev.concord.steam.CylinderBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A steam engine's cylinders in a liquid network's tick (steam slice 5). Each is built as a feed
 * that takes (CylinderBlockEntity): before the step it lets through what its engine's strokes want,
 * and only out of a steam network; after it, the cylinder notes the pressure and temperature at its
 * inlet and what went in, which its engine turns into a push next (Engines, after the liquids).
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
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof CylinderBlockEntity cy)) continue;
            int link = e.getValue()[1];
            // A relief of a millipascal: it pulls nothing of its own, only lets through what comes.
            net.displacement(link, n.steam() ? cy.demand() : 0, STIFFNESS, 1e-3);
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty() || !n.steam()) return;
        var net = n.b.net;
        long now = level.getGameTime();
        for (var e : n.b.feed.entrySet()) {
            if (!(level.getBlockEntity(BlockPos.of(e.getKey())) instanceof CylinderBlockEntity cy)) continue;
            int volume = e.getValue()[0], link = e.getValue()[1];
            cy.read(net.gauge(volume), net.temperature(volume), net.flow(link), now);
        }
    }
}
