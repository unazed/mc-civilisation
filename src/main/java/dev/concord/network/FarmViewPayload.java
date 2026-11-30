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
public record FarmViewPayload(BlockPos pos, String settlement, String problem, Staff staff, List<CropRow> crops, List<Field> fields)
        implements CustomPacketPayload {

    /** Who works the farm, and how many it staffs. */
    public record Staff(List<String> workers, int wanted) {
        public static final StreamCodec<ByteBuf, Staff> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Staff::workers,
                ByteBufCodecs.VAR_INT, Staff::wanted,
                Staff::new);
    }

    /** One crop in the mix: seed item id, name, target and actual percent, seeds in the stockpiles. */
    public record CropRow(String id, String name, int target, int now, long seeds) {
        public static final StreamCodec<ByteBuf, CropRow> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, CropRow::id,
                ByteBufCodecs.STRING_UTF8, CropRow::name,
                ByteBufCodecs.VAR_INT, CropRow::target,
                ByteBufCodecs.VAR_INT, CropRow::now,
                ByteBufCodecs.VAR_LONG, CropRow::seeds,
                CropRow::new);
    }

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
    public record Field(List<BlockPos> plots, List<BlockPos> unreachable, int empty, boolean noSeeds, List<Crop> crops) {
        public static final StreamCodec<ByteBuf, Field> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::plots,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::unreachable,
                ByteBufCodecs.VAR_INT, Field::empty,
                ByteBufCodecs.BOOL, Field::noSeeds,
                Crop.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::crops,
                Field::new);
    }

    public static final Type<FarmViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "farm_view"));

    public static final StreamCodec<ByteBuf, FarmViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FarmViewPayload::pos,
            ByteBufCodecs.STRING_UTF8, FarmViewPayload::settlement,
            ByteBufCodecs.STRING_UTF8, FarmViewPayload::problem,
            Staff.STREAM_CODEC, FarmViewPayload::staff,
            CropRow.STREAM_CODEC.apply(ByteBufCodecs.list()), FarmViewPayload::crops,
            Field.STREAM_CODEC.apply(ByteBufCodecs.list()), FarmViewPayload::fields,
            FarmViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
