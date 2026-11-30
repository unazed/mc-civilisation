package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Server to client: what an open stockpile holds. One entry per item type, merged across
 * containers; then the containers left out for holding mixed items; then the free containers.
 * Container positions are included so they can be highlighted in the world.
 */
public record StockpileViewPayload(List<Entry> entries, List<Mixed> mixed, List<BlockPos> free, FarmViewPayload.Place place)
        implements CustomPacketPayload {

    public String name() {
        return place.name();
    }

    public String settlement() {
        return place.settlement();
    }

    /** The same view, named for its stockpile. */
    public StockpileViewPayload at(FarmViewPayload.Place place) {
        return new StockpileViewPayload(entries, mixed, free, place);
    }

    private static final StreamCodec<ByteBuf, List<BlockPos>> POSITIONS = BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list());

    /** item is a single of the type; count can be 0 for a type with no items left. */
    public record Entry(ItemStack item, long count, long capacity, List<BlockPos> containers) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ItemStack.STREAM_CODEC, Entry::item,
                ByteBufCodecs.VAR_LONG, Entry::count,
                ByteBufCodecs.VAR_LONG, Entry::capacity,
                POSITIONS, Entry::containers,
                Entry::new);
    }

    /** One item type in a mixed container: a single of the item, and how many there are. */
    public record Content(ItemStack item, long count) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Content> STREAM_CODEC = StreamCodec.composite(
                ItemStack.STREAM_CODEC, Content::item,
                ByteBufCodecs.VAR_LONG, Content::count,
                Content::new);
    }

    /** A container left out of the stockpile, and what it holds. */
    public record Mixed(BlockPos pos, List<Content> contents) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Mixed> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Mixed::pos,
                Content.STREAM_CODEC.apply(ByteBufCodecs.list()), Mixed::contents,
                Mixed::new);
    }

    public static final Type<StockpileViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "stockpile_view"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StockpileViewPayload> STREAM_CODEC = StreamCodec.composite(
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), StockpileViewPayload::entries,
            Mixed.STREAM_CODEC.apply(ByteBufCodecs.list()), StockpileViewPayload::mixed,
            POSITIONS, StockpileViewPayload::free,
            FarmViewPayload.Place.STREAM_CODEC.cast(), StockpileViewPayload::place,
            StockpileViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
