package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: how would my claim grow to this chunk I want (settlement/Claims.path). */
public record ClaimPathRequestPayload(long chunk) implements CustomPacketPayload {
    public static final Type<ClaimPathRequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_path_request"));
    public static final StreamCodec<ByteBuf, ClaimPathRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, ClaimPathRequestPayload::chunk,
            ClaimPathRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
