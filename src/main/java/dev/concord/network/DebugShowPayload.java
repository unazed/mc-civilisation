package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: a controller's boundaries and containers, shown for a few seconds by the
 * debug tool. room and working are cells packed with RoomScanner.pack.
 */
public record DebugShowPayload(String dimension, BlockPos controller, List<Long> room, List<Long> working,
                               List<BlockPos> containers, List<BlockPos> mixed) implements CustomPacketPayload {

    private static final StreamCodec<ByteBuf, List<Long>> CELLS = ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list());
    private static final StreamCodec<ByteBuf, List<BlockPos>> BLOCKS = BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list());

    public static final Type<DebugShowPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "debug_show"));

    public static final StreamCodec<ByteBuf, DebugShowPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, DebugShowPayload::dimension,
            BlockPos.STREAM_CODEC, DebugShowPayload::controller,
            CELLS, DebugShowPayload::room,
            CELLS, DebugShowPayload::working,
            BLOCKS, DebugShowPayload::containers,
            BLOCKS, DebugShowPayload::mixed,
            DebugShowPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
