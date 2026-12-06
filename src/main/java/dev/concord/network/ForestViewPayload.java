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
 * Server to client: open a forester's lodge's screen. problem is the last part of a lang key ("" if
 * it can be worked), with the stands its foresters can't reach; trees are every species with its
 * share and whether it's coppiced; stands are what's on the reachable stands by species ("" for the
 * empty ones); staff's wanted is by its stands.
 */
public record ForestViewPayload(BlockPos pos, FarmViewPayload.Place place, Problem problem, Body body,
                                FarmViewPayload.Sharing sharing) implements CustomPacketPayload {

    public record Problem(String key, int unreachable) {
        public static final StreamCodec<ByteBuf, Problem> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Problem::key,
                ByteBufCodecs.VAR_INT, Problem::unreachable,
                Problem::new);
    }

    /** A species: its sapling, its share in percent, whether it can be coppiced and whether it is. */
    public record Tree(String sapling, int percent, boolean coppices, boolean coppiced) {
        public static final StreamCodec<ByteBuf, Tree> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Tree::sapling,
                ByteBufCodecs.VAR_INT, Tree::percent,
                ByteBufCodecs.BOOL, Tree::coppices,
                ByteBufCodecs.BOOL, Tree::coppiced,
                Tree::new);
    }

    /** A species' stands: how many, and of them saplings, stools growing back, and trees or stools ready to cut. */
    public record Stands(String sapling, int stands, int saplings, int growing, int ready) {
        public static final StreamCodec<ByteBuf, Stands> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Stands::sapling,
                ByteBufCodecs.VAR_INT, Stands::stands,
                ByteBufCodecs.VAR_INT, Stands::saplings,
                ByteBufCodecs.VAR_INT, Stands::growing,
                ByteBufCodecs.VAR_INT, Stands::ready,
                Stands::new);
    }

    public record Body(List<Tree> trees, List<Stands> stands, StaffView.Staff staff) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                Tree.STREAM_CODEC.apply(ByteBufCodecs.list()), Body::trees,
                Stands.STREAM_CODEC.apply(ByteBufCodecs.list()), Body::stands,
                StaffView.Staff.STREAM_CODEC, Body::staff,
                Body::new);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public static final Type<ForestViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "forest_view"));

    public static final StreamCodec<ByteBuf, ForestViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ForestViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, ForestViewPayload::place,
            Problem.STREAM_CODEC, ForestViewPayload::problem,
            Body.STREAM_CODEC, ForestViewPayload::body,
            FarmViewPayload.Sharing.STREAM_CODEC, ForestViewPayload::sharing,
            ForestViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
