package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: the admin keybind was pressed. */
public record RequestAdminPayload() implements CustomPacketPayload {
    public static final RequestAdminPayload INSTANCE = new RequestAdminPayload();

    public static final Type<RequestAdminPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "request_admin"));

    public static final StreamCodec<ByteBuf, RequestAdminPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
