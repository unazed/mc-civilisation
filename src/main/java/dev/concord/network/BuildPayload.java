package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: make one of a settlement block at this Workbench, from the stockpiles. */
public record BuildPayload(BlockPos workbench, String block) implements CustomPacketPayload {
    public static final Type<BuildPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "build"));

    public static final StreamCodec<ByteBuf, BuildPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, BuildPayload::workbench,
            ByteBufCodecs.STRING_UTF8, BuildPayload::block,
            BuildPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
