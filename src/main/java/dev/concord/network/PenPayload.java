package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a change from a pen's screen: how many of a kind (Husbandry.Kind's id) it keeps, so many up or down. */
public record PenPayload(BlockPos pen, String kind, int step) implements CustomPacketPayload {
    public static final Type<PenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "pen"));

    public static final StreamCodec<ByteBuf, PenPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, PenPayload::pen,
            ByteBufCodecs.STRING_UTF8, PenPayload::kind,
            ByteBufCodecs.INT, PenPayload::step,
            PenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
