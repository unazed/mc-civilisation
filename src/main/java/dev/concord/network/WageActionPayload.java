package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Client to server: change a profession's wage basket in a settlement. action is "add" (item),
 * "item" (line index to item), "more" / "less" (line index; big for steps of 8) or "remove" (line index);
 * "basket" / "coin" for what it's paid in, and for coin "auto" or "set" (index: how many).
 */
public record WageActionPayload(UUID settlement, String profession, String action, String item, int index, boolean big)
        implements CustomPacketPayload {
    public static final Type<WageActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "wage_action"));

    public static final StreamCodec<ByteBuf, WageActionPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, WageActionPayload::settlement,
            ByteBufCodecs.STRING_UTF8, WageActionPayload::profession,
            ByteBufCodecs.STRING_UTF8, WageActionPayload::action,
            ByteBufCodecs.STRING_UTF8, WageActionPayload::item,
            ByteBufCodecs.VAR_INT, WageActionPayload::index,
            ByteBufCodecs.BOOL, WageActionPayload::big,
            WageActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
