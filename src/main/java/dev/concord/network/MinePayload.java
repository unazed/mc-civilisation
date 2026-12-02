package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: a change from a mine's screen. action "share": a mineral's share up (+1) or
 * down (-1) a step; "target": the units a day typed in value; "reset": the target back to its default.
 */
public record MinePayload(BlockPos mine, String action, String mineral, int step, String value) implements CustomPacketPayload {
    public static final Type<MinePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "mine"));

    public static final StreamCodec<ByteBuf, MinePayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, MinePayload::mine,
            ByteBufCodecs.STRING_UTF8, MinePayload::action,
            ByteBufCodecs.STRING_UTF8, MinePayload::mineral,
            ByteBufCodecs.VAR_INT, MinePayload::step,
            ByteBufCodecs.STRING_UTF8, MinePayload::value,
            MinePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
