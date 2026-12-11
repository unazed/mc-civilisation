package dev.concord.liquid;

import dev.concord.block.ChannelBlock;
import dev.concord.sim.flows.Pumping;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * A liquid network's part of the tick, round its solver's step: its pumps set from their shafts and
 * told what they pushed, its intakes' depths and channels' water read and shown, its spills shown
 * and its pipes past their rating found.
 */
final class LiquidSteps {
    private LiquidSteps() {
    }

    static final double DT = FluidPort.TICK;

    /** Each pump is set to what its shaft turns it at, less what its suction can't lift. */
    static void pump(ServerLevel level, LiquidNet n) {
        var net = n.b.net;
        double rho = n.density();
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at == null) continue;
            BlockState st = level.getBlockState(at);
            if (st.getBlock() instanceof dev.concord.block.StopValveBlock) { // opened or shut by hand
                net.valve(e.getValue(), dev.concord.block.StopValveBlock.isOpen(st) ? 1 : 0);
                continue;
            }
            if (!(level.getBlockEntity(at) instanceof dev.concord.block.PumpBlockEntity pe)) continue;
            int pipe = e.getValue();
            if (n.gas()) { // a pump moves no gas
                net.displacement(pipe, 0, Pumping.STIFFNESS, Pumping.RELIEF);
                continue;
            }
            // Water boils at its inlet's temperature under so much (a condenser's hotwell, near boiling);
            // other liquids are reckoned as cold water.
            double vapour = "water".equals(n.fluid) ? dev.concord.sim.flows.Boiler.saturation(net.temperature(net.from(pipe))) : Pumping.COLD_VAPOUR;
            double set = Pumping.set(pe.turning(), rho) * Pumping.suction(pe.feel(net.gauge(net.from(pipe)), DT), rho, vapour);
            net.displacement(pipe, set, Pumping.STIFFNESS, Pumping.RELIEF);
        }
    }

    /**
     * Each pump is told the pressure it made this step: after the step, so it's the pressure that moved
     * the flow just worked out (before it, a network just built again had no flow yet, and a pump read
     * its whole stiffness as pressure).
     */
    static void pushed(ServerLevel level, LiquidNet n) {
        for (var e : n.b.pump.entrySet()) {
            BlockPos at = n.pumps.get(e.getKey());
            if (at != null && level.getBlockEntity(at) instanceof dev.concord.block.PumpBlockEntity pe) pe.pushing(n.b.net.head(e.getValue()), DT);
        }
    }

    /**
     * The water over each intake, read again: a deeper or shallower column only moves its node's
     * pressure; one going dry, or a dry one getting wet, is another network (true).
     */
    static boolean intakes(ServerLevel level, LiquidNet n) {
        for (var e : n.intakes.entrySet()) {
            if (!level.isLoaded(e.getValue())) continue;
            double h = LiquidGraphs.head(level, e.getValue());
            Integer node = n.b.intake.get(e.getKey());
            if ((node != null) != (h > 0)) return true;
            if (node != null) n.b.net.gauge(node, h);
        }
        return false;
    }

    /** Once a second: each channel run's blocks show whether there's water in it. */
    static void channels(ServerLevel level, LiquidNet n) {
        for (var e : n.channels.entrySet()) {
            Integer node = n.b.tank.get(e.getKey());
            if (node == null) continue;
            boolean wet = n.b.net.mass(node) >= 0.5;
            for (long c : e.getValue()) {
                BlockPos p = BlockPos.of(c);
                if (!level.isLoaded(p)) continue;
                BlockState s = level.getBlockState(p);
                if (s.getBlock() instanceof ChannelBlock && s.getValue(ChannelBlock.WET) != wet) {
                    level.setBlock(p, s.setValue(ChannelBlock.WET, wet), 2);
                }
            }
        }
    }

    /** Spilling ends and overfull tanks show it. */
    static void spills(ServerLevel level, LiquidNet n) {
        var flows = n.b.net;
        for (var e : n.b.spills.entrySet()) {
            double f = flows.flow(e.getValue());
            if (f < 0.01) continue;
            BlockPos p = BlockPos.of(e.getKey());
            if (n.steam()) { // an open end blows steam
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                        (int) Math.min(12, 2 + f * 20), 0.1, 0.1, 0.1, 0.05);
                continue;
            }
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.FALLING_WATER, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    (int) Math.min(12, 2 + f * 4), 0.15, 0.15, 0.15, 0);
        }
    }

    /** Pipes past their rating, or hotter than their material stands: a cell of each to break. */
    static List<BlockPos> bursts(LiquidNet n) {
        var net = n.b.net;
        List<BlockPos> out = new ArrayList<>();
        for (var e : n.b.bore.entrySet()) {
            int p = e.getKey();
            double worst = Math.max(net.gauge(net.from(p)), net.gauge(net.to(p)));
            double limit = n.b.limit(p);
            boolean hot = limit < Double.POSITIVE_INFINITY && Math.max(net.temperature(net.from(p)), net.temperature(net.to(p))) > limit;
            if (worst <= n.b.rating(p) && !hot) continue;
            Long gives = hot ? n.b.soft.get(p) : n.b.weak.get(p);
            if (gives != null) {
                out.add(BlockPos.of(gives));
                continue;
            }
            List<Long> path = n.b.path.get(p);
            for (int i = path.size() / 2; i < path.size(); i++) {
                out.add(BlockPos.of(path.get(i)));
                break;
            }
        }
        return out;
    }
}
