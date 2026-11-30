package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: rename a villager (villager set), or the structure whose controller is at pos (villager NONE). */
public record RenamePayload(UUID villager, BlockPos pos, String name) implements CustomPacketPayload {
    public static final UUID NONE = new UUID(0, 0);

    public static final Type<RenamePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "rename"));

    public static final StreamCodec<ByteBuf, RenamePayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, RenamePayload::villager,
            BlockPos.STREAM_CODEC, RenamePayload::pos,
            ByteBufCodecs.stringUtf8(256), RenamePayload::name,
            RenamePayload::new);

    public static RenamePayload villager(UUID villager, String name) {
        return new RenamePayload(villager, BlockPos.ZERO, name);
    }

    public static RenamePayload structure(BlockPos pos, String name) {
        return new RenamePayload(NONE, pos, name);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
