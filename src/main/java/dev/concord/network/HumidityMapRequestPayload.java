package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: how humid it is around the player, this many chunks out. */
public record HumidityMapRequestPayload(long centre, int radius) implements CustomPacketPayload {
    public static final Type<HumidityMapRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "humidity_map_request"));

    public static final StreamCodec<ByteBuf, HumidityMapRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, HumidityMapRequestPayload::centre,
            ByteBufCodecs.VAR_INT, HumidityMapRequestPayload::radius,
            HumidityMapRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
