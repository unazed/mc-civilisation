package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: send me the claims around me. openMap says whether to open the map screen on arrival. */
public record ClaimsRequestPayload(long centre, int radius, boolean openMap) implements CustomPacketPayload {

    public static final Type<ClaimsRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claims_request"));

    public static final StreamCodec<ByteBuf, ClaimsRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, ClaimsRequestPayload::centre,
            ByteBufCodecs.VAR_INT, ClaimsRequestPayload::radius,
            ByteBufCodecs.BOOL, ClaimsRequestPayload::openMap,
            ClaimsRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
