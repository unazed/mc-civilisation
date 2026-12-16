package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: open a pen's screen. state is Pens.state ("none", "open", "pen"); gaps are
 * where its fence is open; ground is how many blocks it encloses; a row an animal kind it holds
 * (Husbandry.Kind's id): its grown ones and its young, how well fed they are (0 to 1) and what they
 * eat in a day. Feed: how much of its ground is grass (none of it grazed in winter), what its trough
 * holds and how much it's kept at, and whether it's low with nothing in the stockpiles to fill it.
 */
public record PenViewPayload(BlockPos pos, FarmViewPayload.Place place, Body body, Feed feed, StaffView.Staff staff) implements CustomPacketPayload {
    public record Row(String kind, int have, int young, double fed, double daily) {
        public static final StreamCodec<ByteBuf, Row> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Row::kind,
                ByteBufCodecs.VAR_INT, Row::have,
                ByteBufCodecs.VAR_INT, Row::young,
                ByteBufCodecs.DOUBLE, Row::fed,
                ByteBufCodecs.DOUBLE, Row::daily,
                Row::new);
    }

    public record Body(String state, List<BlockPos> gaps, int ground, List<Row> rows) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Body::state,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Body::gaps,
                ByteBufCodecs.VAR_INT, Body::ground,
                Row.STREAM_CODEC.apply(ByteBufCodecs.list()), Body::rows,
                Body::new);
    }

    public record Feed(int grass, boolean winter, List<FarmViewPayload.Held> trough, int holds, boolean noFodder) {
        public static final StreamCodec<ByteBuf, Feed> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Feed::grass,
                ByteBufCodecs.BOOL, Feed::winter,
                FarmViewPayload.Held.STREAM_CODEC.apply(ByteBufCodecs.list()), Feed::trough,
                ByteBufCodecs.VAR_INT, Feed::holds,
                ByteBufCodecs.BOOL, Feed::noFodder,
                Feed::new);
    }

    public static final Type<PenViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "pen_view"));

    public static final StreamCodec<ByteBuf, PenViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, PenViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, PenViewPayload::place,
            Body.STREAM_CODEC, PenViewPayload::body,
            Feed.STREAM_CODEC, PenViewPayload::feed,
            StaffView.Staff.STREAM_CODEC, PenViewPayload::staff,
            PenViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
