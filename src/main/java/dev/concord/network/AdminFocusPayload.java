package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Server to client, sent just before an admin snapshot: open the menu on this villager's profile
 * (their settlement's People page, them picked, on Summary). From clicking a villager in the world.
 */
public record AdminFocusPayload(UUID settlement, UUID villager) implements CustomPacketPayload {
    public static final Type<AdminFocusPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "admin_focus"));

    public static final StreamCodec<ByteBuf, AdminFocusPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, AdminFocusPayload::settlement,
            UUIDUtil.STREAM_CODEC, AdminFocusPayload::villager,
            AdminFocusPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
