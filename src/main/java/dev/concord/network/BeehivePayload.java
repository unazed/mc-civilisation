package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a beehive oven's "keep it going" set on or off, and whether it cokes low (sealed). */
public record BeehivePayload(BlockPos top, boolean keepGoing, boolean low) implements CustomPacketPayload {
    public static final Type<BeehivePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "beehive"));

    public static final StreamCodec<ByteBuf, BeehivePayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, BeehivePayload::top,
            ByteBufCodecs.BOOL, BeehivePayload::keepGoing,
            ByteBufCodecs.BOOL, BeehivePayload::low,
            BeehivePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
