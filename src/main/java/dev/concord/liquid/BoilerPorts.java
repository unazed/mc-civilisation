package dev.concord.liquid;

import dev.concord.steam.BoilerBlockEntity;
import dev.concord.steam.BoilerPortBlockEntity;
import dev.concord.steam.Boilers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A boiler's feed and steam valves in a liquid network's tick (steam slice 2). Each is built as a
 * feed (BoilerPortBlockEntity) whose reservoir stands for the drum: before the step it's held at the
 * pressure at the valve (the drum's, and the water over it), a feed valve's check valve shut by its
 * float at the working level, a steam valve's steam at the drum's temperature; after it, what went
 * through is the boiler's. A valve on no whole boiler is shut.
 */
final class BoilerPorts {
    private BoilerPorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            BlockPos at = BlockPos.of(e.getKey());
            if (level.getBlockEntity(at) instanceof dev.concord.steam.BlowdownValveBlockEntity cock) {
                // A blowdown valve: the drum's water at it, no hotter than the boil (what's over flashes
                // off as it leaves), carrying what the drum's does; shut while it's shut, dry or cold of water.
                BoilerBlockEntity drum = Boilers.owner(level, at);
                int out = e.getValue()[1];
                boolean on = drum != null && drum.formed() && "water".equals(n.fluid) && cock.open() && drum.wet(at) && drum.blowable() > 1e-6;
                net.valve(out, on ? 1 : 0);
                if (!on) continue;
                int from = net.from(out);
                net.gauge(from, drum.pressureAt(at));
                dev.concord.sim.flows.Parcel leaves = drum.blown();
                net.holdTemperature(from, leaves.kelvin());
                net.shares(from, leaves.shares());
                net.displacement(out, Math.min(dev.concord.steam.BlowdownValveBlock.MOST, drum.blowable() / LiquidSteps.DT), EnginePorts.STIFFNESS, 1e-3);
                continue;
            }
            if (!(level.getBlockEntity(at) instanceof BoilerPortBlockEntity port)) continue;
            int link = e.getValue()[1];
            BoilerBlockEntity b = Boilers.owner(level, at);
            if (b == null || !b.formed()) {
                net.valve(link, 0);
                continue;
            }
            boolean feed = port.feedValve();
            int reservoir = feed ? net.to(link) : net.from(link);
            net.gauge(reservoir, b.pressureAt(at));
            if (feed) {
                net.valve(link, b.feeding() ? 1 : 0);
            } else {
                net.holdTemperature(reservoir, b.drum().kelvin());
                net.shares(reservoir, b.steamShares());
                net.valve(link, b.drum().gauge() > 0 ? 1 : 0);
                // No more a tick than the drum still holds: its step is once a second, and the pipes
                // drawing freely at its pressure all that second made steam it never had. Shut as
                // tight as a cylinder's admission (EnginePorts), so the pressure can't push past it.
                double most = Math.min(BoilerPortBlockEntity.MOST, b.drawable() / LiquidSteps.DT);
                net.displacement(link, most, EnginePorts.STIFFNESS, 1e-3);
            }
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            BlockPos at = BlockPos.of(e.getKey());
            if (level.getBlockEntity(at) instanceof dev.concord.steam.BlowdownValveBlockEntity) {
                BoilerBlockEntity drum = Boilers.owner(level, at);
                if (drum != null && "water".equals(n.fluid)) drum.blew(Math.max(0, net.flow(e.getValue()[1])) * LiquidSteps.DT);
                continue;
            }
            if (!(level.getBlockEntity(at) instanceof BoilerPortBlockEntity port)) continue;
            BoilerBlockEntity b = Boilers.owner(level, at);
            if (b == null) continue;
            double kg = Math.max(0, net.flow(e.getValue()[1])) * LiquidSteps.DT;
            if (port.feedValve()) {
                if (kg > 0) b.fed(LiquidStores.of(n, e.getValue()[0], kg));
            } else if (kg > 0) b.drew(LiquidStores.of(n, net.from(e.getValue()[1]), kg));
        }
    }
}
