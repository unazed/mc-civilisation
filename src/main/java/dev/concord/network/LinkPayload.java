package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: link a structure and a stockpile, or undo that. Actions: "draw" (the structure
 * takes from the stockpile), "deliver" (it carries its goods there: those listed, or all of them
 * if none are), "undraw", "undeliver".
 */
public record LinkPayload(BlockPos structure, BlockPos stockpile, String action, java.util.List<String> goods) implements CustomPacketPayload {
    public static final Type<LinkPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "link"));

    public static final StreamCodec<ByteBuf, LinkPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LinkPayload::structure,
            BlockPos.STREAM_CODEC, LinkPayload::stockpile,
            ByteBufCodecs.STRING_UTF8, LinkPayload::action,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), LinkPayload::goods,
            LinkPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
