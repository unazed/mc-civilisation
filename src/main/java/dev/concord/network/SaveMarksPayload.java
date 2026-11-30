package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: shift + left-click with the marking tool, to check and save its draft. */
public record SaveMarksPayload() implements CustomPacketPayload {
    public static final SaveMarksPayload INSTANCE = new SaveMarksPayload();

    public static final Type<SaveMarksPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "save_marks"));

    public static final StreamCodec<ByteBuf, SaveMarksPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
