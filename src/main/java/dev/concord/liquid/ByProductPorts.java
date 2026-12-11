package dev.concord.liquid;

import dev.concord.block.BeehiveOvenBlockEntity;
import dev.concord.block.HeatingWallBlockEntity;
import dev.concord.block.OfftakeBlockEntity;
import dev.concord.settlement.Beehives;
import dev.concord.sim.flows.Condenser;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import dev.concord.steam.Condensers;
import dev.concord.steam.GasOutletBlockEntity;
import dev.concord.steam.TarTapBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A by-product oven's parts and a gas cooler's in a liquid network's tick (the owner's design,
 * 2026-12-10). Before the step: an offtake pushes its share of its sealed oven's raw gas, at the
 * chamber's temperature with what it carries, up to its bleeder's pressure; a heating wall takes what
 * the gas main gives it, up to what its air can burn; a gas outlet's reservoir is held at its shell's
 * pressure with the clean gas, a tar tap's at the foot of the hotwell over it, each given no more
 * than there is. After it, each says what went through.
 */
final class ByProductPorts {
    private ByProductPorts() {
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        boolean gas = Fluid.COAL_GAS.name().equals(n.fluid), tar = Fluid.TAR.name().equals(n.fluid);
        Fluid fluid = Fluids.get(n.fluid);
        long now = level.getGameTime();
        for (var e : n.b.feed.entrySet()) {
            BlockPos at = BlockPos.of(e.getKey());
            var be = level.getBlockEntity(at);
            int link = e.getValue()[1];
            if (be instanceof OfftakeBlockEntity) {
                BeehiveOvenBlockEntity k = gas ? Beehives.offtakeOf(level, at) : null;
                double[] raw = k == null ? null : k.raw();
                if (raw == null || raw[0] <= 0) {
                    net.valve(link, 0);
                    continue;
                }
                int reservoir = net.from(link);
                net.holdTemperature(reservoir, k.temperature());
                net.shares(reservoir, shares(fluid, raw[1], raw[2], raw[3]));
                net.valve(link, 1);
                net.displacement(link, Math.min(OfftakeBlockEntity.MOST, raw[0] / Math.max(1, k.offtakes())), Feed.STIFFNESS, OfftakeBlockEntity.BLEEDS);
            } else if (be instanceof HeatingWallBlockEntity h) {
                double most = gas ? h.most() : 0;
                net.valve(link, most > 0 ? 1 : 0);
                if (most > 0) net.displacement(link, most, Feed.STIFFNESS, 1e-3);
            } else if (be instanceof GasOutletBlockEntity o) {
                Condensers.Unit u = gas ? Condensers.at(level, o.shell()) : null;
                boolean has = u != null && u.gas(now) && u.state.gas > 1e-6;
                net.valve(link, has ? 1 : 0);
                if (!has) continue;
                int reservoir = net.from(link);
                net.gauge(reservoir, u.state.pascals - Fluid.ATMOSPHERE);
                net.holdTemperature(reservoir, u.state.gasKelvin);
                net.shares(reservoir, shares(fluid, u.state.clean[0], u.state.clean[1], u.state.clean[2]));
                net.displacement(link, Math.min(GasOutletBlockEntity.MOST, u.state.gas / LiquidSteps.DT), EnginePorts.STIFFNESS, 1e-3);
            } else if (be instanceof TarTapBlockEntity) {
                Condensers.Unit u = tar ? Condensers.at(level, at.above()) : null;
                boolean has = u != null && u.state.tar > 0.01;
                net.valve(link, has ? 1 : 0);
                if (!has) continue;
                int reservoir = net.from(link);
                // The liquor over it, and the tar in its own metre.
                net.gauge(reservoir, Condenser.hotwellGauge(u.hotwells(), u.state) + Math.min(1, u.state.tar / 1180.0) * 1180 * Fluid.G);
                net.holdTemperature(reservoir, u.state.kelvin);
                net.displacement(link, Math.min(dev.concord.steam.BoilerPortBlockEntity.MOST, u.state.tar / LiquidSteps.DT), EnginePorts.STIFFNESS, 1e-3);
            }
        }
    }

    static void after(ServerLevel level, LiquidNet n) {
        if (n.b.feed.isEmpty()) return;
        var net = n.b.net;
        for (var e : n.b.feed.entrySet()) {
            BlockPos at = BlockPos.of(e.getKey());
            var be = level.getBlockEntity(at);
            double flow = Math.max(0, net.flow(e.getValue()[1]));
            if (be instanceof OfftakeBlockEntity) {
                BeehiveOvenBlockEntity k = Fluid.COAL_GAS.name().equals(n.fluid) ? Beehives.offtakeOf(level, at) : null;
                if (k != null) k.offtook(flow);
            } else if (be instanceof HeatingWallBlockEntity h) {
                if (flow > 0) h.fed(LiquidStores.of(n, e.getValue()[0], flow * LiquidSteps.DT));
            } else if (be instanceof GasOutletBlockEntity o) {
                Condensers.Unit u = Condensers.at(level, o.shell());
                if (u != null) u.gasDrawn += flow;
            } else if (be instanceof TarTapBlockEntity) {
                Condensers.Unit u = Condensers.at(level, at.above());
                if (u != null) u.tarDrawn += flow;
            }
        }
    }

    /** A network's shares for what coal gas carries: tar, ammonia, water (none if its fluid carries them not). */
    private static double[] shares(Fluid fluid, double tar, double ammonia, double water) {
        double[] sh = new double[fluid == null ? 1 : fluid.shares()];
        if (fluid == null) return sh;
        int t = fluid.share("tar"), a = fluid.share("ammonia"), w = fluid.share("water");
        if (t >= 0) sh[t] = tar;
        if (a >= 0) sh[a] = ammonia;
        if (w >= 0) sh[w] = water;
        return sh;
    }
}
