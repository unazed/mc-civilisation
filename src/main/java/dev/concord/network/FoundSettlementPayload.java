package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Client to server: the player confirmed founding with these names, bringing this many villagers
 * from each settlement (ignored for a capital). The server re-checks everything.
 */
public record FoundSettlementPayload(BlockPos pos, String colonyName, String settlementName, List<Allocation> settlers)
        implements CustomPacketPayload {

    public static final Type<FoundSettlementPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "found_settlement"));

    /** Names are capped well above any sensible config value so a bad client can't send huge strings. */
    public static final StreamCodec<ByteBuf, FoundSettlementPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FoundSettlementPayload::pos,
            ByteBufCodecs.stringUtf8(128), FoundSettlementPayload::colonyName,
            ByteBufCodecs.stringUtf8(128), FoundSettlementPayload::settlementName,
            Allocation.LIST_CODEC, FoundSettlementPayload::settlers,
            FoundSettlementPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
