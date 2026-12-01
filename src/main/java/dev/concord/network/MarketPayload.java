package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/**
 * Server to client: one commodity's market history in a settlement, plus the commodities it keeps
 * history for (most in demand first). Each ring is oldest first, History.STATS floats a slot
 * (NaN: nothing recorded), ending at its last index (an absolute hour or day).
 */
public record MarketPayload(UUID settlement, List<String> items, String item, Ring hours, Ring days, Now now) implements CustomPacketPayload {

    /** The item right now: how many are in the stockpiles, and how many villagers are carrying. */
    public record Now(long stored, long carried) {
        public static final StreamCodec<ByteBuf, Now> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Now::stored,
                ByteBufCodecs.VAR_LONG, Now::carried,
                Now::new);
    }

    public record Ring(long last, List<Float> values) {
        public static final Ring EMPTY = new Ring(Long.MIN_VALUE, List.of());
        public static final StreamCodec<ByteBuf, Ring> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Ring::last,
                ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), Ring::values,
                Ring::new);
    }

    public static final Type<MarketPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "market"));

    public static final StreamCodec<ByteBuf, MarketPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, MarketPayload::settlement,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), MarketPayload::items,
            ByteBufCodecs.STRING_UTF8, MarketPayload::item,
            Ring.STREAM_CODEC, MarketPayload::hours,
            Ring.STREAM_CODEC, MarketPayload::days,
            Now.STREAM_CODEC, MarketPayload::now,
            MarketPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
