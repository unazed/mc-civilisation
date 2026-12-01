package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: show where a villager is (their body glows through walls for a while), or stop showing it. */
public record LocatePayload(UUID villager, boolean show) implements CustomPacketPayload {
    public static final Type<LocatePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "locate"));

    public static final StreamCodec<ByteBuf, LocatePayload> STREAM_CODEC =
            StreamCodec.composite(UUIDUtil.STREAM_CODEC, LocatePayload::villager,
                    net.minecraft.network.codec.ByteBufCodecs.BOOL, LocatePayload::show, LocatePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
