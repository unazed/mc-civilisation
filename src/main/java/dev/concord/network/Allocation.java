package dev.concord.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;
import java.util.UUID;

/** A number of villagers to or from a settlement (used when founding and when disbanding). */
public record Allocation(UUID settlement, int count) {
    public static final StreamCodec<ByteBuf, Allocation> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Allocation::settlement,
            ByteBufCodecs.VAR_INT, Allocation::count,
            Allocation::new);

    public static final StreamCodec<ByteBuf, List<Allocation>> LIST_CODEC = STREAM_CODEC.apply(ByteBufCodecs.list(256));
}
