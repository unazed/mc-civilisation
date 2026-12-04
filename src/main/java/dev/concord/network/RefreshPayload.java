package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server, about once a second while a screen is open: send its data again.
 * screen is "workbench", "farm", "house" or "granary", and pos its block (the admin menu refreshes
 * with RequestAdminPayload, which says which page it's on).
 */
public record RefreshPayload(String screen, BlockPos pos) implements CustomPacketPayload {
    public static final Type<RefreshPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "refresh"));

    public static final StreamCodec<ByteBuf, RefreshPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, RefreshPayload::screen,
            BlockPos.STREAM_CODEC, RefreshPayload::pos,
            RefreshPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
