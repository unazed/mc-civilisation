package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: set a test engine's or load's field ("first", "second"), or flip its direction ("reverse"). */
public record TestBenchPayload(BlockPos pos, String field, double value) implements CustomPacketPayload {
    public static final Type<TestBenchPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "test_bench"));

    public static final StreamCodec<ByteBuf, TestBenchPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, TestBenchPayload::pos,
            ByteBufCodecs.STRING_UTF8, TestBenchPayload::field,
            ByteBufCodecs.DOUBLE, TestBenchPayload::value,
            TestBenchPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
