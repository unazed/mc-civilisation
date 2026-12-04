package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: set a creative source's, sink's or heat source's field: "fluid" (text), "mode"
 * (flips it), "rate", "pressure" or "celsius" (value, in SI: kg/s or W, Pa, °C).
 */
public record SourcePayload(BlockPos pos, String field, double value, String text) implements CustomPacketPayload {
    public static final Type<SourcePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "source"));

    public static final StreamCodec<ByteBuf, SourcePayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SourcePayload::pos,
            ByteBufCodecs.STRING_UTF8, SourcePayload::field,
            ByteBufCodecs.DOUBLE, SourcePayload::value,
            ByteBufCodecs.STRING_UTF8, SourcePayload::text,
            SourcePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
