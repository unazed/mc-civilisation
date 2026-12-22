package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: the wind around the player, this many chunks out. */
public record WindMapRequestPayload(long centre, int radius) implements CustomPacketPayload {
    public static final Type<WindMapRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "wind_map_request"));

    public static final StreamCodec<ByteBuf, WindMapRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, WindMapRequestPayload::centre,
            ByteBufCodecs.VAR_INT, WindMapRequestPayload::radius,
            WindMapRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
