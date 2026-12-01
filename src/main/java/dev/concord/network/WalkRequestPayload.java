package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;
import java.util.UUID;

/**
 * Client to server: show the paths behind a walking figure. With a villager: their day's walks
 * (from and to are ignored). Without: a farm's walk to a stockpile (from the farm, to the stockpile).
 */
public record WalkRequestPayload(Optional<UUID> villager, BlockPos from, BlockPos to) implements CustomPacketPayload {
    public static final Type<WalkRequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "walk_request"));

    public static final StreamCodec<ByteBuf, WalkRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), WalkRequestPayload::villager,
            BlockPos.STREAM_CODEC, WalkRequestPayload::from,
            BlockPos.STREAM_CODEC, WalkRequestPayload::to,
            WalkRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
