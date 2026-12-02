package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: a test engine's or test load's settings and what it's doing now (rpm, N·m). */
public record TestBenchViewPayload(BlockPos pos, boolean engine, double first, double second, boolean reverse, float rpm,
                                   float torque) implements CustomPacketPayload {
    public static final Type<TestBenchViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "test_bench_view"));

    private record Set(double first, double second, boolean reverse) {
    }

    private record Now(float rpm, float torque) {
    }

    private static final StreamCodec<ByteBuf, Set> SET = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Set::first, ByteBufCodecs.DOUBLE, Set::second, ByteBufCodecs.BOOL, Set::reverse, Set::new);
    private static final StreamCodec<ByteBuf, Now> NOW = StreamCodec.composite(
            ByteBufCodecs.FLOAT, Now::rpm, ByteBufCodecs.FLOAT, Now::torque, Now::new);

    public static final StreamCodec<ByteBuf, TestBenchViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, TestBenchViewPayload::pos,
            ByteBufCodecs.BOOL, TestBenchViewPayload::engine,
            SET, p -> new Set(p.first(), p.second(), p.reverse()),
            NOW, p -> new Now(p.rpm(), p.torque()),
            (pos, engine, set, now) -> new TestBenchViewPayload(pos, engine, set.first(), set.second(), set.reverse(), now.rpm(), now.torque()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
