package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a grouped import's member allowed, denied, or moved up or down its priority list ("allow", "deny", "up", "down"). */
public record GroupPayload(BlockPos structure, String group, String item, String action) implements CustomPacketPayload {
    public static final Type<GroupPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "group"));

    public static final StreamCodec<ByteBuf, GroupPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, GroupPayload::structure,
            ByteBufCodecs.STRING_UTF8, GroupPayload::group,
            ByteBufCodecs.STRING_UTF8, GroupPayload::item,
            ByteBufCodecs.STRING_UTF8, GroupPayload::action,
            GroupPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
