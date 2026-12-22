package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Server to client: open a House's screen with its floor, capacity rule, how it is to live in, every bed, and what its fire may burn. */
public record HouseViewPayload(BlockPos pos, FarmViewPayload.Place place, Floor floor, Living living,
                               List<Slot> slots, List<StaffView.Member> fuels) implements CustomPacketPayload {

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public int floorArea() {
        return floor.area();
    }

    public int capacity() {
        return floor.capacity();
    }

    public Rule rule() {
        return floor.rule();
    }

    /** The floor (m²), how many it sleeps and the rule for that. */
    public record Floor(int area, int capacity, Rule rule) {
        public static final StreamCodec<ByteBuf, Floor> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Floor::area,
                ByteBufCodecs.VAR_INT, Floor::capacity,
                Rule.STREAM_CODEC, Floor::rule,
                Floor::new);
    }

    /** Lamplight over the floor on average, the air (°C) and how many live there: what its quality is made of (sim/Housing). */
    public record Living(double light, double celsius, int people) {
        public static final StreamCodec<ByteBuf, Living> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Living::light,
                ByteBufCodecs.DOUBLE, Living::celsius,
                ByteBufCodecs.VAR_INT, Living::people,
                Living::new);
    }

    /** The space rule: floor for the first resident, and for each one after. */
    public record Rule(double first, double extra) {
        public static final StreamCodec<ByteBuf, Rule> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Rule::first,
                ByteBufCodecs.DOUBLE, Rule::extra,
                Rule::new);
    }

    /** A bed: both halves, its state (Homes.State ordinal) and who lives there. */
    public record Slot(BlockPos head, BlockPos foot, int state, String resident) {
        public static final StreamCodec<ByteBuf, Slot> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Slot::head,
                BlockPos.STREAM_CODEC, Slot::foot,
                ByteBufCodecs.VAR_INT, Slot::state,
                ByteBufCodecs.STRING_UTF8, Slot::resident,
                Slot::new);
    }

    public static final Type<HouseViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "house_view"));

    public static final StreamCodec<ByteBuf, HouseViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, HouseViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, HouseViewPayload::place,
            Floor.STREAM_CODEC, HouseViewPayload::floor,
            Living.STREAM_CODEC, HouseViewPayload::living,
            Slot.STREAM_CODEC.apply(ByteBufCodecs.list()), HouseViewPayload::slots,
            StaffView.Member.STREAM_CODEC.apply(ByteBufCodecs.list()), HouseViewPayload::fuels,
            HouseViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
