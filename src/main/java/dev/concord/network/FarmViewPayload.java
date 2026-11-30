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
 * Server to client: open a farm's screen. problem is a translation key ("" if the farm works);
 * workers lists who works it (wanted is how many it staffs); fields are its connected groups of plots.
 */
public record FarmViewPayload(BlockPos pos, String settlement, String problem, List<String> workers, int wanted, List<Field> fields)
        implements CustomPacketPayload {

    /** One crop type in a field: plots, how many are ripe, average ticks until the rest are (-1: can't grow), yield per harvest, whether the stockpiles would take it. */
    public record Crop(String name, int plots, int ripe, int ticksToRipe, String yield, boolean fits) {
        public static final StreamCodec<ByteBuf, Crop> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Crop::name,
                ByteBufCodecs.VAR_INT, Crop::plots,
                ByteBufCodecs.VAR_INT, Crop::ripe,
                ByteBufCodecs.VAR_INT, Crop::ticksToRipe,
                ByteBufCodecs.STRING_UTF8, Crop::yield,
                ByteBufCodecs.BOOL, Crop::fits,
                Crop::new);
    }

    /** A field: its plots (for outlining), the unreachable ones, how many have nothing growing, and its crops. */
    public record Field(List<BlockPos> plots, List<BlockPos> unreachable, int empty, List<Crop> crops) {
        public static final StreamCodec<ByteBuf, Field> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::plots,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::unreachable,
                ByteBufCodecs.VAR_INT, Field::empty,
                Crop.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::crops,
                Field::new);
    }

    public static final Type<FarmViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "farm_view"));

    public static final StreamCodec<ByteBuf, FarmViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FarmViewPayload::pos,
            ByteBufCodecs.STRING_UTF8, FarmViewPayload::settlement,
            ByteBufCodecs.STRING_UTF8, FarmViewPayload::problem,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), FarmViewPayload::workers,
            ByteBufCodecs.VAR_INT, FarmViewPayload::wanted,
            Field.STREAM_CODEC.apply(ByteBufCodecs.list()), FarmViewPayload::fields,
            FarmViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
