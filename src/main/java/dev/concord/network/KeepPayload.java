package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: how many of something it makes a workshop keeps in stock before it stops, as typed ("" for no limit). */
public record KeepPayload(BlockPos pos, String item, String amount) implements CustomPacketPayload {
    public static final Type<KeepPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "workshop_keep"));

    public static final StreamCodec<ByteBuf, KeepPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, KeepPayload::pos,
            ByteBufCodecs.STRING_UTF8, KeepPayload::item,
            ByteBufCodecs.STRING_UTF8, KeepPayload::amount,
            KeepPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
