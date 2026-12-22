package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a shaft furnace's charcoal to an ore and "keep it going" set, or (tap) the furnace tapped into the player's hands. */
public record SmelterPayload(BlockPos top, float charcoal, boolean keepGoing, boolean tap) implements CustomPacketPayload {
    public static final Type<SmelterPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "smelter"));

    public static final StreamCodec<ByteBuf, SmelterPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SmelterPayload::top,
            ByteBufCodecs.FLOAT, SmelterPayload::charcoal,
            ByteBufCodecs.BOOL, SmelterPayload::keepGoing,
            ByteBufCodecs.BOOL, SmelterPayload::tap,
            SmelterPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
