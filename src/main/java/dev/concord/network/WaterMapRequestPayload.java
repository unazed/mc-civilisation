package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: the ground water around the player, this many chunks out. */
public record WaterMapRequestPayload(long centre, int radius) implements CustomPacketPayload {
    public static final Type<WaterMapRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "water_map_request"));

    public static final StreamCodec<ByteBuf, WaterMapRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, WaterMapRequestPayload::centre,
            ByteBufCodecs.VAR_INT, WaterMapRequestPayload::radius,
            WaterMapRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
