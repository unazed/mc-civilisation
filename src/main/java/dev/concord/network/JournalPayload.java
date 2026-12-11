package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: where a player's journal stands. The techs their colony has researched, the
 * entries they've read, and the tasks done (sim/Journal.key). The entries themselves are sim/Journal's.
 */
public record JournalPayload(List<String> researched, List<String> read, List<String> done) implements CustomPacketPayload {
    public static final Type<JournalPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "journal"));

    public static final StreamCodec<ByteBuf, JournalPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), JournalPayload::researched,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), JournalPayload::read,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), JournalPayload::done,
            JournalPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
