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
public record FarmViewPayload(BlockPos pos, Place place, String problem, Staff staff, Land land, Sharing sharing)
        implements CustomPacketPayload {

    /** What grows: the crop mix's rows, and the fields. */
    public record Land(List<CropRow> crops, List<Field> fields) {
        public static final StreamCodec<ByteBuf, Land> STREAM_CODEC = StreamCodec.composite(
                CropRow.STREAM_CODEC.apply(ByteBufCodecs.list()), Land::crops,
                Field.STREAM_CODEC.apply(ByteBufCodecs.list()), Land::fields,
                Land::new);
    }

    public List<CropRow> crops() {
        return land.crops();
    }

    public List<Field> fields() {
        return land.fields();
    }

    /** One rule of a good's list: where to ("self" or a stockpile's position as a number), and how much (Distribution.Kind and its value). */
    public record Rule(String to, String kind, double value) {
        public static final StreamCodec<ByteBuf, Rule> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Rule::to,
                ByteBufCodecs.STRING_UTF8, Rule::kind,
                ByteBufCodecs.DOUBLE, Rule::value,
                Rule::new);
    }

    /** A good the farm gives (an item id) and its rules in order; leaves: no rule takes all that's left, so some can be thrown away. */
    public record Good(String id, List<Rule> rules, boolean leaves) {
        public static final StreamCodec<ByteBuf, Good> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Good::id,
                Rule.STREAM_CODEC.apply(ByteBufCodecs.list()), Good::rules,
                ByteBufCodecs.BOOL, Good::leaves,
                Good::new);
    }

    /** Somewhere a rule can send to: its id as rules use it, and its name ("" for the farm itself). */
    public record Dest(String id, String name) {
        public static final StreamCodec<ByteBuf, Dest> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Dest::id,
                ByteBufCodecs.STRING_UTF8, Dest::name,
                Dest::new);
    }

    /** How the farm shares out what it grows. Not shown until Logistics is researched. */
    public record Sharing(boolean shown, List<Dest> places, List<Good> goods) {
        public static final Sharing NONE = new Sharing(false, List.of(), List.of());

        public static final StreamCodec<ByteBuf, Sharing> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Sharing::shown,
                Dest.STREAM_CODEC.apply(ByteBufCodecs.list()), Sharing::places,
                Good.STREAM_CODEC.apply(ByteBufCodecs.list()), Sharing::goods,
                Sharing::new);
    }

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

    /** So many of an item (its id). */
    public record Held(String item, int count) {
        public static final StreamCodec<ByteBuf, Held> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Held::item,
                ByteBufCodecs.VAR_INT, Held::count,
                Held::new);
    }

    /** What a farmer has on them right now, and how much they can hold before they must haul. */
    public record Hands(int limit, List<Held> held) {
        public static final StreamCodec<ByteBuf, Hands> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Hands::limit,
                Held.STREAM_CODEC.apply(ByteBufCodecs.list()), Hands::held,
                Hands::new);

        public int count() {
            return held.stream().mapToInt(Held::count).sum();
        }
    }

    /**
     * What a farmer can carry: novice load, skill, share of a standard day here, productivity (see
     * Labour.Capacity), and what's in their hands.
     */
    public record Capacity(double base, double skill, double dayShare, double productivity, Hands hands, StaffView.Tool tool) {
        public static final StreamCodec<ByteBuf, Capacity> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Capacity::base,
                ByteBufCodecs.DOUBLE, Capacity::skill,
                ByteBufCodecs.DOUBLE, Capacity::dayShare,
                ByteBufCodecs.DOUBLE, Capacity::productivity,
                Hands.STREAM_CODEC, Capacity::hands,
                StaffView.Tool.STREAM_CODEC, Capacity::tool,
                Capacity::new);

        public double total() {
            return base * skill * dayShare * productivity * tool.speed();
        }
    }

    /** Who works the farm, how many it staffs, and its total load. */
    public record Staff(List<Worker> workers, int wanted, double load, List<StaffView.Choice> tools) {
        public static final StreamCodec<ByteBuf, Staff> STREAM_CODEC = StreamCodec.composite(
                Worker.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::workers,
                ByteBufCodecs.VAR_INT, Staff::wanted,
                ByteBufCodecs.DOUBLE, Staff::load,
                StaffView.Choice.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::tools,
                Staff::new);

        public double capacity() {
            return workers.stream().mapToDouble(Worker::capacity).sum();
        }
    }

    /**
     * One crop in the mix: seed item id, name, target and actual percent, its seed in the stockpiles
     * the farm takes from, and its seed in the hands of the farm's workers (as far as the farm keeps it).
     */
    public record CropRow(String id, String name, int target, int now, long seeds, long carried) {
        public static final StreamCodec<ByteBuf, CropRow> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, CropRow::id,
                ByteBufCodecs.STRING_UTF8, CropRow::name,
                ByteBufCodecs.VAR_INT, CropRow::target,
                ByteBufCodecs.VAR_INT, CropRow::now,
                ByteBufCodecs.VAR_LONG, CropRow::seeds,
                ByteBufCodecs.VAR_LONG, CropRow::carried,
                CropRow::new);
    }

    /** How a crop is coming on: plots at each growth stage (the last is ripe), average ticks until the unripe ones are ripe (-1: can't grow). */
    public record Growth(List<Integer> stages, int ticksToRipe) {
        /** For {@code ticksToRipe}: growing, with no telling how long (a plant that stands: cane, kelp, a berry bush). */
        public static final int GROWING = -2;

        public static final StreamCodec<ByteBuf, Growth> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Growth::stages,
                ByteBufCodecs.VAR_INT, Growth::ticksToRipe,
                Growth::new);

        public int ripe() {
            return stages.isEmpty() ? 0 : stages.get(stages.size() - 1);
        }
    }

    /** One crop type in a field: the item it's planted from (its icon), plots, its growth, yield per harvest, whether the stockpiles would take it. */
    public record Crop(String id, String name, int plots, Growth growth, String yield, boolean fits) {
        public int ripe() {
            return growth.ripe();
        }

        public int ticksToRipe() {
            return growth.ticksToRipe();
        }

        public static final StreamCodec<ByteBuf, Crop> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Crop::id,
                ByteBufCodecs.STRING_UTF8, Crop::name,
                ByteBufCodecs.VAR_INT, Crop::plots,
                Growth.STREAM_CODEC, Crop::growth,
                ByteBufCodecs.STRING_UTF8, Crop::yield,
                ByteBufCodecs.BOOL, Crop::fits,
                Crop::new);
    }

    /**
     * A field's soil: how many of its plots are at each level of moisture (0 to 7), how many have water
     * within reach, and the water it loses a day (L): what it would take to keep it moist with no rain.
     */
    public record Soil(List<Integer> levels, int reached, int litres) {
        public static final StreamCodec<ByteBuf, Soil> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Soil::levels,
                ByteBufCodecs.VAR_INT, Soil::reached,
                ByteBufCodecs.VAR_INT, Soil::litres,
                Soil::new);

        /** Plots from one level to another. */
        public int plots(int from, int to) {
            int n = 0;
            for (int i = Math.max(0, from); i <= to && i < levels.size(); i++) n += levels.get(i);
            return n;
        }
    }

    /** Who looks after a field, and its soil. */
    public record Care(List<String> tenders, Soil soil) {
        public static final StreamCodec<ByteBuf, Care> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Care::tenders,
                Soil.STREAM_CODEC, Care::soil,
                Care::new);
    }

    /** A field: its plots (for outlining), the unreachable ones, how many have nothing growing, its crops, who tends it and its soil. */
    public record Field(List<BlockPos> plots, List<BlockPos> unreachable, int empty, boolean noSeeds, List<Crop> crops,
                        Care care) {
        public List<String> tenders() {
            return care.tenders();
        }

        public Soil soil() {
            return care.soil();
        }

        public static final StreamCodec<ByteBuf, Field> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::plots,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::unreachable,
                ByteBufCodecs.VAR_INT, Field::empty,
                ByteBufCodecs.BOOL, Field::noSeeds,
                Crop.STREAM_CODEC.apply(ByteBufCodecs.list()), Field::crops,
                Care.STREAM_CODEC, Field::care,
                Field::new);
    }

    public static final Type<FarmViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "farm_view"));

    public static final StreamCodec<ByteBuf, FarmViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FarmViewPayload::pos,
            Place.STREAM_CODEC, FarmViewPayload::place,
            ByteBufCodecs.STRING_UTF8, FarmViewPayload::problem,
            Staff.STREAM_CODEC, FarmViewPayload::staff,
            Land.STREAM_CODEC, FarmViewPayload::land,
            Sharing.STREAM_CODEC, FarmViewPayload::sharing,
            FarmViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
