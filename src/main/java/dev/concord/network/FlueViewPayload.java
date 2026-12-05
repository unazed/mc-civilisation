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
 * Server to a player holding the pressure gauge (or with its view pinned), once a second: every step
 * of the flue networks around them, block to block, with its pipe's readings; a vent's step ends
 * outside the pipe. label: the step a pipe's readings are written over. joints: the places a liquid
 * network's pressure is read at (pressure is a place's, not a pipe's: a pipe's ends can differ), each
 * written where it is.
 */
public record FlueViewPayload(List<Step> steps, List<Joint> joints, boolean pinned) implements CustomPacketPayload {
    public static final Type<FlueViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "flue_view"));

    /**
     * A pipe's readings: Pa against the outside, flow (positive from a to b: g/s of gas, L/s of a
     * liquid), °C, its first carried share (%: smoke, salt), and for a liquid pipe its rating (Pa; 0
     * for a flue), which the view colours its pressure against.
     */
    public record Values(float pascals, float flow, float celsius, float smoke, float rating, boolean steam) {
        public static final StreamCodec<ByteBuf, Values> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Values::pascals, ByteBufCodecs.FLOAT, Values::flow,
                ByteBufCodecs.FLOAT, Values::celsius, ByteBufCodecs.FLOAT, Values::smoke, ByteBufCodecs.FLOAT, Values::rating,
                ByteBufCodecs.BOOL, Values::steam, Values::new);

        /** Not steam (a flue's gas, a liquid). */
        public Values(float pascals, float flow, float celsius, float smoke, float rating) {
            this(pascals, flow, celsius, smoke, rating, false);
        }

        public boolean liquid() {
            return rating > 0;
        }
    }

    /**
     * A place in a liquid network (a joint of pipes, each face of a pump, a tank's foot, an intake) and
     * its pressure there (Pa against the outside), with the rating of the pipe it's on (Pa; 0 where
     * nothing can burst).
     */
    public record Joint(float x, float y, float z, float pascals, float rating) {
        public static final StreamCodec<ByteBuf, Joint> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Joint::x, ByteBufCodecs.FLOAT, Joint::y, ByteBufCodecs.FLOAT, Joint::z,
                ByteBufCodecs.FLOAT, Joint::pascals, ByteBufCodecs.FLOAT, Joint::rating, Joint::new);
    }

    /** One block to the next; vent: b is the open cell it breathes into. */
    public record Step(BlockPos a, BlockPos b, Values v, boolean label, boolean vent) {
        public static final StreamCodec<ByteBuf, Step> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Step::a, BlockPos.STREAM_CODEC, Step::b, Values.STREAM_CODEC, Step::v,
                ByteBufCodecs.BOOL, Step::label, ByteBufCodecs.BOOL, Step::vent, Step::new);
    }

    public static final StreamCodec<ByteBuf, FlueViewPayload> STREAM_CODEC = StreamCodec.composite(
            Step.STREAM_CODEC.apply(ByteBufCodecs.list()), FlueViewPayload::steps,
            Joint.STREAM_CODEC.apply(ByteBufCodecs.list()), FlueViewPayload::joints,
            ByteBufCodecs.BOOL, FlueViewPayload::pinned,
            FlueViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
