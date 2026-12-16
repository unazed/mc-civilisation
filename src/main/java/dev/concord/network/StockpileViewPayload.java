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
 * containers (one a container's kept for is there with none of it too); then each container:
 * what it's kept for, how full it is, what's in it. Container positions are included so they can
 * be highlighted in the world.
 */
public record StockpileViewPayload(List<Entry> entries, List<Container> containers, FarmViewPayload.Place place)
        implements CustomPacketPayload {

    public String name() {
        return place.name();
    }

    public String settlement() {
        return place.settlement();
    }

    /** The same view, named for its stockpile. */
    public StockpileViewPayload at(FarmViewPayload.Place place) {
        return new StockpileViewPayload(entries, containers, place);
    }

    /** The containers that take anything. */
    public List<BlockPos> free() {
        List<BlockPos> out = new java.util.ArrayList<>();
        for (Container c : containers) if (c.kept().isEmpty()) out.add(c.pos());
        return out;
    }

    private static final StreamCodec<ByteBuf, List<BlockPos>> POSITIONS = BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list());

    /** item is a single of the type; count can be 0 for a type a container's kept for; capacity is what there'd be room for in all. */
    public record Entry(ItemStack item, long count, long capacity, List<BlockPos> containers) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ItemStack.STREAM_CODEC, Entry::item,
                ByteBufCodecs.VAR_LONG, Entry::count,
                ByteBufCodecs.VAR_LONG, Entry::capacity,
                POSITIONS, Entry::containers,
                Entry::new);
    }

    /** One item type in a container: a single of the item, and how many there are. */
    public record Content(ItemStack item, long count) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Content> STREAM_CODEC = StreamCodec.composite(
                ItemStack.STREAM_CODEC, Content::item,
                ByteBufCodecs.VAR_LONG, Content::count,
                Content::new);
    }

    /** One container: the block it is (as an item, for its icon and name), its slots used and in all, what it's kept for (empty: anything), and what's in it. */
    public record Container(BlockPos pos, ItemStack block, int used, int slots, ItemStack kept, List<Content> contents) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Container> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Container::pos,
                ItemStack.OPTIONAL_STREAM_CODEC, Container::block,
                ByteBufCodecs.VAR_INT, Container::used,
                ByteBufCodecs.VAR_INT, Container::slots,
                ItemStack.OPTIONAL_STREAM_CODEC, Container::kept,
                Content.STREAM_CODEC.apply(ByteBufCodecs.list()), Container::contents,
                Container::new);
    }

    public static final Type<StockpileViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "stockpile_view"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StockpileViewPayload> STREAM_CODEC = StreamCodec.composite(
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), StockpileViewPayload::entries,
            Container.STREAM_CODEC.apply(ByteBufCodecs.list()), StockpileViewPayload::containers,
            FarmViewPayload.Place.STREAM_CODEC.cast(), StockpileViewPayload::place,
            StockpileViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
