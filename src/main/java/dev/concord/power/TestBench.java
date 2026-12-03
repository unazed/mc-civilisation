package dev.concord.power;

import dev.concord.network.TestBenchPayload;
import dev.concord.network.TestBenchViewPayload;
import dev.concord.sim.kinetics.Kinetics;
import dev.concord.sim.kinetics.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** The test engine's and test load's screen: what's set, what it's doing, and changes to it. */
public final class TestBench {
    private static final double RPM = 2 * Math.PI / 60;
    /** What the screen can set: torque (N·m) for both, an engine's free speed (rpm), a load's drag (N·m per rpm). */
    public static final double MAX_TORQUE = 100000, MIN_FREE = 0.1, MAX_FREE = 1000, MAX_DRAG = 10000;

    private TestBench() {
    }

    public static Kinetics.Part part(ServerLevel level, BlockPos pos, boolean engine) {
        double first = engine ? TestEngineBlock.STALL : 500, second = engine ? TestEngineBlock.FREE / RPM : 0;
        boolean reverse = false;
        if (level.getBlockEntity(pos) instanceof TestBenchBlockEntity be) {
            first = be.first();
            second = be.second();
            reverse = be.reverse();
        }
        if (engine) {
            double free = Math.max(1e-3, second * RPM), stall = reverse ? -first : first;
            return new Kinetics.Part(pos.asLong(), 20, Double.POSITIVE_INFINITY, stall, first / free, 0);
        }
        return new Kinetics.Part(pos.asLong(), 2, Double.POSITIVE_INFINITY, 0, second / RPM, first);
    }

    public static void sendView(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof TestBenchBlockEntity be)) return;
        boolean engine = level.getBlockState(pos).getBlock() instanceof TestEngineBlock;
        Network n = Power.networkAt(level, pos);
        double w = n == null ? 0 : n.speed(pos.asLong()), torque;
        Kinetics.Part p = part(level, pos, engine);
        if (engine) {
            // Its own push at its speed: shown negative when the network turns it past its free speed and it brakes.
            double own = p.drive() - p.drag() * w;
            torque = w != 0 && own * w < 0 ? -Math.abs(own) : Math.abs(own);
        } else {
            torque = w != 0 ? p.friction() + p.drag() * Math.abs(w) : p.friction() * (n == null ? 0 : n.restShare());
        }
        PacketDistributor.sendToPlayer(player, new TestBenchViewPayload(pos, engine, be.first(), be.second(), be.reverse(),
                (float) (w / RPM), (float) torque));
    }

    public static void act(ServerPlayer player, TestBenchPayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.pos().getCenter()) > 16 * 16) return;
        if (!(level.getBlockEntity(p.pos()) instanceof TestBenchBlockEntity be)) return;
        boolean engine = level.getBlockState(p.pos()).getBlock() instanceof TestEngineBlock;
        double first = be.first(), second = be.second();
        boolean reverse = be.reverse();
        switch (p.field()) {
            case "first" -> first = clamp(p.value(), 0, MAX_TORQUE);
            case "second" -> second = engine ? clamp(p.value(), MIN_FREE, MAX_FREE) : clamp(p.value(), 0, MAX_DRAG);
            case "reverse" -> reverse = !reverse;
            default -> {
                return;
            }
        }
        be.set(first, second, reverse);
        Power.update(level, p.pos(), part(level, p.pos(), engine));
        sendView(player, level, p.pos());
    }

    private static double clamp(double v, double lo, double hi) {
        return Double.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : lo;
    }
}
