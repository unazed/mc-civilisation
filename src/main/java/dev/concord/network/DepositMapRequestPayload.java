package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a family's deposit map around the player, this many chunks out. */
public record DepositMapRequestPayload(int family, long centre, int radius) implements CustomPacketPayload {
    public static final Type<DepositMapRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "deposit_map_request"));

    public static final StreamCodec<ByteBuf, DepositMapRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DepositMapRequestPayload::family,
            ByteBufCodecs.VAR_LONG, DepositMapRequestPayload::centre,
            ByteBufCodecs.VAR_INT, DepositMapRequestPayload::radius,
            DepositMapRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
