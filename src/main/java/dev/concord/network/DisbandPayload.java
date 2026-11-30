package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/**
 * Client to server: disband a settlement, sending this many of its villagers to each other
 * settlement; the rest are forgotten. Disbanding the capital ends the colony (moves are ignored).
 */
public record DisbandPayload(UUID settlement, List<Allocation> moves) implements CustomPacketPayload {
    public static final Type<DisbandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "disband"));

    public static final StreamCodec<ByteBuf, DisbandPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, DisbandPayload::settlement,
            Allocation.LIST_CODEC, DisbandPayload::moves,
            DisbandPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
