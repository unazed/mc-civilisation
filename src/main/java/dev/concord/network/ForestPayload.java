package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: a change from a forester's lodge's screen. action "share": a species' share up
 * (+1) or down (-1) a step; "coppice": the species coppiced or felled, whichever it isn't.
 */
public record ForestPayload(BlockPos lodge, String action, String sapling, int step) implements CustomPacketPayload {
    public static final Type<ForestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "forest"));

    public static final StreamCodec<ByteBuf, ForestPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ForestPayload::lodge,
            ByteBufCodecs.STRING_UTF8, ForestPayload::action,
            ByteBufCodecs.STRING_UTF8, ForestPayload::sapling,
            ByteBufCodecs.VAR_INT, ForestPayload::step,
            ForestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
