package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: one family's abundance over a square of chunks (row by row, x fastest,
 * 0..255), the families there are to pick from, and the family's depth band below ground.
 */
public record DepositMapPayload(List<String> families, int family, long centre, int radius, byte[] values, Band band)
        implements CustomPacketPayload {

    public record Band(int min, int max) {
        public static final StreamCodec<ByteBuf, Band> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Band::min,
                ByteBufCodecs.VAR_INT, Band::max,
                Band::new);
    }

    public static final Type<DepositMapPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "deposit_map"));

    public static final StreamCodec<ByteBuf, DepositMapPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), DepositMapPayload::families,
            ByteBufCodecs.VAR_INT, DepositMapPayload::family,
            ByteBufCodecs.VAR_LONG, DepositMapPayload::centre,
            ByteBufCodecs.VAR_INT, DepositMapPayload::radius,
            ByteBufCodecs.BYTE_ARRAY, DepositMapPayload::values,
            Band.STREAM_CODEC, DepositMapPayload::band,
            DepositMapPayload::new);

    /** Abundance 0..1 of chunk (dx, dz) from the north-west corner. */
    public double at(int dx, int dz) {
        int n = 2 * radius + 1;
        return (values[dz * n + dx] & 0xFF) / 255.0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
