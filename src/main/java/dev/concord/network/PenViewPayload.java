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
 * (Husbandry.Kind's id): its grown ones and its young.
 */
public record PenViewPayload(BlockPos pos, FarmViewPayload.Place place, String state, List<BlockPos> gaps, int ground, List<Row> rows)
        implements CustomPacketPayload {
    public record Row(String kind, int have, int young) {
        public static final StreamCodec<ByteBuf, Row> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Row::kind,
                ByteBufCodecs.VAR_INT, Row::have,
                ByteBufCodecs.VAR_INT, Row::young,
                Row::new);
    }

    public static final Type<PenViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "pen_view"));

    public static final StreamCodec<ByteBuf, PenViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, PenViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, PenViewPayload::place,
            ByteBufCodecs.STRING_UTF8, PenViewPayload::state,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), PenViewPayload::gaps,
            ByteBufCodecs.VAR_INT, PenViewPayload::ground,
            Row.STREAM_CODEC.apply(ByteBufCodecs.list()), PenViewPayload::rows,
            PenViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
