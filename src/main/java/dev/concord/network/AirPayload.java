package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client, once a second while a thermometer's held: the air where they stand (°C), and whether that's a room's (only the server knows rooms). */
public record AirPayload(float celsius, boolean indoors) implements CustomPacketPayload {
    public static final Type<AirPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "air"));

    public static final StreamCodec<ByteBuf, AirPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, AirPayload::celsius,
            ByteBufCodecs.BOOL, AirPayload::indoors,
            AirPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
