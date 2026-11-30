package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a Town Hall was clicked on the claim map; travel there. */
public record TravelPayload(BlockPos hall) implements CustomPacketPayload {
    public static final Type<TravelPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "travel"));

    public static final StreamCodec<ByteBuf, TravelPayload> STREAM_CODEC =
            BlockPos.STREAM_CODEC.map(TravelPayload::new, TravelPayload::hall);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
