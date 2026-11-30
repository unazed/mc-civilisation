package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: send one commodity's market history in a settlement ("" for the most in demand). */
public record MarketRequestPayload(UUID settlement, String item) implements CustomPacketPayload {
    public static final Type<MarketRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "market_request"));

    public static final StreamCodec<ByteBuf, MarketRequestPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, MarketRequestPayload::settlement,
            ByteBufCodecs.STRING_UTF8, MarketRequestPayload::item,
            MarketRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
