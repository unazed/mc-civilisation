package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: send my journal (on its key, and once a second while it's open); read, an entry just opened ("" none). */
public record JournalAskPayload(String read) implements CustomPacketPayload {
    public static final Type<JournalAskPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "journal_ask"));

    public static final StreamCodec<ByteBuf, JournalAskPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, JournalAskPayload::read, JournalAskPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
