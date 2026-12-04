package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to client: the ground water over a square of chunks. Far out it's sampled every step chunks
 * (a sample stands for the step × step chunks round it), row by row, x fastest: how far down the
 * water is as the world was made (0..255 from depthLo to depthHi m), how fast it refills at most
 * (0..255 from refillLo to refillHi L/s), and how far wells have drawn it down (0..255 up to drawnHi m).
 */
public record WaterMapPayload(long centre, int radius, int step, Scale scale, Data data) implements CustomPacketPayload {

    public record Scale(float depthLo, float depthHi, float refillLo, float refillHi, float drawnHi) {
        public static final StreamCodec<ByteBuf, Scale> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Scale::depthLo,
                ByteBufCodecs.FLOAT, Scale::depthHi,
                ByteBufCodecs.FLOAT, Scale::refillLo,
                ByteBufCodecs.FLOAT, Scale::refillHi,
                ByteBufCodecs.FLOAT, Scale::drawnHi,
                Scale::new);
    }

    public record Data(byte[] depth, byte[] refill, byte[] drawn) {
        public static final StreamCodec<ByteBuf, Data> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BYTE_ARRAY, Data::depth,
                ByteBufCodecs.BYTE_ARRAY, Data::refill,
                ByteBufCodecs.BYTE_ARRAY, Data::drawn,
                Data::new);
    }

    public static final Type<WaterMapPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "water_map"));

    public static final StreamCodec<ByteBuf, WaterMapPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, WaterMapPayload::centre,
            ByteBufCodecs.VAR_INT, WaterMapPayload::radius,
            ByteBufCodecs.VAR_INT, WaterMapPayload::step,
            Scale.STREAM_CODEC, WaterMapPayload::scale,
            Data.STREAM_CODEC, WaterMapPayload::data,
            WaterMapPayload::new);

    /** Samples across for a square this many chunks out, sampled every step. */
    public static int across(int radius, int step) {
        return (2 * radius + step) / step;
    }

    public int across() {
        return across(radius, step);
    }

    private static double share(byte[] values, int i) {
        return i < 0 || i >= values.length ? 0 : (values[i] & 0xFF) / 255.0;
    }

    private int index(int cx, int cz) {
        return (cz / step) * across() + cx / step;
    }

    /** A chunk's (by its column and row in the square) depth, 0 at depthLo to 1 at depthHi; and the same of its refilling. */
    public double depthShare(int cx, int cz) {
        return share(data.depth(), index(cx, cz));
    }

    public double refillShare(int cx, int cz) {
        return share(data.refill(), index(cx, cz));
    }

    /** How far down the water is as the world was made (m), its refilling at most (L/s), and how far it's drawn down now (m). */
    public double depth(int cx, int cz) {
        return scale.depthLo() + depthShare(cx, cz) * (scale.depthHi() - scale.depthLo());
    }

    public double refill(int cx, int cz) {
        return scale.refillLo() + refillShare(cx, cz) * (scale.refillHi() - scale.refillLo());
    }

    public double drawn(int cx, int cz) {
        return share(data.drawn(), index(cx, cz)) * scale.drawnHi();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
