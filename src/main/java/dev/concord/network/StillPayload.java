package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server, from a tar still's screen: "automatic" (value 1 or 0), "cut" (value: the cut's
 * index × 1000 + its °C), or a step done by hand: "charge", "turn", "draw".
 */
public record StillPayload(BlockPos pos, String action, float value) implements CustomPacketPayload {
    public static final Type<StillPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "still"));

    public static final StreamCodec<ByteBuf, StillPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, StillPayload::pos,
            ByteBufCodecs.STRING_UTF8, StillPayload::action,
            ByteBufCodecs.FLOAT, StillPayload::value,
            StillPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
