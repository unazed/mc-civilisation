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
public record FarmViewPayload(BlockPos pos, Place place, String problem, Staff staff, List<CropRow> crops, List<Field> fields)
        implements CustomPacketPayload {

    /** Where a structure is: its settlement's name, and the structure's own name ("" if it has none). */
    public record Place(String settlement, String name) {
        public static final StreamCodec<ByteBuf, Place> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Place::settlement,
                ByteBufCodecs.STRING_UTF8, Place::name,
                Place::new);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    /**
     * A farmer's patch: the fields it covers ("2", or "3*" for part of field 3), its plots (for
     * outlining), and what grows there ("Wheat 60%").
     */
    public record Patch(List<String> fields, List<BlockPos> plots, List<String> crops) {
        public static final StreamCodec<ByteBuf, Patch> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Patch::fields,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Patch::plots,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Patch::crops,
                Patch::new);
    }

    /** A farmer: name, skill (lower-case id), patch, its load against what they can carry, and what they're doing (see Labour#status). */
    public record Worker(String name, String skill, Patch patch, double load, Capacity carry, String status) {
        public static final StreamCodec<ByteBuf, Worker> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Worker::name,
                ByteBufCodecs.STRING_UTF8, Worker::skill,
                Patch.STREAM_CODEC, Worker::patch,
                ByteBufCodecs.DOUBLE, Worker::load,
                Capacity.STREAM_CODEC, Worker::carry,
                ByteBufCodecs.STRING_UTF8, Worker::status,
                Worker::new);

        public double capacity() {
            return carry.total();
        }
    }

    /** What a farmer can carry: novice load, skill, share of a standard day here, productivity (see Labour.Capacity). */
    public record Capacity(double base, double skill, double dayShare, double productivity) {
        public static final StreamCodec<ByteBuf, Capacity> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Capacity::base,
                ByteBufCodecs.DOUBLE, Capacity::skill,
                ByteBufCodecs.DOUBLE, Capacity::dayShare,
                ByteBufCodecs.DOUBLE, Capacity::productivity,
                Capacity::new);

        public double total() {
            return base * skill * dayShare * productivity;
        }
    }

    /** Who works the farm, how many it staffs, and its total load. */
    public record Staff(List<Worker> workers, int wanted, double load) {
        public static final StreamCodec<ByteBuf, Staff> STREAM_CODEC = StreamCodec.composite(
                Worker.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::workers,
                ByteBufCodecs.VAR_INT, Staff::wanted,
                ByteBufCodecs.DOUBLE, Staff::load,
                Staff::new);

        public double capacity() {
            return workers.stream().mapToDouble(Worker::capacity).sum();
        }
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

    /** How a crop is coming on: plots at each growth stage (the last is ripe), average ticks until the unripe ones are ripe (-1: can't grow). */
    public record Growth(List<Integer> stages, int ticksToRipe) {
        public static final StreamCodec<ByteBuf, Growth> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Growth::stages,
                ByteBufCodecs.VAR_INT, Growth::ticksToRipe,
                Growth::new);

        public int ripe() {
            return stages.isEmpty() ? 0 : stages.get(stages.size() - 1);
        }
    }

    /** One crop type in a field: plots, its growth, yield per harvest, whether the stockpiles would take it. */
    public record Crop(String name, int plots, Growth growth, String yield, boolean fits) {
        public int ripe() {
            return growth.ripe();
        }

        public int ticksToRipe() {
            return growth.ticksToRipe();
        }

        public static final StreamCodec<ByteBuf, Crop> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Crop::name,
                ByteBufCodecs.VAR_INT, Crop::plots,
                Growth.STREAM_CODEC, Crop::growth,
                ByteBufCodecs.STRING_UTF8, Crop::yield,
                ByteBufCodecs.BOOL, Crop::fits,
                Crop::new);
    }

    /** A field: its plots (for outlining), the unreachable ones, how many have nothing growing, its crops, and who tends it. */
    public record Field(List<BlockPos> plots, List<BlockPos> unreachable, int empty, boolean noSeeds, List<Crop> crops,
                        List<String> tenders) {
        public static final StreamCodec<ByteBuf, Field> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::plots,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::unreachable,
                ByteBufCodecs.VAR_INT, Field::empty,
                ByteBufCodecs.BOOL, Field::noSeeds,
                Crop.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::crops,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Field::tenders,
                Field::new);
    }

    public static final Type<FarmViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "farm_view"));

    public static final StreamCodec<ByteBuf, FarmViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FarmViewPayload::pos,
            Place.STREAM_CODEC, FarmViewPayload::place,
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
