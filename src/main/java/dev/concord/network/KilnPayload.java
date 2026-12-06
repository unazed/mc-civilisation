package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a kiln's burn-at stepped up (+1) or down (−1), a step or (big) four. */
public record KilnPayload(BlockPos crown, int step) implements CustomPacketPayload {
    public static final Type<KilnPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "kiln"));

    public static final StreamCodec<ByteBuf, KilnPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, KilnPayload::crown,
            ByteBufCodecs.VAR_INT, KilnPayload::step,
            KilnPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
