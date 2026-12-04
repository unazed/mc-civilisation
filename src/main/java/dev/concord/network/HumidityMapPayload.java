package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to client: how humid it is over a square of chunks (0..255 for arid to humid), sampled every
 * step chunks far out as the water map is, row by row, x fastest.
 */
public record HumidityMapPayload(long centre, int radius, int step, byte[] humidity) implements CustomPacketPayload {
    public static final Type<HumidityMapPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "humidity_map"));

    public static final StreamCodec<ByteBuf, HumidityMapPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, HumidityMapPayload::centre,
            ByteBufCodecs.VAR_INT, HumidityMapPayload::radius,
            ByteBufCodecs.VAR_INT, HumidityMapPayload::step,
            ByteBufCodecs.BYTE_ARRAY, HumidityMapPayload::humidity,
            HumidityMapPayload::new);

    /** A chunk's humidity (by its column and row in the square), 0 arid to 1 humid. */
    public double at(int cx, int cz) {
        int i = (cz / step) * WaterMapPayload.across(radius, step) + cx / step;
        return i < 0 || i >= humidity.length ? 0 : (humidity[i] & 0xFF) / 255.0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
