package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Server to client: outline these blocks in the world for a few seconds, through walls (red for problems). */
public record HighlightPayload(List<BlockPos> blocks, boolean red) implements CustomPacketPayload {
    public static final Type<HighlightPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "highlight"));

    public static final StreamCodec<ByteBuf, HighlightPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), HighlightPayload::blocks,
            ByteBufCodecs.BOOL, HighlightPayload::red,
            HighlightPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
