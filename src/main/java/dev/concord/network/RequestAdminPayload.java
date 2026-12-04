package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: send the admin menu's data, for this page (a path, as sim/AdminPages reads it).
 * Sent when the keybind is pressed, about once a second while the menu is open, and when it moves
 * to a page the data it has doesn't cover. The server remembers the page for the snapshots it sends
 * on its own (after a button press, say).
 */
public record RequestAdminPayload(String page) implements CustomPacketPayload {
    public static final Type<RequestAdminPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "request_admin"));

    public static final StreamCodec<ByteBuf, RequestAdminPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256), RequestAdminPayload::page,
            RequestAdminPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
