package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to client: the wind over a square of chunks at the reference height, without gusts. Each
 * chunk is sub × sub samples (row by row, x fastest, over the whole square): speed 0..255 from
 * lo to hi m/s and where it blows from (0..255 round the compass from north).
 */
public record WindMapPayload(long centre, int radius, int sub, Scale scale, byte[] speeds, byte[] froms)
        implements CustomPacketPayload {

    /** The speed scale (m/s) and today's prevailing direction (radians it blows from). */
    public record Scale(float lo, float hi, float from) {
        public static final StreamCodec<ByteBuf, Scale> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Scale::lo,
                ByteBufCodecs.FLOAT, Scale::hi,
                ByteBufCodecs.FLOAT, Scale::from,
                Scale::new);
    }

    public static final Type<WindMapPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "wind_map"));

    public static final StreamCodec<ByteBuf, WindMapPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, WindMapPayload::centre,
            ByteBufCodecs.VAR_INT, WindMapPayload::radius,
            ByteBufCodecs.VAR_INT, WindMapPayload::sub,
            Scale.STREAM_CODEC, WindMapPayload::scale,
            ByteBufCodecs.BYTE_ARRAY, WindMapPayload::speeds,
            ByteBufCodecs.BYTE_ARRAY, WindMapPayload::froms,
            WindMapPayload::new);

    /** Samples across. */
    public int size() {
        return (2 * radius + 1) * sub;
    }

    /** 0 at lo, 1 at hi. */
    public double shade(int sx, int sz) {
        return (speeds[sz * size() + sx] & 0xFF) / 255.0;
    }

    public double speed(int sx, int sz) {
        return scale.lo() + shade(sx, sz) * (scale.hi() - scale.lo());
    }

    public double from(int sx, int sz) {
        return (froms[sz * size() + sx] & 0xFF) / 256.0 * Math.PI * 2;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
