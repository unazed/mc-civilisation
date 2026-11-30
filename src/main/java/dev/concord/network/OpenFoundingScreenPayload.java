package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/**
 * Server to client: the site passed its checks, ask the player for names. For a settlement after
 * the capital, also lists the settlements that can spare villagers, and how many must go in total.
 */
public record OpenFoundingScreenPayload(BlockPos pos, boolean needsColonyName, String colonyName, int maxNameLength,
                                        List<Source> sources, int settlersRequired)
        implements CustomPacketPayload {

    /** A settlement settlers can come from: how many live there and how many it can spare. */
    public record Source(UUID id, String name, int villagers, int spare) {
        public static final StreamCodec<ByteBuf, Source> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Source::id,
                ByteBufCodecs.STRING_UTF8, Source::name,
                ByteBufCodecs.VAR_INT, Source::villagers,
                ByteBufCodecs.VAR_INT, Source::spare,
                Source::new);
    }

    public static final Type<OpenFoundingScreenPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "open_founding_screen"));

    public static final StreamCodec<ByteBuf, OpenFoundingScreenPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, OpenFoundingScreenPayload::pos,
            ByteBufCodecs.BOOL, OpenFoundingScreenPayload::needsColonyName,
            ByteBufCodecs.STRING_UTF8, OpenFoundingScreenPayload::colonyName,
            ByteBufCodecs.VAR_INT, OpenFoundingScreenPayload::maxNameLength,
            Source.STREAM_CODEC.apply(ByteBufCodecs.list()), OpenFoundingScreenPayload::sources,
            ByteBufCodecs.VAR_INT, OpenFoundingScreenPayload::settlersRequired,
            OpenFoundingScreenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
