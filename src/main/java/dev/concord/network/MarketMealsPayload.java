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

/** Server to client, with the market history: servings eaten each hour for the last two weeks, oldest first, ending at hour last. */
public record MarketMealsPayload(UUID settlement, long last, List<Float> servings) implements CustomPacketPayload {
    public static final Type<MarketMealsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "market_meals"));

    public static final StreamCodec<ByteBuf, MarketMealsPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, MarketMealsPayload::settlement,
            ByteBufCodecs.VAR_LONG, MarketMealsPayload::last,
            ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), MarketMealsPayload::servings,
            MarketMealsPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
