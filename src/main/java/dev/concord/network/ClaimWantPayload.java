package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: I want my claim to grow to this chunk, or no longer do (settlement/Claims.want). */
public record ClaimWantPayload(long chunk) implements CustomPacketPayload {
    public static final Type<ClaimWantPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_want"));
    public static final StreamCodec<ByteBuf, ClaimWantPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, ClaimWantPayload::chunk,
            ClaimWantPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
