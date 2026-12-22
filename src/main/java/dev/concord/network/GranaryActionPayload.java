package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: change a food's portion at a Granary by steps of half an item (negative: smaller); with item MEALS, whether the Town Hall serves meals (1: on, -1: off). */
public record GranaryActionPayload(BlockPos granary, String item, int steps) implements CustomPacketPayload {
    public static final String MEALS = "";
    public static final Type<GranaryActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "granary_action"));

    public static final StreamCodec<ByteBuf, GranaryActionPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, GranaryActionPayload::granary,
            ByteBufCodecs.STRING_UTF8, GranaryActionPayload::item,
            ByteBufCodecs.VAR_INT, GranaryActionPayload::steps,
            GranaryActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
