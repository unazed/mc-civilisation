package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/**
 * Server to client: the current path of a mob tracked with the debug tool. Sent a few times a
 * second while tracked; nodes is empty when it has no path. tracking false means stop drawing it.
 */
public record DebugPathPayload(int entityId, boolean tracking, List<BlockPos> nodes, int next,
                               Optional<BlockPos> target) implements CustomPacketPayload {

    public static final Type<DebugPathPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "debug_path"));

    public static final StreamCodec<ByteBuf, DebugPathPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DebugPathPayload::entityId,
            ByteBufCodecs.BOOL, DebugPathPayload::tracking,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), DebugPathPayload::nodes,
            ByteBufCodecs.VAR_INT, DebugPathPayload::next,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), DebugPathPayload::target,
            DebugPathPayload::new);

    public static DebugPathPayload stop(int entityId) {
        return new DebugPathPayload(entityId, false, List.of(), 0, Optional.empty());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
