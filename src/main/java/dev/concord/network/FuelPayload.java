package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: allow a structure (a workshop) to burn a fuel (an item id), or stop it. */
public record FuelPayload(BlockPos structure, String item, boolean allow) implements CustomPacketPayload {
    public static final Type<FuelPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "fuel"));

    public static final StreamCodec<ByteBuf, FuelPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FuelPayload::structure,
            ByteBufCodecs.STRING_UTF8, FuelPayload::item,
            ByteBufCodecs.BOOL, FuelPayload::allow,
            FuelPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
