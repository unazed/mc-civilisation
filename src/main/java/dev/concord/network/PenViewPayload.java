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
 * eat. Feed: how much of its ground is grass (none of it grazed in winter), what its trough
 * holds and how much it's kept at, and what its herder is short of.
 */
public record PenViewPayload(BlockPos pos, FarmViewPayload.Place place, Body body, Feed feed, StaffView.Staff staff, FarmViewPayload.Sharing sharing)
        implements CustomPacketPayload {
    /** What a row's grown animals give a day while well fed ("milk", "wool", "eggs"; "": nothing). */
    public record Yield(String what, double daily) {
        public static final Yield NONE = new Yield("", 0);
        public static final StreamCodec<ByteBuf, Yield> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Yield::what,
                ByteBufCodecs.DOUBLE, Yield::daily,
                Yield::new);
    }

    /** A kind's grown ones, its young, and how many it's told to keep (Husbandry.AS_IS: no number set). */
    public record Heads(int have, int young, int keep) {
        public static final StreamCodec<ByteBuf, Heads> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Heads::have,
                ByteBufCodecs.VAR_INT, Heads::young,
                ByteBufCodecs.INT, Heads::keep,
                Heads::new);
    }

    /** What a row's animals eat in a day all told, whether they graze first, and what they take from the trough. */
    public record Diet(double daily, boolean grazes, List<String> fodder) {
        public static final StreamCodec<ByteBuf, Diet> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Diet::daily,
                ByteBufCodecs.BOOL, Diet::grazes,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Diet::fodder,
                Diet::new);
    }

    public record Row(String kind, Heads heads, double fed, Diet diet, Yield gives) {
        public int have() {
            return heads.have();
        }

        public int young() {
            return heads.young();
        }

        public int keep() {
            return heads.keep();
        }

        public static final StreamCodec<ByteBuf, Row> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Row::kind,
                Heads.STREAM_CODEC, Row::heads,
                ByteBufCodecs.DOUBLE, Row::fed,
                Diet.STREAM_CODEC, Row::diet,
                Yield.STREAM_CODEC, Row::gives,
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

    /** wants: what its herder is short of ("no_fodder", "no_way_in", "no_bucket"; "": nothing). */
    public record Feed(int grass, boolean winter, List<FarmViewPayload.Held> trough, int holds, String wants) {
        public static final StreamCodec<ByteBuf, Feed> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Feed::grass,
                ByteBufCodecs.BOOL, Feed::winter,
                FarmViewPayload.Held.STREAM_CODEC.apply(ByteBufCodecs.list()), Feed::trough,
                ByteBufCodecs.VAR_INT, Feed::holds,
                ByteBufCodecs.STRING_UTF8, Feed::wants,
                Feed::new);
    }

    public static final Type<PenViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "pen_view"));

    public static final StreamCodec<ByteBuf, PenViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, PenViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, PenViewPayload::place,
            Body.STREAM_CODEC, PenViewPayload::body,
            Feed.STREAM_CODEC, PenViewPayload::feed,
            StaffView.Staff.STREAM_CODEC, PenViewPayload::staff,
            FarmViewPayload.Sharing.STREAM_CODEC, PenViewPayload::sharing,
            PenViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
