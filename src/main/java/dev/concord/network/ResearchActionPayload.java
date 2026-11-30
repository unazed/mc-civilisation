package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: change a tech in the research tab. action is "more", "less" (its share) or "samples" (toggle). */
public record ResearchActionPayload(String tech, String action) implements CustomPacketPayload {
    public static final Type<ResearchActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "research_action"));

    public static final StreamCodec<ByteBuf, ResearchActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ResearchActionPayload::tech,
            ByteBufCodecs.STRING_UTF8, ResearchActionPayload::action,
            ResearchActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
