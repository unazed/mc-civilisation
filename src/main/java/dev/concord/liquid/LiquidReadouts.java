package dev.concord.liquid;

import dev.concord.block.TankBlockEntity;
import dev.concord.heat.Readings;
import dev.concord.network.FlueViewPayload;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What's read off the liquid networks: the pressure gauge's line and popup, a tank's screen and
 * action-bar line, the charts kept once a second, and the pipes in the flue view.
 */
public final class LiquidReadouts {
    private LiquidReadouts() {
    }

    /** A tank's line for the action bar: what it holds, of how much, and the pressure at its foot. */
    public static Component describeTank(ServerLevel level, BlockPos pos) {
        for (LiquidNet n : Liquids.nets(level)) {
            Integer node = n.tankNode(pos);
            if (node == null) continue;
            var net = n.b.net;
            Fluid fluid = Fluids.get(n.fluid);
            long floor = n.b.cellOf.get(node);
            double volume = n.columns.get(floor).size() * TankBlockEntity.VOLUME, held = net.mass(node) / (fluid == null ? 1000 : fluid.density());
            return Component.translatable("concord.tank.holds", what(n.fluid, fluid, net, node), String.format(Locale.ROOT, "%,.0f", held * 1000),
                    String.format(Locale.ROOT, "%,.0f", volume * 1000), String.format(Locale.ROOT, "%.2f", held), String.format(Locale.ROOT, "%.2f", volume), String.format(Locale.ROOT, "%.1f", net.level(node) * Fluid.G * (fluid == null ? 1000 : fluid.density()) / 1000));
        }
        return Component.translatable("concord.tank.empty");
    }

    /** "Water", or "Water, 3.5% salt", or "Water, 3.5% salt, 1.2% ammonia": everything it carries from 0.05%. */
    public static Component what(String id, Fluid fluid, dev.concord.sim.flows.FluidNetwork net, int node) {
        net.minecraft.network.chat.MutableComponent name = Component.translatable("concord.fluid." + id);
        if (fluid == null) return name;
        for (int i = 0; i < fluid.carries().size(); i++) {
            double s = net.share(node, i);
            if (s >= 0.0005) name = Component.translatable("concord.fluid.carrying", name, String.format(Locale.ROOT, "%.1f", s * 100),
                    Component.translatable("concord.carried." + fluid.carries().get(i)));
        }
        return name;
    }

    /** What the pressure gauge says aimed at a pipe or tank of a network (null if it's in none): Pa against the outside, L/s. */
    public static Component reading(ServerLevel level, BlockPos pos, Component name) {
        for (LiquidNet n : Liquids.nets(level)) {
            var net = n.b.net;
            Fluid fluid = Fluids.get(n.fluid);
            double rho = fluid == null ? 1000 : fluid.density();
            int[] a = n.b.at.get(pos.asLong());
            if (a != null) {
                double litres = a[1] < 0 ? 0 : Math.abs(net.flow(a[1])) / rho * 1000;
                double bore = a[1] < 0 ? 0.05 : n.b.bore.getOrDefault(a[1], 0.05);
                // A pipe is named by what's in it, and what that carries ("Water, 1.2% ammonia").
                if (level.getBlockState(pos).getBlock() instanceof dev.concord.block.PipeBlock) name = what(n.fluid, fluid, net, a[0]);
                Component told = n.refused.isEmpty() ? null : Component.translatable("concord.fluid." + n.refused.values().iterator().next());
                if (told != null) name = Component.translatable("concord.gauge.refused", name, told);
                if (n.gas()) return Component.translatable("concord.gauge.steam_pipe", name, String.format(Locale.ROOT, "%.1f", net.gauge(a[0]) / 1000),
                        String.format(Locale.ROOT, "%.1f", a[1] < 0 ? 0 : n.shown(Math.abs(net.flow(a[1])))),
                        String.format(Locale.ROOT, "%.0f", net.temperature(a[0]) - 273.15), Math.round(100 * Math.max(0, net.gauge(a[0])) / (a[1] < 0 ? dev.concord.sim.flows.PipeGraph.rating(bore) : n.b.rating(a[1]))));
                return Component.translatable("concord.gauge.pipe", name, String.format(Locale.ROOT, "%.1f", net.gauge(a[0]) / 1000),
                        String.format(Locale.ROOT, "%.2f", litres), Math.round(100 * Math.max(0, net.gauge(a[0])) / (a[1] < 0 ? dev.concord.sim.flows.PipeGraph.rating(bore) : n.b.rating(a[1]))));
            }
            Integer t = n.tankNode(pos);
            if (t != null) return describeTank(level, pos);
            Long run = n.channelAt.get(pos.asLong());
            Integer trough = run == null ? null : n.b.tank.get(run);
            if (trough != null) {
                // A channel run: what's in it of what it holds (L), and how deep that stands.
                double held = net.mass(trough) / rho * 1000, most = n.channels.get(run).size() * dev.concord.block.ChannelBlock.CAPACITY / rho * 1000;
                return Component.translatable("concord.channel.holds", name, String.format(Locale.ROOT, "%.0f", held),
                        String.format(Locale.ROOT, "%.0f", most), String.format(Locale.ROOT, "%.1f", net.level(trough) * 100));
            }
        }
        // A run no network reaches: what it kept, and that nothing feeds it. Any channel at all reads, even dry.
        double[] loose = LooseChannels.reading(level, pos);
        boolean channel = level.getBlockState(pos).getBlock() instanceof dev.concord.block.ChannelBlock;
        if (loose != null || channel) {
            double kg = loose == null ? 0 : loose[0], cells = loose == null ? 1 : loose[1], full = cells * dev.concord.block.ChannelBlock.CAPACITY;
            return Component.translatable("concord.channel.loose", name, String.format(Locale.ROOT, "%.0f", kg),
                    String.format(Locale.ROOT, "%.0f", full), String.format(Locale.ROOT, "%.1f", kg / full * dev.concord.block.ChannelBlock.DEPTH * 100));
        }
        return null;
    }

    /** A tank's flow in and out (kg/s) through the pipes joined to it. */
    private static double[] inOut(LiquidNet n, int tank) {
        var net = n.b.net;
        double in = 0, out = 0;
        for (int p : n.b.bore.keySet()) {
            double f = net.flow(p);
            if (net.from(p) == tank) {
                if (f > 0) out += f; else in -= f;
            } else if (net.to(p) == tank) {
                if (f > 0) in += f; else out -= f;
            }
        }
        return new double[]{in, out};
    }

    /** Once a second: each probe's and each tank's chart. */
    static void record(ServerLevel level, LiquidNet n) {
        var net = n.b.net;
        double hours = level.getGameTime() / 1000.0, rho = n.density();
        Set<Long> probes = new HashSet<>();
        for (int[] a : n.b.at.values()) probes.add(LiquidNet.key(a[0], a[1]));
        for (long k : probes) {
            int node = (int) (k >> 32), pipe = (int) k;
            n.probes.computeIfAbsent(k, x -> new Readings(2)).add(hours, net.gauge(node) / 1000,
                    pipe < 0 ? 0 : n.shown(Math.abs(net.flow(pipe))));
        }
        for (var e : n.b.tank.entrySet()) {
            double[] io = inOut(n, e.getValue());
            n.tanks.computeIfAbsent(e.getKey(), x -> new Readings(3)).add(hours, net.mass(e.getValue()) / rho,
                    io[0] / rho * 1000, io[1] / rho * 1000);
        }
    }

    static HeatReadingPayload.Series line(String key, int colour, String unit, float[] t, float[] v) {
        List<Float> tt = new ArrayList<>(t.length), vv = new ArrayList<>(v.length);
        for (int i = 0; i < t.length; i++) {
            tt.add(t[i]);
            vv.add(v[i]);
        }
        return new HeatReadingPayload.Series(key, colour, unit, tt, vv);
    }

    /** Whether the pressure gauge has something to show for a block: a pipe or a tank in a network. */
    public static boolean reads(ServerLevel level, BlockPos pos) {
        for (LiquidNet n : Liquids.nets(level)) {
            if (n.b.at.containsKey(pos.asLong()) || n.tankNode(pos) != null) return true;
        }
        return false;
    }

    /** A pipe's readings for the gauge's popup (a tank: its screen's), or null. */
    public static HeatReadingPayload gauge(ServerLevel level, BlockPos pos, boolean open) {
        for (LiquidNet n : Liquids.nets(level)) {
            int[] a = n.b.at.get(pos.asLong());
            if (a == null) {
                if (n.tankNode(pos) != null) return tank(level, pos, open);
                continue;
            }
            var net = n.b.net;
            double bore = a[1] < 0 ? 0.05 : n.b.bore.getOrDefault(a[1], 0.05);
            // A steam pipe adds a flag and its temperature (°C): its flow's kg/h, not L/s.
            List<Float> nums = List.of((float) (net.gauge(a[0]) / 1000), (float) (a[1] < 0 ? 0 : n.shown(Math.abs(net.flow(a[1])))),
                    (float) (100 * Math.max(0, net.gauge(a[0])) / (a[1] < 0 ? dev.concord.sim.flows.PipeGraph.rating(bore) : n.b.rating(a[1]))), n.gas() ? 1f : 0f, (float) (net.temperature(a[0]) - 273.15));
            List<HeatReadingPayload.Series> series = new ArrayList<>();
            var r = n.probes.get(LiquidNet.key(a[0], a[1]));
            if (r != null) {
                float[][] h = r.snapshot();
                series.add(line("pressure", 0xFF7FB4FF, "kPa", h[0], h[1]));
                series.add(line("flow", 0xFFB0E0B0, n.gas() ? "kg/h" : "L/s", h[0], h[2]));
            }
            return new HeatReadingPayload(pos, level.getBlockState(pos).getBlock().getDescriptionId(), HeatReadingPayload.LIQUID, nums, series, open);
        }
        return null;
    }

    /** A tank's screen: what it holds, of how much, its depth and the pressure at its foot, its flows, and their history. */
    public static HeatReadingPayload tank(ServerLevel level, BlockPos pos, boolean open) {
        for (LiquidNet n : Liquids.nets(level)) {
            Integer node = n.tankNode(pos);
            if (node == null) continue;
            var net = n.b.net;
            Fluid fluid = Fluids.get(n.fluid);
            double rho = n.density();
            long floor = n.b.cellOf.get(node);
            double[] io = inOut(n, node);
            // What it carries, by name ("salt,ammonia"), and each share (%) from the ninth number on.
            String carried = fluid == null ? "" : String.join(",", fluid.carries());
            List<Float> nums = new ArrayList<>(List.of((float) (net.mass(node) / rho), (float) (n.columns.get(floor).size() * TankBlockEntity.VOLUME),
                    (float) net.level(node), (float) (net.level(node) * Fluid.G * rho / 1000), (float) (io[0] / rho * 1000),
                    (float) (io[1] / rho * 1000), (float) (net.share(node, 0) * 100), (float) (net.temperature(node) - 273.15)));
            if (fluid != null) for (int i = 0; i < fluid.carries().size(); i++) nums.add((float) (net.share(node, i) * 100));
            List<HeatReadingPayload.Series> series = new ArrayList<>();
            var r = n.tanks.get(floor);
            if (r != null) {
                float[][] h = r.snapshot();
                series.add(line("stored", 0xFF7FB4FF, "m³", h[0], h[1]));
                series.add(line("in", 0xFFB0E0B0, "L/s", h[0], h[2]));
                series.add(line("out", 0xFFE8A06A, "L/s", h[0], h[3]));
            }
            return new HeatReadingPayload(pos, n.fluid + "|" + carried, HeatReadingPayload.TANK, nums, series, open);
        }
        return null;
    }

    public static void sendTank(net.minecraft.server.level.ServerPlayer player, ServerLevel level, BlockPos pos, boolean open) {
        var r = tank(level, pos, open);
        if (r != null) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, r);
        else if (open) player.displayClientMessage(Component.translatable("concord.tank.empty"), true);
    }

    private static FlueViewPayload.Joint joint(BlockPos p, Direction face, double pascals, double rating) {
        double off = face == null ? 0 : 0.45;
        return new FlueViewPayload.Joint((float) (p.getX() + 0.5 + (face == null ? 0 : face.getStepX()) * off),
                (float) (p.getY() + 0.5 + (face == null ? 0 : face.getStepY()) * off), (float) (p.getZ() + 0.5 + (face == null ? 0 : face.getStepZ()) * off),
                (float) pascals, (float) rating);
    }

    /**
     * The places a network's pressure is read at, near enough: each joint of its pipes, each face of a
     * pump (its suction, and what it delivers), a tank's foot, an intake.
     */
    private static void joints(ServerLevel level, LiquidNet n, BlockPos near, int range, int max, List<FlueViewPayload.Joint> out) {
        var net = n.b.net;
        for (var e : n.b.at.entrySet()) {
            long c = e.getKey();
            int node = e.getValue()[0], pipe = e.getValue()[1];
            // A key cell reads as its own junction; a pump's cell is its two faces, below.
            if (out.size() >= max || n.b.pump.containsKey(c) || !Long.valueOf(c).equals(n.b.cellOf.get(node))) continue;
            BlockPos p = BlockPos.of(c);
            if (p.closerThan(near, range)) out.add(joint(p, null, net.gauge(node), pipe < 0 ? dev.concord.sim.flows.PipeGraph.rating(0.05) : n.b.rating(pipe)));
        }
        for (var e : n.b.pump.entrySet()) {
            BlockPos p = n.pumps.get(e.getKey());
            if (p == null || out.size() >= max || !p.closerThan(near, range)) continue;
            Direction[] faces = LiquidGraphs.ports(level.getBlockState(p));
            if (faces == null) continue;
            out.add(joint(p, faces[0], net.gauge(net.from(e.getValue())), 0));
            out.add(joint(p, faces[1], net.gauge(net.to(e.getValue())), 0));
        }
        for (var e : n.b.tank.entrySet()) {
            BlockPos p = BlockPos.of(e.getKey());
            if (out.size() < max && p.closerThan(near, range)) out.add(joint(p, null, net.gauge(e.getValue()), 0));
        }
        for (var e : n.b.intake.entrySet()) {
            BlockPos p = BlockPos.of(e.getKey());
            if (out.size() < max && p.closerThan(near, range)) out.add(joint(p, null, net.gauge(e.getValue()), 0));
        }
    }

    /**
     * The liquid pipes near a place as flue-view steps: pressure (Pa: its worse end, for its colour against
     * its rating), flow (L/s), °C, first carried share (%), rating; and the places their pressure is read at.
     */
    public static void view(ServerLevel level, BlockPos near, int range, int max, List<FlueViewPayload.Step> out, List<FlueViewPayload.Joint> joints) {
        for (LiquidNet n : Liquids.nets(level)) {
            boolean close = false;
            for (long c : n.b.cellOf.values()) if (BlockPos.of(c).closerThan(near, range)) {
                close = true;
                break;
            }
            if (!close) continue;
            joints(level, n, near, range, max, joints);
            var net = n.b.net;
            for (var e : n.b.path.entrySet()) {
                int pipe = e.getKey();
                List<Long> path = e.getValue();
                int a = net.from(pipe), b = net.to(pipe);
                double flow = net.flow(pipe);
                int up = flow >= 0 ? a : b;
                boolean spill = n.b.spills.containsValue(pipe);
                double pa = spill ? net.gauge(a) : Math.max(net.gauge(a), net.gauge(b)); // the worse end, against its rating
                // L/s of a liquid, kg/h of steam (its density is no constant: dividing by it gave Infinity).
                var v = new FlueViewPayload.Values((float) pa, (float) n.shown(flow), (float) (net.temperature(up) - 273.15),
                        (float) (net.share(up, 0) * 100), (float) n.b.rating(pipe), n.gas());
                for (int i = 0; i + 1 < path.size() && out.size() < max; i++) {
                    out.add(new FlueViewPayload.Step(BlockPos.of(path.get(i)), BlockPos.of(path.get(i + 1)), v, i == (path.size() - 2) / 2, spill));
                }
            }
        }
    }
}
