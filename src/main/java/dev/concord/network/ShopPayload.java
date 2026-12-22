package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a change from a market's screen to one of its goods: "add" it, "remove" it, or "keep" so many more or fewer out. */
public record ShopPayload(BlockPos market, String action, String item, int step) implements CustomPacketPayload {
    public static final Type<ShopPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "shop"));

    public static final StreamCodec<ByteBuf, ShopPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ShopPayload::market,
            ByteBufCodecs.STRING_UTF8, ShopPayload::action,
            ByteBufCodecs.STRING_UTF8, ShopPayload::item,
            ByteBufCodecs.INT, ShopPayload::step,
            ShopPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
