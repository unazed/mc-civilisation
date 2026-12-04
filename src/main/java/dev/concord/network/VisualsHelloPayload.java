package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server on joining, from the visuals addon only: send me what I need to draw (plumes). */
public record VisualsHelloPayload() implements CustomPacketPayload {
    public static final Type<VisualsHelloPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "visuals_hello"));
    public static final StreamCodec<ByteBuf, VisualsHelloPayload> STREAM_CODEC = StreamCodec.unit(new VisualsHelloPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
